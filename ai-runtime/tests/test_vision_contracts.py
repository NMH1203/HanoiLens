"""Contract tests for Landmark Vision AI Runtime (Model 1 — T33).

Uses `set_test_score_fn` so tests verify image decoding, UNKNOWN thresholding,
NFC normalization, destination scoping, and backend payload compatibility
without requiring the 330 MB `.pt` checkpoint in CI.
"""

from __future__ import annotations

import base64
import io
import unicodedata
from collections.abc import Generator

import numpy as np
import pytest
from fastapi.testclient import TestClient
from PIL import Image

from app.main import app
from app.vision.classifier import load_landmark_label_map, set_test_score_fn

client = TestClient(app)

VAN_MIEU_DESTINATION_ID = "0193b6a0-0000-7000-8000-000000000001"
HO_GUOM_DESTINATION_ID = "0193b6a0-0000-7000-8000-000000000003"
CAU_THE_HUC_LANDMARK_ID = "0193b6a0-0001-7000-8000-000003000002"


def _make_jpeg_bytes(color: tuple[int, int, int] = (120, 45, 30)) -> bytes:
    buf = io.BytesIO()
    Image.new("RGB", (64, 64), color=color).save(buf, format="JPEG")
    return buf.getvalue()


@pytest.fixture(autouse=True)
def _reset_vision_score_hook() -> Generator[None, None, None]:
    yield
    set_test_score_fn(None)


def test_vision_status_endpoint_returns_non_sensitive_metadata() -> None:
    response = client.get("/internal/vision/status")
    assert response.status_code == 200
    body = response.json()
    assert "checkpoint_exists" in body
    assert "model_loaded" in body
    assert body["confidence_threshold"] == 0.75


def test_vision_classify_accepts_backend_payload_and_recognizes_landmark() -> None:
    """Matches exact JSON payload sent by HttpVisionInferenceClient.java (T36)."""
    nfd_label = unicodedata.normalize("NFD", "Cầu Thê Húc")
    set_test_score_fn(
        lambda _raw: ([nfd_label, "Cột cờ Hà Nội"], np.array([0.94, 0.12], dtype=np.float64))
    )
    img_b64 = base64.b64encode(_make_jpeg_bytes()).decode("ascii")

    response = client.post(
        "/internal/vision/classify",
        json={
            "image_base64": img_b64,
            "content_type": "image/jpeg",
            "destination_id": HO_GUOM_DESTINATION_ID,
        },
    )
    assert response.status_code == 200
    body = response.json()
    assert body["result"] == "RECOGNIZED"
    assert body["landmarkId"] == CAU_THE_HUC_LANDMARK_ID
    assert body["confidence"] == pytest.approx(0.94, abs=1e-4)
    assert body["destinationId"] == HO_GUOM_DESTINATION_ID


def test_vision_classify_returns_unknown_below_confidence_threshold() -> None:
    set_test_score_fn(
        lambda _raw: (["Cầu Thê Húc"], np.array([0.62], dtype=np.float64))
    )
    img_b64 = base64.b64encode(_make_jpeg_bytes()).decode("ascii")

    response = client.post(
        "/internal/vision/classify",
        json={
            "imageBase64": img_b64,
            "destinationId": HO_GUOM_DESTINATION_ID,
        },
    )
    assert response.status_code == 200
    body = response.json()
    assert body["result"] == "UNKNOWN"
    assert body["landmarkId"] is None
    assert body["confidence"] == pytest.approx(0.62, abs=1e-4)


def test_vision_classify_returns_unknown_on_destination_mismatch() -> None:
    set_test_score_fn(
        lambda _raw: (["Cầu Thê Húc"], np.array([0.96], dtype=np.float64))
    )
    img_b64 = base64.b64encode(_make_jpeg_bytes()).decode("ascii")

    response = client.post(
        "/internal/vision/classify",
        json={
            "image_base64": img_b64,
            "content_type": "image/jpeg",
            "destination_id": VAN_MIEU_DESTINATION_ID,
        },
    )
    assert response.status_code == 200
    body = response.json()
    assert body["result"] == "UNKNOWN"
    assert body["landmarkId"] is None


def test_vision_classify_rejects_corrupt_image_bytes() -> None:
    set_test_score_fn(
        lambda _raw: (["Cầu Thê Húc"], np.array([0.99], dtype=np.float64))
    )
    bad_b64 = base64.b64encode(b"not-a-valid-image").decode("ascii")

    response = client.post(
        "/internal/vision/classify",
        json={"image_base64": bad_b64, "content_type": "image/jpeg"},
    )
    assert response.status_code == 422


def test_vision_classify_upload_multipart_returns_recognized() -> None:
    set_test_score_fn(
        lambda _raw: (["Cầu Thê Húc"], np.array([0.91], dtype=np.float64))
    )

    response = client.post(
        "/internal/vision/classify-upload",
        files={"file": ("sample.jpg", _make_jpeg_bytes(), "image/jpeg")},
        data={"destination_id": HO_GUOM_DESTINATION_ID},
    )
    assert response.status_code == 200
    body = response.json()
    assert body["result"] == "RECOGNIZED"
    assert body["landmarkId"] == CAU_THE_HUC_LANDMARK_ID


def test_every_trained_vision_label_maps_to_canonical_db_uuid() -> None:
    label_map = load_landmark_label_map()
    assert len(label_map) == 37
    unmapped = [k for k, v in label_map.items() if not v.get("landmark_id") or not v.get("destination_id")]
    assert unmapped == []
