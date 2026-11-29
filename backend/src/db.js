import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import pg from 'pg';

const { Pool } = pg;
const __dirname = path.dirname(fileURLToPath(import.meta.url));

export const pool = new Pool({
  connectionString:
    process.env.DATABASE_URL || 'postgres://aether:aether_secret@localhost:5432/aetherchat',
});

export async function initDatabase() {
  const schemaPath = path.join(__dirname, '..', 'schema.sql');
  const schemaSql = fs.readFileSync(schemaPath, 'utf8');
  await pool.query(schemaSql);
  await pool.query(`
    ALTER TABLE models ADD COLUMN IF NOT EXISTS supports_search_grounding BOOLEAN NOT NULL DEFAULT FALSE;
    ALTER TABLE messages ADD COLUMN IF NOT EXISTS grounding_sources_json JSONB NOT NULL DEFAULT '[]'::jsonb;
  `);
}
