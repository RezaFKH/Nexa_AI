# AetherChat Node.js + PostgreSQL Backend

## Quick Start with Docker Compose
```bash
cd backend
docker compose up --build
```

The API server will run on `http://localhost:3000` (use `http://10.0.2.2:3000` from the Android Emulator) and PostgreSQL on port `5432`.

## Manual Start
1. Ensure PostgreSQL 16+ is running and create a database `aetherchat`.
2. Copy `.env.example` to `.env` and configure `DATABASE_URL` and `ENCRYPTION_SECRET`.
3. Install dependencies and start:
   ```bash
   npm install
   npm start
   ```
   The server automatically applies `schema.sql` on startup.
