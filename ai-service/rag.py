import os
import psycopg
from dotenv import load_dotenv
from google import genai
from google.genai import types

load_dotenv()
client = genai.Client()
DB = os.environ["DB_CONNECTION"]

VALID_MODES = {"semantic", "hybrid"}
DEFAULT_RRF_K = 60


def embed(content):
    result = client.models.embed_content(
        model="gemini-embedding-2",
        contents=content,
        config=types.EmbedContentConfig(output_dimensionality=768),
    )
    return str(result.embeddings[0].values)


def format_location(page, chunk_no):
    return f"page {page}" if page is not None else f"chunk {chunk_no}"


def search_chunks(
    question: str,
    groups: list[str],
    mode: str = "hybrid",
    limit: int = 4,
    rrf_k: int = DEFAULT_RRF_K,
    query_embedding: str | None = None,
    include_groups: bool = False,
):
    """Return list of (document, page, chunk_no, content[, allowed_groups]) filtered by groups."""
    mode = (mode or "hybrid").lower()
    if mode not in VALID_MODES:
        raise ValueError(f"Unsupported search mode '{mode}'. Use 'semantic' or 'hybrid'.")

    if not groups:
        return []

    q = query_embedding if query_embedding is not None else embed(f"task: search result | query: {question}")
    candidate_limit = max(limit * 4, 20)
    extra_col = ", allowed_groups" if include_groups else ""
    extra_join_col = ", c.allowed_groups" if include_groups else ""

    with psycopg.connect(DB) as conn:
        if mode == "semantic":
            return conn.execute(
                f"""SELECT document, page, chunk_no, content{extra_col}
                    FROM chunks
                    WHERE allowed_groups && %s
                    ORDER BY embedding <=> %s::vector
                    LIMIT %s""",
                (groups, q, limit),
            ).fetchall()

        # Hybrid search: combine vector similarity and PostgreSQL full-text search
        # using Reciprocal Rank Fusion (RRF), with identical permission filter on both.
        return conn.execute(
            f"""WITH vec AS (
                    SELECT id,
                           ROW_NUMBER() OVER (ORDER BY embedding <=> %s::vector) AS rnk
                    FROM chunks
                    WHERE allowed_groups && %s
                    ORDER BY embedding <=> %s::vector
                    LIMIT %s
                ),
                fts AS (
                    SELECT id,
                           ROW_NUMBER() OVER (
                               ORDER BY ts_rank_cd(
                                   to_tsvector('english', content),
                                   websearch_to_tsquery('english', %s)
                               ) DESC
                           ) AS rnk
                    FROM chunks
                    WHERE allowed_groups && %s
                      AND to_tsvector('english', content) @@ websearch_to_tsquery('english', %s)
                    ORDER BY ts_rank_cd(
                        to_tsvector('english', content),
                        websearch_to_tsquery('english', %s)
                    ) DESC
                    LIMIT %s
                ),
                combined AS (
                    SELECT id, 1.0 / (%s + rnk) AS score FROM vec
                    UNION ALL
                    SELECT id, 1.0 / (%s + rnk) AS score FROM fts
                ),
                fused AS (
                    SELECT id, SUM(score) AS rrf_score
                    FROM combined
                    GROUP BY id
                )
                SELECT c.document, c.page, c.chunk_no, c.content{extra_join_col}
                FROM fused f
                JOIN chunks c ON c.id = f.id
                WHERE c.allowed_groups && %s
                ORDER BY f.rrf_score DESC
                LIMIT %s""",
            (
                q, groups, q, candidate_limit,
                question, groups, question, question, candidate_limit,
                rrf_k, rrf_k,
                groups, limit,
            ),
        ).fetchall()


def answer(question: str, groups: list[str], mode: str = "hybrid"):
    rows = search_chunks(question, groups, mode=mode, limit=4)
    if not rows:
        return {"answer": "I don't know: no accessible documents.", "sources": []}

    formatted = [(d, format_location(p, n), c) for d, p, n, c in rows]
    sources = "\n\n".join(f"[{d}, {where}] {c}" for d, where, c in formatted)
    prompt = f"""Answer using only the sources below, in the language of the question.
Cite the source in brackets. If the answer is not there, say you don't know.

Sources:
{sources}

Question: {question}"""
    response = client.models.generate_content(model="gemini-3.5-flash-lite", contents=prompt)
    return {
        "answer": response.text,
        "sources": [{"document": d, "location": w} for d, w, _ in formatted],
    }
