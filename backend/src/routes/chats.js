import { Router } from 'express';
import { pool } from '../db.js';
import { decryptApiKey } from '../crypto.js';
import { streamCompletion } from '../providerClient.js';

const router = Router();

router.get('/', async (req, res) => {
  const q = (req.query.q || '').toString().trim();
  try {
    const result = q
      ? await pool.query(
          `SELECT * FROM conversations WHERE title ILIKE $1 ORDER BY is_pinned DESC, updated_at DESC`,
          [`%${q}%`]
        )
      : await pool.query(
          `SELECT * FROM conversations ORDER BY is_pinned DESC, updated_at DESC`
        );
    res.json({ conversations: result.rows });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

router.post('/', async (req, res) => {
  const { title = 'New Conversation', provider_id = null, model_id = null, think_mode_enabled = false } = req.body || {};
  try {
    const result = await pool.query(
      `INSERT INTO conversations (title, provider_id, model_id, think_mode_enabled)
       VALUES ($1, $2, $3, $4)
       RETURNING *`,
      [title, provider_id, model_id, think_mode_enabled]
    );
    res.status(201).json({ conversation: result.rows[0] });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

router.patch('/:id', async (req, res) => {
  const { title, is_pinned, provider_id, model_id, think_mode_enabled } = req.body || {};
  try {
    const result = await pool.query(
      `UPDATE conversations
       SET title = COALESCE($1, title),
           is_pinned = COALESCE($2, is_pinned),
           provider_id = COALESCE($3, provider_id),
           model_id = COALESCE($4, model_id),
           think_mode_enabled = COALESCE($5, think_mode_enabled),
           updated_at = NOW()
       WHERE id = $6
       RETURNING *`,
      [title ?? null, is_pinned ?? null, provider_id ?? null, model_id ?? null, think_mode_enabled ?? null, req.params.id]
    );
    if (result.rows.length === 0) return res.status(404).json({ error: 'Conversation not found' });
    res.json({ conversation: result.rows[0] });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

router.delete('/:id', async (req, res) => {
  try {
    await pool.query('DELETE FROM conversations WHERE id = $1', [req.params.id]);
    res.status(204).end();
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

router.get('/:id/messages', async (req, res) => {
  try {
    const result = await pool.query(
      `SELECT * FROM messages WHERE conversation_id = $1 ORDER BY created_at ASC`,
      [req.params.id]
    );
    res.json({ messages: result.rows });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

router.post('/:id/completions', async (req, res) => {
  const {
    provider_id,
    model_id,
    content = '',
    attachments = [],
    think_mode = false,
    search_grounding = false,
    system_prompt = '',
    max_input_tokens = null,
  } = req.body || {};

  res.setHeader('Content-Type', 'text/event-stream');
  res.setHeader('Cache-Control', 'no-cache');
  res.setHeader('Connection', 'keep-alive');

  try {
    const providerRes = await pool.query('SELECT * FROM providers WHERE id = $1', [provider_id]);
    if (providerRes.rows.length === 0) {
      res.write(`event: error\ndata: ${JSON.stringify({ error: 'Provider not found' })}\n\n`);
      return res.end();
    }
    const provider = providerRes.rows[0];
    const apiKey = decryptApiKey(provider.api_key_encrypted);

    // Save user message to PostgreSQL
    await pool.query(
      `INSERT INTO messages (conversation_id, role, content, attachments_json)
       VALUES ($1, 'user', $2, $3::jsonb)`,
      [
        req.params.id,
        content,
        JSON.stringify(
          attachments.map((a) => ({
            fileName: a.fileName,
            mimeType: a.mimeType,
            sizeBytes: a.sizeBytes || 0,
          }))
        ),
      ]
    );

    // Load prior history from PostgreSQL
    const historyRes = await pool.query(
      `SELECT role, content FROM messages WHERE conversation_id = $1 ORDER BY created_at ASC`,
      [req.params.id]
    );

    const historyMessages = historyRes.rows.map((row, idx) =>
      idx === historyRes.rows.length - 1 ? { ...row, attachments } : row
    );

    const modelCtxRes = await pool.query(
      `SELECT context_window FROM models WHERE provider_id = $1 AND model_id = $2 LIMIT 1`,
      [provider_id, model_id]
    );
    const dbContextWindow = modelCtxRes.rows[0]?.context_window;
    const effectiveMaxInputTokens = Number(max_input_tokens) > 0
      ? Number(max_input_tokens)
      : (Number(dbContextWindow) > 0 ? Number(dbContextWindow) : 128000);

    const { content: assistantContent, thinkingContent, groundingSources = [] } = await streamCompletion({
      providerType: provider.provider_type,
      baseUrl: provider.base_url,
      apiKey,
      modelId: model_id,
      messages: historyMessages,
      thinkMode: Boolean(think_mode),
      searchGrounding: Boolean(search_grounding),
      systemPrompt: system_prompt,
      maxInputTokens: effectiveMaxInputTokens,
      res,
    });

    // Save assistant response to PostgreSQL
    const savedMsg = await pool.query(
      `INSERT INTO messages (conversation_id, role, content, thinking_content, model_id, provider_name, grounding_sources_json)
       VALUES ($1, 'assistant', $2, $3, $4, $5, $6::jsonb)
       RETURNING *`,
      [req.params.id, assistantContent, thinkingContent, model_id, provider.name, JSON.stringify(groundingSources)]
    );

    await pool.query(
      `UPDATE conversations
       SET provider_id = $1, model_id = $2, think_mode_enabled = $3, updated_at = NOW()
       WHERE id = $4`,
      [provider_id, model_id, Boolean(think_mode), req.params.id]
    );

    res.write(`event: done\ndata: ${JSON.stringify({ message: savedMsg.rows[0] })}\n\n`);
    res.end();
  } catch (err) {
    res.write(`event: error\ndata: ${JSON.stringify({ error: err.message })}\n\n`);
    res.end();
  }
});

export default router;
