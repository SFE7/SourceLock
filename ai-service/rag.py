import os
import psycopg
from dotenv import load_dotenv
from google import genai
from google.genai import types

load_dotenv()
client = genai.Client()
DB = os.environ["DB_CONNECTION"]

def embed(content):
    result = client.models.embed_content(
        model="gemini-embedding-2",
        contents=content,
        config=types.EmbedContentConfig(output_dimensionality=768),
    )
    return str(result.embeddings[0].values)

def answer(question, groups):
    q = embed(f"task: search result | query: {question}")
    with psycopg.connect(DB) as conn:
        rows = conn.execute(
            """SELECT document, COALESCE('page ' || page, 'chunk ' || chunk_no), content
               FROM chunks WHERE allowed_groups && %s
               ORDER BY embedding <=> %s::vector LIMIT 4""",
            (groups, q),
        ).fetchall()
    if not rows:
        return {"answer": "I don't know: no accessible documents.", "sources": []}

    sources = "\n\n".join(f"[{d}, {where}] {c}" for d, where, c in rows)
    prompt = f"""Answer using only the sources below, in the language of the question.
Cite the source in brackets. If the answer is not there, say you don't know.

Sources:
{sources}

Question: {question}"""
    response = client.models.generate_content(model="gemini-3.5-flash-lite", contents=prompt)
    return {
        "answer": response.text,
        "sources": [{"document": d, "location": w} for d, w, _ in rows],
    }