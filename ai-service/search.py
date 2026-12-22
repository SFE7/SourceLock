from google import genai

client = genai.Client()  # reads GEMINI_API_KEY

text = open("policy.txt", encoding="utf-8").read()
size, overlap = 300, 60
chunks = [text[i:i + size] for i in range(0, len(text), size - overlap)]

def embed(content):
    result = client.models.embed_content(model="gemini-embedding-2", contents=content)
    return result.embeddings[0].values

def similarity(a, b):
    dot = sum(x * y for x, y in zip(a, b))
    return dot / (sum(x * x for x in a) ** 0.5 * sum(y * y for y in b) ** 0.5)

vectors = [embed(f"title: none | text: {c}") for c in chunks]

question = input("Your question: ")
q = embed(f"task: search result | query: {question}")

ranked = sorted(range(len(chunks)), key=lambda i: similarity(q, vectors[i]), reverse=True)
sources = "\n\n".join(f"[{i + 1}] {chunks[i]}" for i in ranked[:2])

prompt = f"""Answer using only the sources below, in the language of the question.
Cite the source number, like [1]. If the answer is not there, say you don't know.

Sources:
{sources}

Question: {question}"""

answer = client.models.generate_content(model="gemini-3.5-flash-lite", contents=prompt)
print(answer.text)