text = open("policy.txt", encoding="utf-8").read()

size, overlap = 300, 60
chunks = [text[i:i + size] for i in range(0, len(text), size - overlap)]

for number, chunk in enumerate(chunks, start=1):
    print(f"--- Chunk {number} ---")
    print(chunk)
    