import { Router } from 'express';
import { pool } from '../db.js';

const router = Router();

function sanitizeCommand(raw) {
  return (raw || '')
    .toString()
    .trim()
    .replace(/^\/+/, '')
    .replace(/\s+/g, '_')
    .replace(/[^\p{L}\p{N}_-]/gu, '');
}

router.get('/', async (_req, res) => {
  try {
    const result = await pool.query('SELECT * FROM skills ORDER BY command_name ASC');
    res.json({ skills: result.rows });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

router.post('/', async (req, res) => {
  const { command_name, title, description = '', system_instructions } = req.body || {};
  const cleanCmd = sanitizeCommand(command_name);
  if (!cleanCmd || !title || !system_instructions) {
    return res.status(400).json({
      error: 'command_name, title, and system_instructions are required',
    });
  }
  try {
    const result = await pool.query(
      `INSERT INTO skills (command_name, title, description, system_instructions)
       VALUES ($1, $2, $3, $4)
       ON CONFLICT (command_name) DO UPDATE SET
         title = EXCLUDED.title,
         description = EXCLUDED.description,
         system_instructions = EXCLUDED.system_instructions,
         updated_at = NOW()
       RETURNING *`,
      [cleanCmd, title.trim(), description.trim(), system_instructions.trim()]
    );
    res.status(201).json({ skill: result.rows[0] });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

router.patch('/:id', async (req, res) => {
  const { command_name, title, description, system_instructions } = req.body || {};
  const cleanCmd = command_name ? sanitizeCommand(command_name) : null;
  try {
    const result = await pool.query(
      `UPDATE skills
       SET command_name = COALESCE($1, command_name),
           title = COALESCE($2, title),
           description = COALESCE($3, description),
           system_instructions = COALESCE($4, system_instructions),
           updated_at = NOW()
       WHERE id = $5
       RETURNING *`,
      [
        cleanCmd,
        title?.trim() ?? null,
        description?.trim() ?? null,
        system_instructions?.trim() ?? null,
        req.params.id,
      ]
    );
    if (result.rows.length === 0) return res.status(404).json({ error: 'Skill not found' });
    res.json({ skill: result.rows[0] });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

router.delete('/:id', async (req, res) => {
  try {
    await pool.query('DELETE FROM skills WHERE id = $1', [req.params.id]);
    res.status(204).end();
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

export default router;
