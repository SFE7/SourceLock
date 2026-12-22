import os
import sys
import psycopg
from rag import DB, embed
from extract import extract

path = sys.argv[1]
groups = sys.argv[2].split(",")
name = os.path.basename(path)
size, overlap = 300, 60

chunks = []
for page, text in extract(path):
    for i in range(0, len(text), size - overlap):
        piece = text[i:i + size].strip()
        if piece:
            chunks.append((page, piece))

if not chunks:
    sys.exit("No text found (is it a scanned PDF?)")

with psycopg.connect(DB) as conn:
    conn.execute("ALTER TABLE chunks ADD COLUMN IF NOT EXISTS page INT")
    conn.execute("ALTER TABLE chunks ADD COLUMN IF NOT EXISTS allowed_groups TEXT[]")
    conn.execute("DELETE FROM chunks WHERE document = %s", (name,))
    for number, (page, chunk) in enumerate(chunks, start=1):
            conn.execute(
            "INSERT INTO chunks (document, chunk_no, page, content, embedding, allowed_groups) VALUES (%s, %s, %s, %s, %s, %s)",
            (name, number, page, chunk, embed(f"title: none | text: {chunk}"), groups),
        )

print(f"Stored {len(chunks)} chunks from {name}")