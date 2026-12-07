"""Evidence-grounded answer generator with mandatory citation validation (T35).

Guarantees:
1. Answers are produced ONLY from provided evidence_chunks.
2. Every cited_chunk_id is strictly verified against the input evidence_chunks.
3. Out-of-scope or low-evidence questions return a polite refusal with grounded=False.
"""

from __future__ import annotations

import json
import os
import re
from typing import Any

import httpx
from pydantic import BaseModel, Field

DEFAULT_MIN_SIMILARITY: float = float(os.getenv("RAG_MIN_SIMILARITY_SCORE", "0.45"))

REFUSAL_MESSAGE_VI = (
    "Xin lỗi, kho tư liệu lịch sử hiện tại của Hanoi Lens không đủ bằng chứng xác thực "
    "để trả lời câu hỏi này trong phạm vi di tích đang chọn. "
    "Bạn vui lòng đặt câu hỏi liên quan trực tiếp đến lịch sử, kiến trúc hoặc các công trình của di tích nhé."
)

REFUSAL_MESSAGE_EN = (
    "Sorry, Hanoi Lens does not have sufficient verified historical evidence within the selected "
    "heritage scope to answer this question. Please ask about the history, architecture, "
    "or landmarks of this site."
)

# Các từ chức năng tiếng Việt/Anh phổ biến bỏ qua khi kiểm tra độ khớp từ khóa câu hỏi
_STOPWORDS = {
    "là", "gì", "ở", "đâu", "khi", "nào", "ai", "tại", "sao", "như", "thế", "có", "không",
    "của", "và", "với", "cho", "về", "trong", "được", "đã", "năm", "bao", "nhiêu",
    "hãy", "kể", "biết", "thêm", "giới", "thiệu", "một", "các", "những", "này", "đó",
    "the", "is", "are", "was", "were", "what", "where", "when", "who", "why", "how",
    "about", "tell", "me", "of", "in", "on", "at", "to", "for", "and", "or", "a", "an",
}


class EvidenceChunk(BaseModel):
    """A single retrieved historical passage from pgvector (or local demo index)."""

    chunk_id: str = Field(..., min_length=1, description="UUID or unique ID of the chunk.")
    title: str | None = Field(default=None, description="Optional article title.")
    content: str = Field(..., min_length=1, description="Verified historical text passage.")
    source_title: str = Field(..., min_length=1, description="Official source name.")
    source_url: str | None = Field(default=None, description="Official source URL.")
    score: float | None = Field(
        default=None,
        ge=-1.0,
        le=1.0,
        description="Cosine similarity score from pgvector (higher is more relevant).",
    )


class CitationSource(BaseModel):
    """Citation item returned alongside the grounded answer."""

    chunk_id: str
    source_title: str
    source_url: str | None = None


class RagAnswerRequest(BaseModel):
    """Internal request sent by Backend (T36) or standalone demo endpoint."""

    question: str = Field(..., min_length=1, max_length=1000)
    locale: str = Field(default="vi", pattern="^(vi|en)$")
    destination_id: str | None = Field(default=None)
    landmark_id: str | None = Field(default=None)
    evidence_chunks: list[EvidenceChunk] = Field(default_factory=list)


class RagAnswerResponse(BaseModel):
    """Grounded RAG response with verified citations."""

    answer: str
    grounded: bool
    cited_chunk_ids: list[str] = Field(default_factory=list)
    sources: list[CitationSource] = Field(default_factory=list)
    refusal_reason: str | None = Field(default=None)


def _refusal_response(locale: str, reason: str) -> RagAnswerResponse:
    message = REFUSAL_MESSAGE_EN if locale == "en" else REFUSAL_MESSAGE_VI
    return RagAnswerResponse(
        answer=message,
        grounded=False,
        cited_chunk_ids=[],
        sources=[],
        refusal_reason=reason,
    )


def _tokenize(text: str) -> set[str]:
    tokens = re.findall(r"[0-9a-zA-ZÀ-ỹ]+", text.lower())
    return {t for t in tokens if len(t) >= 2 and t not in _STOPWORDS}


def _filter_valid_evidence(
    chunks: list[EvidenceChunk],
    min_similarity: float = DEFAULT_MIN_SIMILARITY,
) -> list[EvidenceChunk]:
    """Keep only non-empty chunks that pass the similarity threshold."""
    valid: list[EvidenceChunk] = []
    for chunk in chunks:
        if not chunk.content.strip():
            continue
        if chunk.score is not None and chunk.score < min_similarity:
            continue
        valid.append(chunk)

    valid.sort(key=lambda c: c.score if c.score is not None else 1.0, reverse=True)
    return valid


def _has_question_evidence_overlap(question: str, chunks: list[EvidenceChunk]) -> bool:
    """Guardrail: reject clearly out-of-scope questions when semantic score is absent or borderline."""
    q_tokens = _tokenize(question)
    if not q_tokens:
        return False

    combined_text = " ".join(f"{c.title or ''} {c.content}" for c in chunks)
    e_tokens = _tokenize(combined_text)
    if q_tokens & e_tokens:
        return True

    # Nếu score vector rất cao (>= 0.65), vẫn cho phép (hỗ trợ câu hỏi đồng nghĩa / song ngữ)
    top_score = chunks[0].score if chunks else None
    return top_score is not None and top_score >= 0.65


def _call_external_llm(
    req: RagAnswerRequest,
    chunks: list[EvidenceChunk],
) -> tuple[str, list[str]] | None:
    """Optionally call an OpenAI-compatible LLM API if RAG_LLM_API_URL and RAG_API_KEY are set."""
    api_url = os.getenv("RAG_LLM_API_URL", "").strip()
    api_key = os.getenv("RAG_API_KEY", "").strip()
    model = os.getenv("RAG_LLM_MODEL", "gemini-2.0-flash").strip()

    if not api_url or not api_key:
        return None

    evidence_block = "\n\n".join(
        f"[{c.chunk_id}] ({c.source_title}): {c.content}" for c in chunks
    )
    lang_label = "English" if req.locale == "en" else "Vietnamese"

    system_prompt = (
        "You are Hanoi Lens Historical Assistant. Answer the user's question STRICTLY using ONLY "
        "the provided evidence passages. NEVER invent facts, dates, names, or external URLs. "
        "If the evidence does not answer the question, respond with JSON: "
        '{"grounded": false, "answer": "", "cited_chunk_ids": []}. '
        "Otherwise respond with valid JSON: "
        '{"grounded": true, "answer": "<concise answer in ' + lang_label + '>", '
        '"cited_chunk_ids": ["<chunk_id_1>"]}.'
    )
    user_prompt = f"Question: {req.question}\n\nEvidence:\n{evidence_block}"

    try:
        resp = httpx.post(
            api_url,
            headers={
                "Authorization": f"Bearer {api_key}",
                "Content-Type": "application/json",
            },
            json={
                "model": model,
                "temperature": 0.0,
                "messages": [
                    {"role": "system", "content": system_prompt},
                    {"role": "user", "content": user_prompt},
                ],
            },
            timeout=20.0,
        )
        resp.raise_for_status()
        raw_content = resp.json()["choices"][0]["message"]["content"].strip()
        raw_content = re.sub(r"^```(?:json)?\s*|\s*```$", "", raw_content, flags=re.S)
        parsed: dict[str, Any] = json.loads(raw_content)

        if not parsed.get("grounded"):
            return ("", [])

        answer = str(parsed.get("answer", "")).strip()
        cited_ids = [str(cid) for cid in parsed.get("cited_chunk_ids", [])]
        return (answer, cited_ids)
    except Exception:
        return None


def _extractive_grounded_answer(
    req: RagAnswerRequest,
    chunks: list[EvidenceChunk],
) -> tuple[str, list[str]]:
    """Zero-hallucination extractive synthesis directly from verified evidence chunks."""
    q_tokens = _tokenize(req.question)
    selected_chunks = chunks[:2]

    scored_sentences: list[tuple[int, int, str, str]] = []
    for chunk_idx, chunk in enumerate(selected_chunks):
        sentences = [s.strip() for s in re.split(r"(?<=[.!?])\s+", chunk.content.strip()) if s.strip()]
        for sent in sentences:
            overlap = len(q_tokens & _tokenize(sent))
            scored_sentences.append((overlap, -chunk_idx, sent, chunk.chunk_id))

    scored_sentences.sort(key=lambda item: (item[0], item[1]), reverse=True)
    top_items = scored_sentences[:3] if scored_sentences else []

    if not top_items:
        top_chunk = selected_chunks[0]
        return (top_chunk.content.strip(), [top_chunk.chunk_id])

    seen_texts: set[str] = set()
    chosen_sentences: list[str] = []
    cited_ids: list[str] = []
    for _, _, sent, cid in top_items:
        if sent not in seen_texts:
            seen_texts.add(sent)
            chosen_sentences.append(sent)
        if cid not in cited_ids:
            cited_ids.append(cid)

    answer_body = " ".join(chosen_sentences)
    return (answer_body, cited_ids)


def generate_grounded_answer(req: RagAnswerRequest) -> RagAnswerResponse:
    """Generate an evidence-backed historical answer and strictly validate all citations."""
    question = req.question.strip()
    if not question:
        return _refusal_response(req.locale, reason="empty_question")

    valid_chunks = _filter_valid_evidence(req.evidence_chunks)
    if not valid_chunks:
        return _refusal_response(req.locale, reason="insufficient_evidence")

    if not _has_question_evidence_overlap(question, valid_chunks):
        return _refusal_response(req.locale, reason="out_of_scope_question")

    chunk_map = {c.chunk_id: c for c in valid_chunks}

    llm_result = _call_external_llm(req, valid_chunks)
    if llm_result is not None:
        answer_text, raw_cited_ids = llm_result
        if not answer_text:
            return _refusal_response(req.locale, reason="llm_refused_insufficient_evidence")
    else:
        answer_text, raw_cited_ids = _extractive_grounded_answer(req, valid_chunks)

    # Bảo mật & chống bịa nguồn: chỉ giữ các chunk_id thực sự tồn tại trong evidence_chunks đầu vào
    verified_ids: list[str] = []
    for cid in raw_cited_ids:
        if cid in chunk_map and cid not in verified_ids:
            verified_ids.append(cid)

    if not verified_ids:
        return _refusal_response(req.locale, reason="citation_validation_failed")

    sources = [
        CitationSource(
            chunk_id=cid,
            source_title=chunk_map[cid].source_title,
            source_url=chunk_map[cid].source_url,
        )
        for cid in verified_ids
    ]

    return RagAnswerResponse(
        answer=answer_text,
        grounded=True,
        cited_chunk_ids=verified_ids,
        sources=sources,
        refusal_reason=None,
    )