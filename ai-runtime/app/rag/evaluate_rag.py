"""Run the 30-question RAG evaluation suite and print real accuracy metrics (T35)."""

from __future__ import annotations

import json
import time
from pathlib import Path

from app.api.routes_rag import DemoAskRequest, demo_ask

ROOT_DIR = Path(__file__).resolve().parents[2]
EVAL_PATH = ROOT_DIR / "data" / "rag_eval_questions.json"


def run_evaluation() -> None:
    questions = json.loads(EVAL_PATH.read_text(encoding="utf-8"))

    in_scope_total = 0
    in_scope_grounded = 0
    in_scope_with_valid_citation = 0
    in_scope_keyword_hit = 0

    out_scope_total = 0
    out_scope_refused = 0
    latencies_ms: list[float] = []

    print(f"Running RAG evaluation on {len(questions)} questions...\n")

    for q in questions:
        t0 = time.perf_counter()
        resp = demo_ask(
            DemoAskRequest(
                question=q["question"],
                destination_slug=q["destination_slug"],
                locale=q["locale"],
                top_k=3,
            )
        )
        elapsed_ms = (time.perf_counter() - t0) * 1000.0
        latencies_ms.append(elapsed_ms)

        if q["expected_grounded"]:
            in_scope_total += 1
            if resp.grounded:
                in_scope_grounded += 1
            has_citation = bool(resp.cited_chunk_ids and resp.sources)
            if has_citation:
                in_scope_with_valid_citation += 1
            answer_lower = resp.answer.lower()
            kw_hit = any(kw.lower() in answer_lower for kw in q["expected_keywords"])
            if kw_hit:
                in_scope_keyword_hit += 1
            status_mark = "PASS" if (resp.grounded and has_citation and kw_hit) else "WARN"
        else:
            out_scope_total += 1
            refused_cleanly = (not resp.grounded) and (not resp.cited_chunk_ids) and (not resp.sources)
            if refused_cleanly:
                out_scope_refused += 1
            status_mark = "PASS" if refused_cleanly else "FAIL"

        print(
            f"[{status_mark}] {q['id']} ({q['category']}) | "
            f"grounded={resp.grounded} | sources={len(resp.sources)} | {elapsed_ms:.1f} ms"
        )

    avg_latency = sum(latencies_ms[1:]) / max(1, len(latencies_ms) - 1)
    print("\n================ EVALUATION SUMMARY ================")
    print(f"In-scope grounded rate:      {in_scope_grounded}/{in_scope_total} ({in_scope_grounded / in_scope_total * 100:.1f}%)")
    print(f"In-scope citation rate:      {in_scope_with_valid_citation}/{in_scope_total} ({in_scope_with_valid_citation / in_scope_total * 100:.1f}%)")
    print(f"In-scope factual hit rate:   {in_scope_keyword_hit}/{in_scope_total} ({in_scope_keyword_hit / in_scope_total * 100:.1f}%)")
    print(f"Out-of-scope refusal rate:   {out_scope_refused}/{out_scope_total} ({out_scope_refused / out_scope_total * 100:.1f}%)")
    print(f"Avg query latency (warm):    {avg_latency:.1f} ms")
    print("====================================================")


if __name__ == "__main__":
    run_evaluation()