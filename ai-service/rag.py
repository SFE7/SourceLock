import psycopg
from google import genai
from google.genai import types

client = genai.Client()
DB = "host=localhost port=5433 dbname=sourcelock user=sourcelock password=123"

def embed(content):
    result = client.models.embed_content(
        model="gemini-embedding-2",
        contents=content,
        config=types.EmbedContentConfig(output_dimensionality=768),
    )
    return str(result.embeddings[0].values)