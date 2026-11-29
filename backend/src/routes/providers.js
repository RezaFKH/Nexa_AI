import { Router } from 'express';
import { pool } from '../db.js';
import { decryptApiKey, encryptApiKey, maskApiKey } from '../crypto.js';
import { fetchModelsForProvider } from '../providerClient.js';

const router = Router();

router.get('/', async (_req, res) => {
  try {
    const providersRes = await pool.query(
      `SELECT id, name, provider_type, base_url, api_key_hint, is_active, created_at, updated_at
       FROM providers ORDER BY created_at DESC`
    );
    const modelsRes = await pool.query(
      `SELECT id, provider_id, model_id, display_name, supports_thinking, supports_vision, supports_files, supports_search_grounding, context_window
       FROM models ORDER BY display_name ASC`
    );

    const modelsByProvider = new Map();
    for (const m of modelsRes.rows) {
      if (!modelsByProvider.has(m.provider_id)) modelsByProvider.set(m.provider_id, []);
      modelsByProvider.get(m.provider_id).push(m);
    }

    const items = providersRes.rows.map((p) => ({
      ...p,
      models: modelsByProvider.get(p.id) || [],
    }));
    res.json({ providers: items });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

router.post('/', async (req, res) => {
  const { name, provider_type, base_url, api_key } = req.body;
  if (!name || !provider_type || !base_url || !api_key) {
    return res.status(400).json({ error: 'name, provider_type, base_url, and api_key are required' });
  }

  try {
    const discoveredModels = await fetchModelsForProvider(provider_type, base_url, api_key);
    const client = await pool.connect();
    try {
      await client.query('BEGIN');
      const providerInsert = await client.query(
        `INSERT INTO providers (name, provider_type, base_url, api_key_encrypted, api_key_hint)
         VALUES ($1, $2, $3, $4, $5)
         RETURNING id, name, provider_type, base_url, api_key_hint, is_active, created_at, updated_at`,
        [name, provider_type, base_url, encryptApiKey(api_key), maskApiKey(api_key)]
      );
      const provider = providerInsert.rows[0];

      const insertedModels = [];
      for (const m of discoveredModels) {
        const modelRes = await client.query(
          `INSERT INTO models (provider_id, model_id, display_name, supports_thinking, supports_vision, supports_files, supports_search_grounding, context_window)
           VALUES ($1, $2, $3, $4, $5, $6, $7, $8)
           ON CONFLICT (provider_id, model_id) DO UPDATE SET
             display_name = EXCLUDED.display_name,
             supports_thinking = EXCLUDED.supports_thinking,
             supports_vision = EXCLUDED.supports_vision,
             supports_files = EXCLUDED.supports_files,
             supports_search_grounding = EXCLUDED.supports_search_grounding,
             context_window = EXCLUDED.context_window
           RETURNING *`,
          [
            provider.id,
            m.modelId,
            m.displayName,
            m.supportsThinking,
            m.supportsVision,
            m.supportsFiles,
            Boolean(m.supportsSearchGrounding),
            m.contextWindow,
          ]
        );
        insertedModels.push(modelRes.rows[0]);
      }

      await client.query('COMMIT');
      res.status(201).json({ provider: { ...provider, models: insertedModels } });
    } catch (dbErr) {
      await client.query('ROLLBACK');
      throw dbErr;
    } finally {
      client.release();
    }
  } catch (err) {
    res.status(400).json({ error: err.message });
  }
});

router.post('/:id/refresh-models', async (req, res) => {
  try {
    const existing = await pool.query('SELECT * FROM providers WHERE id = $1', [req.params.id]);
    if (existing.rows.length === 0) return res.status(404).json({ error: 'Provider not found' });

    const p = existing.rows[0];
    const apiKey = decryptApiKey(p.api_key_encrypted);
    const discoveredModels = await fetchModelsForProvider(p.provider_type, p.base_url, apiKey);

    const client = await pool.connect();
    try {
      await client.query('BEGIN');
      await client.query('DELETE FROM models WHERE provider_id = $1', [p.id]);
      const insertedModels = [];
      for (const m of discoveredModels) {
        const modelRes = await client.query(
          `INSERT INTO models (provider_id, model_id, display_name, supports_thinking, supports_vision, supports_files, supports_search_grounding, context_window)
           VALUES ($1, $2, $3, $4, $5, $6, $7, $8)
           RETURNING *`,
          [
            p.id,
            m.modelId,
            m.displayName,
            m.supportsThinking,
            m.supportsVision,
            m.supportsFiles,
            Boolean(m.supportsSearchGrounding),
            m.contextWindow,
          ]
        );
        insertedModels.push(modelRes.rows[0]);
      }
      await client.query('UPDATE providers SET updated_at = NOW() WHERE id = $1', [p.id]);
      await client.query('COMMIT');
      res.json({ models: insertedModels });
    } catch (dbErr) {
      await client.query('ROLLBACK');
      throw dbErr;
    } finally {
      client.release();
    }
  } catch (err) {
    res.status(400).json({ error: err.message });
  }
});

router.delete('/:id', async (req, res) => {
  try {
    await pool.query('DELETE FROM providers WHERE id = $1', [req.params.id]);
    res.status(204).end();
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

export default router;
