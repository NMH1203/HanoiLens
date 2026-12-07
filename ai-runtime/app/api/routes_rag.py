"""Internal FastAPI routes for Historical RAG (Model 2).

Called exclusively by the Spring Boot backend over the internal network.
Never exposed directly to the Android client.
"""

from __future__ import annotations

import json
import uuid
from pathlib import Path
from typing import Any

from fastapi import APIRouter, HTTPException, status
from pydantic import BaseModel, Field

from app.rag.embedder import (
    DEFAULT_MAX_WORDS,
    DEFAULT_OVERLAP_WORDS,
    EMBEDDING_DIMENSION,
    chunk_document,
    embed_text,
    embed_texts,
)
from app.rag.generator import (
    EvidenceChunk,
    RagAnswerRequest,
    RagAnswerResponse,
    generate_grounded_answer,
)

router = APIRouter(prefix="/internal/rag", tags=["internal-rag"])

_SOURCES_PATH = Path(__file__).resolve().parents[2] / "data" / "heritage_sources.json"
_DEMO_INDEX_CACHE: list[dict[str, Any]] | None = None

_SLUG_ALIASES = {
    "ho-hoan-kiem-den-ngoc-son": "ho-hoan-kiem",
}


class EmbedRequest(BaseModel):
    """Request payload for embedding a single question or text chunk."""

    text: str = Field(
        ...,
        min_length=1,
        max_length=10000,
        description="Question or historical passage to convert into a 768-dim vector.",
    )


class EmbedResponse(BaseModel):
    """Response payload returning a 768-dimensional embedding vector."""

    dimension: int = Field(
        default=EMBEDDING_DIMENSION,
        description="Vector dimension matching pgvector VECTOR(768).",
    )
    embedding: list[float] = Field(
        ...,
        description="L2-normalized embedding vector of length 768.",
    )


class BatchEmbedRequest(BaseModel):
    """Request payload for embedding multiple text chunks in one call."""

    texts: list[str] = Field(
        ...,
        min_length=1,
        max_length=128,
        description="Batch of historical text chunks to embed.",
    )


class BatchEmbedResponse(BaseModel):
    """Response payload returning a batch of 768-dimensional vectors."""

    dimension: int = Field(default=EMBEDDING_DIMENSION)
    embeddings: list[list[float]]


class ChunkDocumentRequest(BaseModel):
    """Request payload for splitting a historical article into overlapping chunks."""

    text: str = Field(
        ...,
        min_length=1,
        description="Raw historical article text in Vietnamese or English.",
    )
    max_words: int = Field(
        default=DEFAULT_MAX_WORDS,
        gt=0,
        le=2000,
        description="Maximum number of words per chunk.",
    )
    overlap: int = Field(
        default=DEFAULT_OVERLAP_WORDS,
        ge=0,
        description="Number of overlapping words between consecutive chunks.",
    )


class ChunkDocumentResponse(BaseModel):
    """Response payload returning the list of text chunks."""

    chunk_count: int
    chunks: list[str]


class DemoAskRequest(BaseModel):
    """Standalone demo request: searches heritage_sources.json directly without PostgreSQL."""

    question: str = Field(
        ...,
        min_length=1,
        max_length=1000,
        examples=["Khuê Văn Các được xây dựng vào năm nào và mang ý nghĩa gì?"],
    )
    destination_slug: str | None = Field(
        default=None,
        description="Optional scope filter, e.g. 'van-mieu-quoc-tu-giam', 'ho-hoan-kiem', 'hoang-thanh-thang-long'.",
        examples=["van-mieu-quoc-tu-giam"],
    )
    locale: str = Field(default="vi", pattern="^(vi|en)$")
    top_k: int = Field(default=3, ge=1, le=5)


def _get_demo_index() -> list[dict[str, Any]]:
    """Lazily load and embed heritage_sources.json once in memory for standalone demo."""
    global _DEMO_INDEX_CACHE
    if _DEMO_INDEX_CACHE is not None:
        return _DEMO_INDEX_CACHE

    if not _SOURCES_PATH.exists():
        raise HTTPException(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            detail=f"Knowledge source file not found: {_SOURCES_PATH}",
        )

    sources = json.loads(_SOURCES_PATH.read_text(encoding="utf-8"))
    records: list[dict[str, Any]] = []
    texts_to_embed: list[str] = []

    for item in sources:
        if not item.get("is_approved", True):
            continue
        for idx, chunk_text in enumerate(chunk_document(item["content"])):
            chunk_id = str(uuid.uuid5(uuid.NAMESPACE_DNS, f"{item['source_id']}#{idx}"))
            records.append(
                {
                    "chunk_id": chunk_id,
                    "destination_slug": item["destination_slug"],
                    "landmark_slug": item.get("landmark_slug"),
                    "title": item.get("title"),
                    "content": chunk_text,
                    "source_title": item["source_title"],
                    "source_url": item.get("source_url"),
                }
            )
            texts_to_embed.append(f"{item.get('title', '')}. {chunk_text}")

    vectors = embed_texts(texts_to_embed)
    for rec, vec in zip(records, vectors):
        rec["embedding"] = vec

    _DEMO_INDEX_CACHE = records
    return _DEMO_INDEX_CACHE


def _cosine_dot(a: list[float], b: list[float]) -> float:
    return sum(x * y for x, y in zip(a, b))


@router.post(
    "/embed",
    response_model=EmbedResponse,
    status_code=status.HTTP_200_OK,
    summary="Embed a single question or chunk into a 768-dim vector",
)
def create_embedding(payload: EmbedRequest) -> EmbedResponse:
    """Convert a single text string into a 768-dimensional vector for pgvector search."""
    cleaned = payload.text.strip()
    if not cleaned:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail="Text must not be blank or whitespace only.",
        )

    vector = embed_text(cleaned)
    return EmbedResponse(dimension=len(vector), embedding=vector)


@router.post(
    "/embed-batch",
    response_model=BatchEmbedResponse,
    status_code=status.HTTP_200_OK,
    summary="Embed a batch of historical chunks into 768-dim vectors",
)
def create_batch_embeddings(payload: BatchEmbedRequest) -> BatchEmbedResponse:
    """Convert a list of historical chunks into 768-dimensional vectors."""
    cleaned_texts = [t.strip() for t in payload.texts if t and t.strip()]
    if not cleaned_texts:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail="At least one non-empty text string is required.",
        )

    vectors = embed_texts(cleaned_texts)
    return BatchEmbedResponse(dimension=EMBEDDING_DIMENSION, embeddings=vectors)


@router.post(
    "/chunk",
    response_model=ChunkDocumentResponse,
    status_code=status.HTTP_200_OK,
    summary="Split a historical article into overlapping chunks",
)
def split_document(payload: ChunkDocumentRequest) -> ChunkDocumentResponse:
    """Split a long historical document into smaller overlapping chunks."""
    if payload.overlap >= payload.max_words:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail="overlap must be strictly less than max_words.",
        )

    chunks = chunk_document(
        text=payload.text,
        max_words=payload.max_words,
        overlap=payload.overlap,
    )
    return ChunkDocumentResponse(chunk_count=len(chunks), chunks=chunks)


@router.post(
    "/answer",
    response_model=RagAnswerResponse,
    status_code=status.HTTP_200_OK,
    summary="Generate an evidence-grounded historical answer with verified citations (T35)",
)
def create_grounded_answer(payload: RagAnswerRequest) -> RagAnswerResponse:
    """Return an evidence-based answer strictly grounded in provided chunks."""
    return generate_grounded_answer(payload)


@router.post(
    "/demo-ask",
    response_model=RagAnswerResponse,
    status_code=status.HTTP_200_OK,
    summary="Standalone RAG demo: retrieve from heritage_sources.json and answer with citations",
)
def demo_ask(payload: DemoAskRequest) -> RagAnswerResponse:
    """End-to-end local demo endpoint without needing PostgreSQL."""
    index = _get_demo_index()
    target_slug = (
        _SLUG_ALIASES.get(payload.destination_slug, payload.destination_slug)
        if payload.destination_slug
        else None
    )

    candidates = [
        rec for rec in index
        if target_slug is None
        or rec["destination_slug"] == target_slug
        or (target_slug == "hoang-thanh-thang-long" and rec["destination_slug"] == "cot-co-ha-noi")
    ]
    if not candidates:
        return generate_grounded_answer(
            RagAnswerRequest(question=payload.question, locale=payload.locale, evidence_chunks=[])
        )

    query_vec = embed_text(payload.question)
    scored = sorted(
        ((round(_cosine_dot(query_vec, rec["embedding"]), 4), rec) for rec in candidates),
        key=lambda x: x[0],
        reverse=True,
    )[: payload.top_k]

    evidence_chunks = [
        EvidenceChunk(
            chunk_id=rec["chunk_id"],
            title=rec["title"],
            content=rec["content"],
            source_title=rec["source_title"],
            source_url=rec["source_url"],
            score=score,
        )
        for score, rec in scored
    ]

    return generate_grounded_answer(
        RagAnswerRequest(
            question=payload.question,
            locale=payload.locale,
            destination_id=target_slug,
            evidence_chunks=evidence_chunks,
        )
    )