def chunk_text(text: str, size: int = 300, overlap: int = 60) -> list[str]:
    """Split text into chunks of up to `size` characters without cutting words."""
    words = text.split()
    if not words:
        return []

    chunks: list[str] = []
    start = 0
    while start < len(words):
        current: list[str] = []
        current_len = 0
        end = start

        while end < len(words):
            word = words[end]
            added = len(word) if not current else len(word) + 1
            if current and current_len + added > size:
                break
            current.append(word)
            current_len += added
            end += 1

        chunks.append(" ".join(current))
        if end >= len(words):
            break

        # Step backwards from `end` to keep ~`overlap` characters of full words.
        overlap_len = 0
        next_start = end
        while next_start > start + 1:
            word_len = len(words[next_start - 1]) + (1 if overlap_len > 0 else 0)
            if overlap_len + word_len > overlap:
                break
            overlap_len += word_len
            next_start -= 1

        start = next_start if next_start > start else end

    return chunks


if __name__ == "__main__":
    sample = open("policy.txt", encoding="utf-8").read()
    parts = chunk_text(sample, size=300, overlap=60)
    print(f"Created {len(parts)} chunks:\n")
    for i, part in enumerate(parts, start=1):
        print(f"--- Chunk {i} ({len(part)} chars) ---")
        print(part)
        print()
