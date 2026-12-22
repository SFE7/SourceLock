import sys
import psycopg
from rag import DB, client, embed

groups = sys.argv[1].split(",")
question = input("Your question: ")
q = embed(f"task: search result | query: {question}")

with psycopg.connect(DB) as conn:
    rows = conn.execute(
        """SELECT document, COALESCE('page ' || page, 'chunk ' || chunk_no), content
           FROM chunks WHERE allowed_groups && %s
           ORDER BY embedding <=> %s::vector LIMIT 4""",
        (groups, q),
    ).fetchall()

if not rows:
    sys.exit("I don't know: no accessible documents.")

sources = "\n\n".join(f"[{d}, {where}] {c}" for d, where, c in rows)

prompt = f"""Answer using only the sources below, in the language of the question.
Cite the source in brackets. If the answer is not there, say you don't know.

Sources:
{sources}

Question: {question}"""

answer = client.models.generate_content(model="gemini-3.5-flash-lite", contents=prompt)
print(answer.text)