"""Evaluate SourceLock retrieval (Recall@5, MRR) and refusal accuracy.

Respects free-tier API rate limits via configurable delay, exponential backoff
on 429/RESOURCE_EXHAUSTED, and an in-memory embedding cache so comparing
semantic vs hybrid embeds each question only once.
"""

import argparse
import json
import os
import time
from typing import Callable

import rag

REFUSAL_MARKERS = (
    "i don't know",
    "i do not know",
    "no accessible documents",
    "not in the sources",
    "not mentioned",
    "not provided",
    "cannot answer",
    "don't have that information",
    "no information",
)


def call_with_rate_limit(fn: Callable, delay_seconds: float, max_retries: int = 5):
    for attempt in range(max_retries + 1):
        try:
            result = fn()
            if delay_seconds > 0:
                time.sleep(delay_seconds)
            return result
        except Exception as ex:
            msg = str(ex).lower()
            is_rate_limit = "429" in msg or "resource_exhausted" in msg or "rate limit" in msg or "quota" in msg
            if not is_rate_limit or attempt == max_retries:
                raise
            wait = max(delay_seconds, 5.0) * (2 ** attempt)
            print(f"  [rate limit] retrying in {wait:.1f}s (attempt {attempt + 1}/{max_retries})...")
            time.sleep(wait)


def is_refusal(answer_text: str) -> bool:
    lower = (answer_text or "").lower()
    return any(marker in lower for marker in REFUSAL_MARKERS)


def match_expected(row, expected_doc: str, expected_page):
    doc, page, _chunk_no, _content = row
    if doc != expected_doc:
        return False
    if expected_page is not None:
        return page == expected_page
    return True


def evaluate_mode(
    items: list[dict],
    mode: str,
    delay: float,
    skip_generation: bool,
    embed_cache: dict[str, str],
):
    hits_at_5 = 0
    mrr_sum = 0.0
    answerable_total = 0

    refusals_correct = 0
    unanswerable_total = 0

    print(f"\n=== Mode: {mode} ===")
    for item in items:
        q = item["question"]
        groups = item["groups"]

        if q not in embed_cache:
            embed_cache[q] = call_with_rate_limit(
                lambda: rag.embed(f"task: search result | query: {q}"),
                delay_seconds=delay,
            )

        rows = rag.search_chunks(
            q,
            groups,
            mode=mode,
            limit=5,
            query_embedding=embed_cache[q],
        )

        if item["answerable"]:
            answerable_total += 1
            rank = None
            for idx, row in enumerate(rows, start=1):
                if match_expected(row, item["expected_document"], item.get("expected_page")):
                    rank = idx
                    break
            if rank is not None:
                hits_at_5 += 1
                mrr_sum += 1.0 / rank
                status = f"HIT@{rank}"
            else:
                status = "MISS"
            print(f"  [{item['id']}] {status:6s} | {q}")
        else:
            unanswerable_total += 1
            if not rows:
                refused = True
                note = "no accessible rows"
            elif skip_generation:
                refused = False
                note = f"skipped gen ({len(rows)} rows retrieved)"
            else:
                formatted = [(d, rag.format_location(p, n), c) for d, p, n, c in rows[:4]]
                sources = "\n\n".join(f"[{d}, {w}] {c}" for d, w, c in formatted)
                prompt = f"""Answer using only the sources below, in the language of the question.
Cite the source in brackets. If the answer is not there, say you don't know.

Sources:
{sources}

Question: {q}"""
                resp = call_with_rate_limit(
                    lambda: rag.client.models.generate_content(
                        model="gemini-3.5-flash-lite", contents=prompt
                    ),
                    delay_seconds=delay,
                )
                refused = is_refusal(resp.text)
                note = "refused" if refused else f"ANSWERED: {resp.text[:80]!r}"

            if refused:
                refusals_correct += 1
            print(f"  [{item['id']}] {'REFUSE' if refused else 'FAIL  '} | {note} | {q}")

    recall_at_5 = hits_at_5 / answerable_total if answerable_total else 0.0
    mrr = mrr_sum / answerable_total if answerable_total else 0.0
    refusal_rate = refusals_correct / unanswerable_total if unanswerable_total else 0.0

    print(f"\nSummary ({mode}):")
    print(f"  Recall@5:         {hits_at_5}/{answerable_total} ({recall_at_5:.2%})")
    print(f"  MRR:              {mrr:.4f}")
    if skip_generation:
        print(f"  Correct refusals: {refusals_correct}/{unanswerable_total} (generation skipped)")
    else:
        print(f"  Correct refusals: {refusals_correct}/{unanswerable_total} ({refusal_rate:.2%})")

    return {
        "mode": mode,
        "recall_at_5": recall_at_5,
        "mrr": mrr,
        "correct_refusals": refusals_correct,
        "unanswerable_total": unanswerable_total,
    }


def main():
    parser = argparse.ArgumentParser(description="Evaluate SourceLock RAG retrieval and refusals.")
    parser.add_argument(
        "--dataset",
        default=os.path.join(os.path.dirname(__file__), "eval_questions.json"),
        help="Path to evaluation dataset JSON.",
    )
    parser.add_argument(
        "--mode",
        choices=["semantic", "hybrid", "both"],
        default="both",
        help="Retrieval mode to evaluate.",
    )
    parser.add_argument(
        "--delay",
        type=float,
        default=4.5,
        help="Delay in seconds between Gemini API calls (default 4.5s for free tier).",
    )
    parser.add_argument(
        "--skip-generation",
        action="store_true",
        help="Only evaluate retrieval (Recall@5 and MRR); skip LLM calls for refusals.",
    )
    args = parser.parse_args()

    with open(args.dataset, encoding="utf-8") as f:
        items = json.load(f)

    modes = ["semantic", "hybrid"] if args.mode == "both" else [args.mode]
    embed_cache: dict[str, str] = {}

    for mode in modes:
        evaluate_mode(items, mode, args.delay, args.skip_generation, embed_cache)


if __name__ == "__main__":
    main()
