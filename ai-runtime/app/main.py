"""FastAPI application entrypoint for Hanoi Lens AI Runtime."""

from __future__ import annotations

try:
    from dotenv import load_dotenv

    load_dotenv()
except ImportError:
    pass

from fastapi import FastAPI

from app.api.routes_rag import router as rag_router
from app.api.routes_vision import router as vision_router

app = FastAPI(
    title="Hanoi Lens AI Runtime",
    description="Internal AI service for Landmark Vision (Model 1) and Historical RAG (Model 2).",
    version="0.2.0",
)

app.include_router(vision_router)
app.include_router(rag_router)


@app.get("/health", tags=["health"])
def health_check() -> dict[str, str]:
    """Simple liveness endpoint for local test and Docker healthcheck."""
    return {"status": "ok", "service": "ai-runtime"}