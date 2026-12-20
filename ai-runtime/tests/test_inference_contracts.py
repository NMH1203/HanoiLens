"""Contract and anti-hallucination tests for Historical RAG AI Runtime (T34, T35, T36)."""

from __future__ import annotations

import json
import os
from pathlib import Path
from unittest.mock import patch

import pytest
from fastapi.testclient import TestClient

# Bật chế độ deterministic trong unit test để pytest chạy nhanh (<1s) trên mọi máy và CI
os.environ.setdefault("RAG_USE_DETERMINISTIC_EMBEDDING", "true")

from app.main import app  # noqa: E402
from app.rag.embedder import EMBEDDING_DIMENSION  # noqa: E402
from app.rag.generator import (  # noqa: E402
    REFUSAL_MESSAGE_EN,
    REFUSAL_MESSAGE_VI,
)

ROOT_DIR = Path(__file__).resolve().parents[1]
HERITAGE_SOURCES_PATH = ROOT_DIR / "data" / "heritage_sources.json"
EVAL_QUESTIONS_PATH = ROOT_DIR / "data" / "rag_eval_questions.json"

client = TestClient(app)


SAMPLE_EVIDENCE_VAN_MIEU = [
    {
        "chunk_id": "0193b6a0-0002-7000-8000-000000000003",
        "title": "Kiến trúc và ý nghĩa biểu tượng Khuê Văn Các",
        "content": (
            "Khuê Văn Các được xây dựng vào mùa thu năm Ất Sửu 1805 dưới triều vua Gia Long nhà Nguyễn. "
            "Từ năm 1997, Khuê Văn Các chính thức được chọn làm biểu tượng của Thủ đô Hà Nội."
        ),
        "source_title": "Hồ sơ Di tích Quốc gia Đặc biệt Văn Miếu – Quốc Tử Giám",
        "source_url": "https://vanmieu.gov.vn/khue-van-cac-bieu-tuong-cua-thu-do-ha-noi/",
        "score": 0.89,
    }
]


def test_health_endpoint() -> None:
    response = client.get("/health")
    assert response.status_code == 200
    body = response.json()
    assert body["status"] == "ok"
    assert body["service"] == "ai-runtime"


def test_embed_endpoint_returns_768_dim_vector_matching_backend_contract() -> None:
    """Matches HttpRagInferenceClient.embedQuestion() in T36."""
    response = client.post(
        "/internal/rag/embed",
        json={"text": "Khuê Văn Các được xây dựng vào năm nào?"},
    )
    assert response.status_code == 200
    body = response.json()
    assert body["dimension"] == EMBEDDING_DIMENSION
    assert isinstance(body["embedding"], list)
    assert len(body["embedding"]) == EMBEDDING_DIMENSION
    assert all(isinstance(v, (int, float)) for v in body["embedding"])


def test_embed_endpoint_rejects_blank_text() -> None:
    response = client.post("/internal/rag/embed", json={"text": "   "})
    assert response.status_code == 422


def test_embed_batch_and_chunk_endpoints() -> None:
    batch_resp = client.post(
        "/internal/rag/embed-batch",
        json={"texts": ["Văn Miếu Quốc Tử Giám", "Hoàng thành Thăng Long"]},
    )
    assert batch_resp.status_code == 200
    batch_body = batch_resp.json()
    assert batch_body["dimension"] == EMBEDDING_DIMENSION
    assert len(batch_body["embeddings"]) == 2
    assert all(len(vec) == EMBEDDING_DIMENSION for vec in batch_body["embeddings"])

    long_text = " ".join(["Lịch sử Thăng Long Hà Nội nghìn năm văn hiến."] * 80)
    chunk_resp = client.post(
        "/internal/rag/chunk",
        json={"text": long_text, "max_words": 100, "overlap": 20},
    )
    assert chunk_resp.status_code == 200
    chunk_body = chunk_resp.json()
    assert chunk_body["chunk_count"] >= 2
    assert len(chunk_body["chunks"]) == chunk_body["chunk_count"]


def test_answer_returns_grounded_response_with_verified_citations() -> None:
    """Matches HttpRagInferenceClient.generateAnswer() in T36."""
    response = client.post(
        "/internal/rag/answer",
        json={
            "question": "Khuê Văn Các được xây dựng năm nào và trở thành biểu tượng Hà Nội khi nào?",
            "locale": "vi",
            "destination_id": "van-mieu-quoc-tu-giam",
            "landmark_id": "0193b6a0-0001-7000-8000-000001000003",
            "evidence_chunks": SAMPLE_EVIDENCE_VAN_MIEU,
        },
    )
    assert response.status_code == 200
    body = response.json()
    assert body["grounded"] is True
    assert "1805" in body["answer"]
    assert body["cited_chunk_ids"] == ["0193b6a0-0002-7000-8000-000000000003"]
    assert len(body["sources"]) == 1
    assert body["sources"][0]["chunk_id"] == "0193b6a0-0002-7000-8000-000000000003"
    assert body["sources"][0]["source_title"].startswith("Hồ sơ Di tích")
    assert body["sources"][0]["source_url"].startswith("https://")
    assert body["refusal_reason"] is None


def test_answer_refuses_when_evidence_chunks_empty() -> None:
    response = client.post(
        "/internal/rag/answer",
        json={
            "question": "Khuê Văn Các được xây dựng năm nào?",
            "locale": "vi",
            "destination_id": "van-mieu-quoc-tu-giam",
            "evidence_chunks": [],
        },
    )
    assert response.status_code == 200
    body = response.json()
    assert body["grounded"] is False
    assert body["answer"] == REFUSAL_MESSAGE_VI
    assert body["cited_chunk_ids"] == []
    assert body["sources"] == []
    assert body["refusal_reason"] == "insufficient_evidence"


def test_answer_refuses_when_similarity_below_threshold() -> None:
    low_score_evidence = [{**SAMPLE_EVIDENCE_VAN_MIEU[0], "score": 0.21}]
    response = client.post(
        "/internal/rag/answer",
        json={
            "question": "What is the stock price of Tesla today?",
            "locale": "en",
            "destination_id": "van-mieu-quoc-tu-giam",
            "evidence_chunks": low_score_evidence,
        },
    )
    assert response.status_code == 200
    body = response.json()
    assert body["grounded"] is False
    assert body["answer"] == REFUSAL_MESSAGE_EN
    assert body["cited_chunk_ids"] == []
    assert body["sources"] == []
    assert body["refusal_reason"] == "insufficient_evidence"


def test_answer_refuses_out_of_scope_question_even_with_borderline_score() -> None:
    borderline_evidence = [{**SAMPLE_EVIDENCE_VAN_MIEU[0], "score": 0.50}]
    response = client.post(
        "/internal/rag/answer",
        json={
            "question": "Giá Bitcoin và Ethereum trên sàn Binance hôm nay tăng hay giảm?",
            "locale": "vi",
            "destination_id": "van-mieu-quoc-tu-giam",
            "evidence_chunks": borderline_evidence,
        },
    )
    assert response.status_code == 200
    body = response.json()
    assert body["grounded"] is False
    assert body["cited_chunk_ids"] == []
    assert body["sources"] == []
    assert body["refusal_reason"] == "out_of_scope_question"


def test_answer_blocks_hallucinated_citation_ids_from_llm() -> None:
    """Defense-in-depth: if an external LLM fabricates chunk_id, generator must reject it."""
    with patch(
        "app.rag.generator._call_external_llm",
        return_value=("Câu trả lời bịa đặt.", ["fabricated-chunk-id-999"]),
    ):
        response = client.post(
            "/internal/rag/answer",
            json={
                "question": "Khuê Văn Các được xây dựng vào năm nào?",
                "locale": "vi",
                "destination_id": "van-mieu-quoc-tu-giam",
                "evidence_chunks": SAMPLE_EVIDENCE_VAN_MIEU,
            },
        )
    assert response.status_code == 200
    body = response.json()
    assert body["grounded"] is False
    assert body["cited_chunk_ids"] == []
    assert body["sources"] == []
    assert body["refusal_reason"] == "citation_validation_failed"


def test_heritage_sources_and_eval_questions_integrity() -> None:
    sources = json.loads(HERITAGE_SOURCES_PATH.read_text(encoding="utf-8"))
    assert len(sources) >= 50
    for item in sources:
        assert item["source_id"]
        assert item["destination_slug"]
        assert item["content"].strip()
        assert item["source_title"].strip()
        assert item["source_url"].startswith(("http://", "https://"))

    eval_items = json.loads(EVAL_QUESTIONS_PATH.read_text(encoding="utf-8"))
    assert len(eval_items) == 30
    categories = [q["category"] for q in eval_items]
    assert categories.count("preview_destination") == 10
    assert categories.count("onsite_landmark") == 10
    assert categories.count("out_of_scope") == 10