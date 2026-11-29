import 'dotenv/config';
import express from 'express';
import cors from 'cors';
import helmet from 'helmet';
import { initDatabase, pool } from './db.js';
import providersRouter from './routes/providers.js';
import chatsRouter from './routes/chats.js';
import skillsRouter from './routes/skills.js';

const app = express();
const port = Number(process.env.PORT || 3000);

app.use(helmet());
app.use(cors({ origin: process.env.CORS_ORIGIN || '*' }));
app.use(express.json({ limit: '25mb' }));

app.get('/health', async (_req, res) => {
  try {
    await pool.query('SELECT 1');
    res.json({ status: 'ok', database: 'postgresql', timestamp: new Date().toISOString() });
  } catch (err) {
    res.status(503).json({ status: 'error', error: err.message });
  }
});

app.use('/api/providers', providersRouter);
app.use('/api/chats', chatsRouter);
app.use('/api/skills', skillsRouter);

initDatabase()
  .then(() => {
    app.listen(port, () => {
      console.log(`AetherChat Node.js + PostgreSQL backend listening on port ${port}`);
    });
  })
  .catch((err) => {
    console.error('Failed to initialize PostgreSQL schema:', err);
    process.exit(1);
  });
