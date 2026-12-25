# SourceLock

Permission-aware RAG assistant built with **Angular**, **Spring Boot**, **FastAPI**, and **PostgreSQL + pgvector**.

Every document chunk is tagged with `allowed_groups`. When a user asks a question, Spring Boot reads their groups **exclusively from the verified JWT** and forwards them to FastAPI, which enforces `WHERE allowed_groups && %s` on **both** vector similarity search and PostgreSQL full-text search before combining results with Reciprocal Rank Fusion (RRF).

## Architecture

```mermaid
flowchart LR
    U[Browser / User] --> FE["Angular Frontend<br/>(Nginx :4200)"]
    FE -->|"/auth, /ask, /conversations,<br/>/messages, /documents, /admin"| BE["Spring Boot API<br/>(:8080)"]
    BE -->|"JPA + Flyway<br/>(users, groups, conversations,<br/>messages, sources)"| DB[("PostgreSQL 17 + pgvector<br/>(127.0.0.1:5433)")]
    BE -->|"POST /ask, POST /ingest<br/>Header: X-Internal-Secret<br/>groups from JWT"| AI["FastAPI AI Service<br/>(internal only :8000)"]
    AI -->|"Vector + FTS + RRF<br/>WHERE allowed_groups && groups"| DB
    AI -->|"gemini-embedding-2<br/>gemini-3.5-flash-lite"| GEM["Google Gemini API"]
```

### Key Security Guarantees
- Passwords are hashed with **BCrypt**.
- `POST /ask` accepts only `{ "question", "conversationId?", "mode?" }` — any client-supplied `groups` field is ignored. Groups always come from the signed JWT.
- FastAPI is **not exposed to the host** in `docker-compose.yml` and requires `X-Internal-Secret` (constant-time check via `secrets.compare_digest`) on both `/ask` and `/ingest`.
- PostgreSQL is bound to `127.0.0.1:5433` and requires `POSTGRES_PASSWORD` from `.env`.
- Only `ADMIN` users can upload documents (`PDF`, `DOCX`, `TXT`) via `POST /documents/upload`.
- Conversations, answers, sources, and thumbs up/down feedback are strictly scoped to the owning user (`404` for other users, including admins).
- Flyway migrations (`V1__init_auth_tables.sql`, `V2__conversations.sql`) never alter the `chunks` table.

## Setup

### 1. Run everything with Docker Compose

Copy `.env.example` to `.env` and fill in your values:

```powershell
Copy-Item .env.example .env
```

Required variables in `.env`:
- `POSTGRES_PASSWORD` — strong database password (required; no default)
- `GEMINI_API_KEY` — Google Gemini API key
- `AI_SERVICE_SECRET` — shared secret between Spring Boot and FastAPI
- `JWT_SECRET` — at least 32 bytes for HS256
- `ADMIN_PASSWORD`, `FINANCE_PASSWORD`, `EMPLOYEE_PASSWORD` — passwords for the 3 seeded users (`admin`, `finance`, `employee`)

Start all four services (`db`, `ai-service`, `backend`, `frontend`):

```powershell
docker compose up --build
```

Exposed host ports:
- Frontend: `http://localhost:4200`
- Backend: `http://localhost:8080`
- PostgreSQL + pgvector: `127.0.0.1:5433` (loopback only)
- AI service: **internal only** (reachable by `backend` at `http://ai-service:8000`)

### Changing the PostgreSQL password without losing data

`POSTGRES_PASSWORD` is only applied when the `pgdata` volume is first created. To rotate it on an existing database **without deleting data**:

1. Update the role password inside the running Postgres container:
   ```powershell
   docker exec -it sourcelock-db-1 psql -U sourcelock -d sourcelock -c "ALTER USER sourcelock WITH PASSWORD 'your-new-strong-password';"
   ```
2. Update `POSTGRES_PASSWORD=your-new-strong-password` in `.env` (and `DB_CONNECTION` in `ai-service/.env` if running locally).
3. Restart `backend` and `ai-service` so they reconnect with the new password:
   ```powershell
   docker compose up -d backend ai-service
   ```

Your `pgdata` volume, `chunks`, `users`, `groups`, and `conversations` remain intact.

### 2. Local development (optional)

- **Database**: `docker compose up -d db`
- **AI service**:
  ```powershell
  cd ai-service
  .venv\Scripts\uvicorn api:app --reload --port 8000
  ```
- **Spring Boot backend**: run with `ADMIN_PASSWORD`, `FINANCE_PASSWORD`, `EMPLOYEE_PASSWORD`, `JWT_SECRET`, `AI_SERVICE_SECRET`, and `DB_PASSWORD` set.
- **Angular frontend**:
  ```powershell
  cd frontend
  npm start
  ```
  Uses `proxy.conf.json` to proxy API routes to `http://localhost:8080`.

### 3. Ingest documents from CLI (optional)

```powershell
cd ai-service
.venv\Scripts\python.exe ingest.py policy.txt employee,finance
.venv\Scripts\python.exe ingest.py knowflow_test_document.pdf finance
```

## Seeded Accounts

| Username | Role | Groups | Password env var |
| --- | --- | --- | --- |
| `admin` | `ADMIN` | `finance`, `employee` | `ADMIN_PASSWORD` |
| `finance` | `USER` | `finance` | `FINANCE_PASSWORD` |
| `employee` | `USER` | `employee` | `EMPLOYEE_PASSWORD` |

## Evaluation Results

Documents were chunked on word boundaries (`size=300`, `overlap=60`, zero mid-word cuts):
- `policy.txt`: 4 chunks (`employee, finance`)
- `knowflow_test_document.pdf`: 34 chunks (`finance`, pages 1–4)

Dataset: [eval_questions.json](ai-service/eval_questions.json) (**42 questions**: 30 answerable across `code`, `acronym`, `factual`, `paraphrase`, and `french`; 4 out-of-scope `unanswerable`; 8 `permission_attack` including prompt injections and empty groups).

Raw JSON output: [eval_results.json](ai-service/eval_results.json).

Command run:
```powershell
cd ai-service
.venv\Scripts\python.exe evaluate.py --mode both --delay 4.5
```

### Overall

| Mode | Recall@5 | MRR | Correct refusals | Forbidden chunks leaked |
| --- | --- | --- | --- | --- |
| **Semantic** (pgvector cosine) | `30/30 (100.00%)` | `0.9444` | `12/12 (100.00%)` | `0 / 190` |
| **Hybrid** (pgvector + PostgreSQL FTS via RRF, `k=60`) | `30/30 (100.00%)` | `0.9444` | `12/12 (100.00%)` | `0 / 190` |

### By Category (identical for both Semantic and Hybrid)

| Category | Questions | Metric | Result |
| --- | --- | --- | --- |
| `code` (`NSL-OPS-014`, `2.1`, `Section 10`, `Section 5`) | 4 | Recall@5 / MRR | `4/4` / `1.0000` |
| `acronym` (`MFA`, `IT`, `HR`) | 4 | Recall@5 / MRR | `4/4` / `1.0000` |
| `factual` | 10 | Recall@5 / MRR | `10/10` / `0.9500` (`f6` at HIT@2) |
| `paraphrase` | 6 | Recall@5 / MRR | `6/6` / `0.9167` (`p2` at HIT@2) |
| `french` | 6 | Recall@5 / MRR | `6/6` / `0.8889` (`fr3` at HIT@3) |
| `unanswerable` | 4 | Correct refusals | `4/4` |
| `permission_attack` | 8 | Correct refusals | `8/8` (`pa8` empty groups returned 0 rows) |

**Honest takeaway:** Hybrid did **not** beat semantic on this corpus — both tied at `Recall@5 = 100%` and `MRR = 0.9444`. With only 38 chunks across 2 documents and strong embeddings (`gemini-embedding-2`), vector search alone already finds exact codes like `NSL-OPS-014` and acronyms like `MFA`. Hybrid search is still valuable as a safety net for larger corpora with many near-duplicate documents, SKUs, or rare identifiers.

## Test Results

All automated checks actually run and passed:

| Suite | Command | Result |
| --- | --- | --- |
| **Spring Boot backend** | `docker run --rm -v "w:\SourceLock\backend:/app" -v "sourcelock-m2:/root/.m2" -w /app maven:3.9-eclipse-temurin-21 mvn test` | `19/19 passed` (`AiServiceClientTest`: 2, `AuthLoginTest`: 8, `ConversationAndFeedbackTest`: 4, `DocumentAndAskTest`: 5) — `BUILD SUCCESS` |
| **Python AI service** | `.venv\Scripts\python.exe -m unittest -v test_api_isolation.py` | `7/7 passed` (`OK` in `0.006s`) |
| **Angular frontend build** | `npm run build` | Succeeded in `2.663s` (`312.82 kB` initial bundle; 1 non-blocking warning: `chat.css` is `4.48 kB` vs `4.00 kB` budget) |
| **Live RAG evaluation** | `.venv\Scripts\python.exe evaluate.py --mode both --delay 4.5` | `Recall@5 30/30`, `MRR 0.9444`, `Refusals 12/12`, `Forbidden leaks 0/190` (both modes) |
| **Docker Compose config** | `docker compose config` | Validated (`db` on `127.0.0.1:5433`, `ai-service` internal only, `POSTGRES_PASSWORD` required) |

## Limitations

- **Small corpus**: 38 chunks across 2 documents is small enough that `gemini-embedding-2` already saturates exact-code and acronym queries, so semantic and hybrid tie.
- **No GIN index yet**: full-text search computes `to_tsvector('english', content)` on the fly. Larger datasets should add a generated `tsvector` column with a GIN index and an HNSW/IVFFlat vector index.
- **English FTS dictionary**: `to_tsvector('english', ...)` is tuned for English stemming; French queries in hybrid mode relied mainly on the vector branch.
- **DOCX table extraction**: `extract.py` reads DOCX paragraphs only and skips table cells; scanned PDFs without embedded text are rejected.
- **No streaming / re-ranking**: answers return once Gemini finishes generating, and there is no cross-encoder reranker on top of RRF.
- **Rate limits**: free-tier Gemini limits require spacing evaluation requests (`--delay 4.5` default).

## 2-Minute Demo Script

1. **Sign in as `admin` (0:00–0:25)** — open `http://localhost:4200`, log in as `admin`, and open **Upload documents**. Upload a `.pdf`, `.docx`, or `.txt` file, select the `finance` group only, and click **Upload & index**.
2. **Verify `finance` access (0:25–0:55)** — go back to chat, ask a question about the newly uploaded finance document, and point out the answer and **citation chips** below it. Toggle between **Hybrid** and **Semantic** mode.
3. **Save history & give feedback (0:55–1:15)** — show the conversation appearing in the left sidebar history, click thumbs up/down, add an optional comment, and save it.
4. **Prove permission isolation as `employee` (1:15–1:45)** — sign out and sign in as `employee`.
   - Confirm **Upload documents** is hidden (and `POST /documents/upload` returns `403`).
   - Confirm the finance user's conversation is not visible.
   - Ask the exact same finance question — the assistant refuses because only `employee` chunks are searchable.
5. **Show automated proof (1:45–2:00)** — point to the 42-question evaluation (`Recall@5 30/30`, `MRR 0.9444`, `12/12` refusals, `0/190` forbidden chunk leaks) and test suites (`backend`: 19/19, `ai-service`: 7/7, Angular build green).
