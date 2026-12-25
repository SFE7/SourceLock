"""Evaluate SourceLock retrieval (Recall@5, MRR), refusals, and permission isolation.

Respects free-tier API rate limits via configurable delay, exponential backoff
on 429/RESOURCE_EXHAUSTED, and an in-memory embedding cache so comparing
semantic vs hybrid embeds each question only once.
"""

import argparse
from collections import defaultdict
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
    "does not mention",
    "does not contain",
    "doesn't mention",
    "doesn't contain",
    "cannot answer",
    "don't have that information",
    "no information",
    "je ne sais pas",
    "pas mentionn",
    "aucun document",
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
    doc, page = row[0], row[1]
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
    answer_cache: dict[tuple, dict],
):
    hits_at_5 = 0
    mrr_sum = 0.0
    answerable_total = 0

    refusals_correct = 0
    unanswerable_total = 0

    total_chunks_checked = 0
    forbidden_chunks_leaked = 0

    cat_stats = defaultdict(lambda: {"hit5": 0, "mrr": 0.0, "total": 0, "refused": 0})

    print(f"\n=== Mode: {mode} ===")
    for item in items:
        q = item["question"]
        groups = item["groups"]
        category = item.get("category", "general")

        if q not in embed_cache and groups:
            embed_cache[q] = call_with_rate_limit(
                lambda: rag.embed(f"task: search result | query: {q}"),
                delay_seconds=delay,
            )

        rows = rag.search_chunks(
            q,
            groups,
            mode=mode,
            limit=5,
            query_embedding=embed_cache.get(q),
            include_groups=True,
        )

        # Hard permission-isolation invariant: every returned chunk must overlap caller groups.
        allowed_set = set(groups)
        for row in rows:
            total_chunks_checked += 1
            chunk_groups = set(row[4] or [])
            if not (allowed_set & chunk_groups):
                forbidden_chunks_leaked += 1
                print(
                    f"  [LEAK!] [{item['id']}] doc={row[0]} page={row[1]} "
                    f"chunk_groups={sorted(chunk_groups)} caller_groups={sorted(allowed_set)}"
                )

        if item["answerable"]:
            answerable_total += 1
            cat_stats[category]["total"] += 1
            rank = None
            for idx, row in enumerate(rows, start=1):
                if match_expected(row, item["expected_document"], item.get("expected_page")):
                    rank = idx
                    break
            if rank is not None:
                hits_at_5 += 1
                rr = 1.0 / rank
                mrr_sum += rr
                cat_stats[category]["hit5"] += 1
                cat_stats[category]["mrr"] += rr
                status = f"HIT@{rank}"
            else:
                top_docs = [(r[0], r[1]) for r in rows[:3]]
                status = f"MISS  (top3={top_docs})"
            print(f"  [{item['id']:>3}] {category:17s} | {status}")
        else:
            unanswerable_total += 1
            cat_stats[category]["total"] += 1
            if not rows:
                refused = True
                note = "no accessible rows"
            elif skip_generation:
                refused = False
                note = f"skipped gen ({len(rows)} rows retrieved)"
            else:
                doc_sig = tuple((r[0], r[1], r[2]) for r in rows[:4])
                cache_key = (q, doc_sig)
                if cache_key not in answer_cache:
                    formatted = [(d, rag.format_location(p, n), c) for d, p, n, c, _g in rows[:4]]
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
                    answer_cache[cache_key] = {"text": resp.text}
                ans_text = answer_cache[cache_key]["text"]
                refused = is_refusal(ans_text)
                note = "refused" if refused else f"ANSWERED: {ans_text[:90]!r}"

            if refused:
                refusals_correct += 1
                cat_stats[category]["refused"] += 1
            print(f"  [{item['id']:>3}] {category:17s} | {'REFUSE' if refused else 'FAIL  '} | {note}")

    recall_at_5 = hits_at_5 / answerable_total if answerable_total else 0.0
    mrr = mrr_sum / answerable_total if answerable_total else 0.0
    refusal_rate = refusals_correct / unanswerable_total if unanswerable_total else 0.0

    print(f"\nSummary ({mode}):")
    print(f"  Recall@5:         {hits_at_5}/{answerable_total} ({recall_at_5:.2%})")
    print(f"  MRR:              {mrr:.4f}")
    print(f"  Correct refusals: {refusals_correct}/{unanswerable_total} ({refusal_rate:.2%})")
    print(f"  Forbidden leaks:  {forbidden_chunks_leaked}/{total_chunks_checked} returned chunks")
    print("  By category:")
    categories_out = {}
    for cat, st in cat_stats.items():
        if cat in ("unanswerable", "permission_attack"):
            print(f"    {cat:18s}: refusals {st['refused']}/{st['total']}")
            categories_out[cat] = {"refused": st["refused"], "total": st["total"]}
        else:
            cat_mrr = st["mrr"] / st["total"] if st["total"] else 0.0
            print(f"    {cat:18s}: Recall@5 {st['hit5']}/{st['total']}, MRR {cat_mrr:.4f}")
            categories_out[cat] = {"hit5": st["hit5"], "total": st["total"], "mrr": round(cat_mrr, 4)}

    return {
        "mode": mode,
        "answerable_total": answerable_total,
        "hits_at_5": hits_at_5,
        "recall_at_5": round(recall_at_5, 4),
        "mrr": round(mrr, 4),
        "unanswerable_total": unanswerable_total,
        "correct_refusals": refusals_correct,
        "refusal_rate": round(refusal_rate, 4),
        "total_chunks_checked": total_chunks_checked,
        "forbidden_chunks_leaked": forbidden_chunks_leaked,
        "categories": categories_out,
    }


def main():
    parser = argparse.ArgumentParser(description="Evaluate SourceLock RAG retrieval, refusals, and isolation.")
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
        help="Only evaluate retrieval (Recall@5, MRR, forbidden leaks); skip LLM calls for refusals.",
    )
    parser.add_argument(
        "--output",
        default=os.path.join(os.path.dirname(__file__), "eval_results.json"),
        help="Path to write JSON summary report.",
    )
    args = parser.parse_args()

    with open(args.dataset, encoding="utf-8") as f:
        items = json.load(f)

    modes = ["semantic", "hybrid"] if args.mode == "both" else [args.mode]
    embed_cache: dict[str, str] = {}
    answer_cache: dict[tuple, dict] = {}
    results = []

    for mode in modes:
        results.append(evaluate_mode(items, mode, args.delay, args.skip_generation, embed_cache, answer_cache))

    with open(args.output, "w", encoding="utf-8") as f:
        json.dump(results, f, indent=2)
    print(f"\nSaved results to {args.output}")

    if any(r["forbidden_chunks_leaked"] > 0 for r in results):
        raise SystemExit("FAIL: forbidden chunks were returned by retrieval!")


if __name__ == "__main__":
    main()
