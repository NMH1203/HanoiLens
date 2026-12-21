"""Internal FastAPI routes for Landmark Computer Vision (Model 1 — T33).

Called exclusively by the Spring Boot backend over the internal network.
Never exposed directly to the Android client; never receives exact user coordinates.
"""

from __future__ import annotations

from typing import Literal

from fastapi import APIRouter, File, Form, HTTPException, UploadFile, status
from pydantic import AliasChoices, BaseModel, ConfigDict, Field

from app.vision.classifier import (
    ModelNotAvailableError,
    VisionPrediction,
    get_vision_status,
    predict_landmark,
)
from app.vision.preprocess import InvalidImageError, decode_base64_image

router = APIRouter(prefix="/internal/vision", tags=["internal-vision"])


class VisionClassifyRequest(BaseModel):
    """Internal JSON payload sent by Spring Boot Backend (T36) for landmark recognition."""

    model_config = ConfigDict(populate_by_name=True, extra="forbid")

    image_base64: str = Field(
        ...,
        min_length=1,
        validation_alias=AliasChoices("imageBase64", "image_base64"),
        serialization_alias="imageBase64",
        description="Base64-encoded JPEG/PNG image bytes read from object storage by the backend.",
    )
    content_type: str | None = Field(
        default=None,
        validation_alias=AliasChoices("contentType", "content_type"),
        serialization_alias="contentType",
        description="Optional MIME type hint sent by the backend (e.g. image/jpeg, image/png).",
    )
    destination_id: str | None = Field(
        default=None,
        validation_alias=AliasChoices("destinationId", "destination_id"),
        serialization_alias="destinationId",
        description="Optional UUID of the active visit's destination to prevent cross-site false positives.",
    )
    top_k: int = Field(
        default=3,
        ge=1,
        le=5,
        validation_alias=AliasChoices("topK", "top_k"),
        serialization_alias="topK",
        description="Number of diagnostic top candidates to include.",
    )


class VisionCandidateItem(BaseModel):
    """Single top-K candidate score for internal diagnostics."""

    model_config = ConfigDict(populate_by_name=True)

    label: str
    confidence: float = Field(..., ge=0.0, le=1.0)
    landmark_id: str | None = Field(default=None, serialization_alias="landmarkId")
    landmark_slug: str | None = Field(default=None, serialization_alias="landmarkSlug")
    destination_id: str | None = Field(default=None, serialization_alias="destinationId")


class VisionClassifyResponse(BaseModel):
    """Internal classification contract matching openapi.yaml Recognition fields."""

    model_config = ConfigDict(populate_by_name=True)

    result: Literal["RECOGNIZED", "UNKNOWN"]
    landmark_id: str | None = Field(
        default=None,
        serialization_alias="landmarkId",
        description="Canonical PostgreSQL landmark UUID when RECOGNIZED; null when UNKNOWN.",
    )
    confidence: float = Field(..., ge=0.0, le=1.0)
    threshold: float = Field(..., gt=0.0, le=1.0)
    predicted_label: str | None = Field(default=None, serialization_alias="predictedLabel")
    landmark_slug: str | None = Field(default=None, serialization_alias="landmarkSlug")
    destination_id: str | None = Field(default=None, serialization_alias="destinationId")
    candidates: list[VisionCandidateItem] = Field(default_factory=list)


def _to_response(pred: VisionPrediction) -> VisionClassifyResponse:
    return VisionClassifyResponse(
        result=pred.result,  # type: ignore[arg-type]
        landmark_id=pred.landmark_id,
        confidence=pred.confidence,
        threshold=pred.threshold,
        predicted_label=pred.predicted_label,
        landmark_slug=pred.landmark_slug,
        destination_id=pred.destination_id,
        candidates=[
            VisionCandidateItem(
                label=c.label,
                confidence=c.confidence,
                landmark_id=c.landmark_id,
                landmark_slug=c.landmark_slug,
                destination_id=c.destination_id,
            )
            for c in pred.candidates
        ],
    )


@router.get(
    "/status",
    status_code=status.HTTP_200_OK,
    summary="Check Model 1 checkpoint availability and runtime configuration",
)
def vision_status() -> dict[str, object]:
    """Return non-sensitive readiness metadata for the DINOv2 vision adapter."""
    return get_vision_status()


@router.post(
    "/classify",
    response_model=VisionClassifyResponse,
    response_model_by_alias=True,
    status_code=status.HTTP_200_OK,
    summary="Classify a base64-encoded landmark photo (called by Spring Boot T36)",
)
def classify_base64(payload: VisionClassifyRequest) -> VisionClassifyResponse:
    """Classify an image sent as base64 JSON from the Spring Boot backend."""
    try:
        image_bytes = decode_base64_image(payload.image_base64)
        prediction = predict_landmark(
            image_bytes,
            destination_id=payload.destination_id,
            top_k=payload.top_k,
        )
        return _to_response(prediction)
    except InvalidImageError as exc:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail=str(exc),
        ) from exc
    except ModelNotAvailableError as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail=str(exc),
        ) from exc


@router.post(
    "/classify-upload",
    response_model=VisionClassifyResponse,
    response_model_by_alias=True,
    status_code=status.HTTP_200_OK,
    summary="Classify a multipart uploaded photo (for Backend multipart or local Swagger UI test)",
)
async def classify_upload(
    file: UploadFile = File(..., description="JPEG or PNG landmark photo."),
    destination_id: str | None = Form(default=None),
    top_k: int = Form(default=3, ge=1, le=5),
) -> VisionClassifyResponse:
    """Classify an uploaded image file directly without saving anything to disk."""
    try:
        raw_bytes = await file.read()
        prediction = predict_landmark(
            raw_bytes,
            destination_id=destination_id,
            top_k=top_k,
        )
        return _to_response(prediction)
    except InvalidImageError as exc:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail=str(exc),
        ) from exc
    except ModelNotAvailableError as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail=str(exc),
        ) from exc
