"""FastAPI application entrypoint for Hanoi Lens AI Runtime."""

from __future__ import annotations

from fastapi import FastAPI

from app.api.routes_rag import router as rag_router

app = FastAPI(
    title="Hanoi Lens AI Runtime",
    description="Internal AI service for Landmark Vision and Historical RAG (Model 2).",
    version="0.1.0",
)

app.include_router(rag_router)


@app.get("/health", tags=["health"])
def health_check() -> dict[str, str]:
    """Simple liveness endpoint for local test and Docker healthcheck."""
    return {"status": "ok", "service": "ai-runtime"}