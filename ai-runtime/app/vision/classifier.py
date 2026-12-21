"""Landmark image classifier inference and UNKNOWN threshold logic (Model 1 — T33).

Loads the locally stored DINOv2 checkpoint (`best_hanoilens_dinov2_multilabel.pt`) trained in
`Hanoilens_recognition.ipynb`, normalizes class names from NFD to NFC Unicode, maps predictions
to canonical PostgreSQL landmark UUIDs (`data/landmark_labels.json`), and enforces the
mandatory UNKNOWN threshold (`confidence < threshold` -> `result="UNKNOWN"`, `landmarkId=None`).
"""

from __future__ import annotations

import json
import os
import threading
import unicodedata
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Callable, Final

import numpy as np

from app.vision.preprocess import DEFAULT_IMG_SIZE, preprocess_image_bytes

DEFAULT_CONFIDENCE_THRESHOLD: Final[float] = float(
    os.getenv("VISION_CONFIDENCE_THRESHOLD", "0.75")
)
RECOGNIZED_RESULT: Final[str] = "RECOGNIZED"
UNKNOWN_RESULT: Final[str] = "UNKNOWN"

_ROOT_DIR: Final[Path] = Path(__file__).resolve().parents[2]
DEFAULT_CHECKPOINT_PATH: Final[Path] = (
    _ROOT_DIR / "models" / "best_hanoilens_dinov2_multilabel.pt"
)
LABELS_MAP_PATH: Final[Path] = _ROOT_DIR / "data" / "landmark_labels.json"


class ModelNotAvailableError(RuntimeError):
    """Raised when the trained vision checkpoint file or runtime dependency is missing."""


@dataclass(frozen=True)
class TopCandidate:
    """Diagnostic top-K candidate class score."""

    label: str
    confidence: float
    landmark_id: str | None
    landmark_slug: str | None
    destination_id: str | None


@dataclass(frozen=True)
class VisionPrediction:
    """Canonical internal classification result returned to routes_vision."""

    result: str
    landmark_id: str | None
    confidence: float
    threshold: float
    predicted_label: str | None
    landmark_slug: str | None
    destination_id: str | None
    candidates: list[TopCandidate]


def normalize_label_name(raw_name: str) -> str:
    """Normalize Google Drive NFD folder names into standard NFC Vietnamese strings."""
    return unicodedata.normalize("NFC", raw_name).strip()


def load_landmark_label_map(path: Path = LABELS_MAP_PATH) -> dict[str, dict[str, Any]]:
    """Load and NFC-normalize the class-to-UUID mapping table."""
    if not path.exists():
        raise ModelNotAvailableError(f"Landmark label mapping file not found: {path}")
    raw_map: dict[str, dict[str, Any]] = json.loads(path.read_text(encoding="utf-8"))
    return {normalize_label_name(k): v for k, v in raw_map.items()}


class Dinov2LandmarkModel:
    """Wraps the PyTorch/timm DINOv2 checkpoint trained in Hanoilens_recognition.ipynb."""

    def __init__(self, checkpoint_path: Path) -> None:
        if not checkpoint_path.exists():
            raise ModelNotAvailableError(
                f"Vision checkpoint not found at '{checkpoint_path}'. "
                "Place 'best_hanoilens_dinov2_multilabel.pt' into 'ai-runtime/models/' "
                "or set VISION_CHECKPOINT_PATH in .env."
            )

        try:
            import timm
            import torch
        except ImportError as exc:
            raise ModelNotAvailableError(
                "PyTorch and 'timm' are required for DINOv2 vision inference. "
                "Run: pip install timm torch"
            ) from exc

        self._torch = torch
        requested_device = os.getenv("VISION_DEVICE", "").strip().lower()
        if requested_device:
            self.device = torch.device(requested_device)
        else:
            self.device = torch.device("cuda" if torch.cuda.is_available() else "cpu")

        bundle = torch.load(checkpoint_path, map_location=self.device, weights_only=False)
        if not isinstance(bundle, dict) or "model_state_dict" not in bundle:
            raise ModelNotAvailableError(
                "Invalid checkpoint format: expected dict containing 'model_state_dict' and 'classes'."
            )

        self.model_name: str = str(bundle.get("model_name", "vit_base_patch14_dinov2.lvd142m"))
        self.img_size: int = int(bundle.get("img_size", DEFAULT_IMG_SIZE))
        raw_classes: list[str] = list(bundle["classes"])
        self.classes: list[str] = [normalize_label_name(c) for c in raw_classes]
        self.checkpoint_threshold: float = float(bundle.get("best_threshold", 0.68))

        net = timm.create_model(
            self.model_name,
            pretrained=False,
            num_classes=len(self.classes),
            img_size=self.img_size,
        ).to(self.device)
        net.load_state_dict(bundle["model_state_dict"])
        net.eval()
        self._net = net

    def predict_proba(self, batch_nchw: np.ndarray) -> tuple[list[str], np.ndarray]:
        """Run forward pass and return (NFC class names, 1D sigmoid probability vector)."""
        torch = self._torch
        tensor = torch.from_numpy(batch_nchw).to(self.device)
        use_cuda_amp = self.device.type == "cuda"
        with torch.no_grad():
            with torch.amp.autocast("cuda", enabled=use_cuda_amp):
                logits = self._net(tensor)
                probs = torch.sigmoid(logits)[0].detach().cpu().numpy()
        return self.classes, probs.astype(np.float64)


_MODEL_LOCK = threading.Lock()
_CACHED_MODEL: Dinov2LandmarkModel | None = None
_CACHED_LABEL_MAP: dict[str, dict[str, Any]] | None = None

# Optional hook used by contract unit tests so CI runs without the 330 MB .pt file.
ScoreFn = Callable[[bytes], tuple[list[str], np.ndarray]]
_TEST_SCORE_FN: ScoreFn | None = None


def set_test_score_fn(fn: ScoreFn | None) -> None:
    """Inject or clear a deterministic scoring function for contract tests."""
    global _TEST_SCORE_FN
    _TEST_SCORE_FN = fn


def get_checkpoint_path() -> Path:
    """Resolve checkpoint path from VISION_CHECKPOINT_PATH env var or default location."""
    raw = os.getenv("VISION_CHECKPOINT_PATH", "").strip()
    if not raw:
        return DEFAULT_CHECKPOINT_PATH
    candidate = Path(raw)
    return candidate if candidate.is_absolute() else (_ROOT_DIR / candidate).resolve()


def _get_label_map() -> dict[str, dict[str, Any]]:
    global _CACHED_LABEL_MAP
    if _CACHED_LABEL_MAP is None:
        _CACHED_LABEL_MAP = load_landmark_label_map()
    return _CACHED_LABEL_MAP


def get_or_load_model() -> Dinov2LandmarkModel:
    """Thread-safe lazy loader for the DINOv2 model."""
    global _CACHED_MODEL
    if _CACHED_MODEL is not None:
        return _CACHED_MODEL
    with _MODEL_LOCK:
        if _CACHED_MODEL is None:
            _CACHED_MODEL = Dinov2LandmarkModel(get_checkpoint_path())
    return _CACHED_MODEL


def get_vision_status() -> dict[str, Any]:
    """Return non-sensitive health and readiness details for the vision adapter."""
    ckpt_path = get_checkpoint_path()
    loaded = _CACHED_MODEL is not None
    return {
        "checkpoint_exists": ckpt_path.exists(),
        "model_loaded": loaded,
        "model_name": _CACHED_MODEL.model_name if loaded else "vit_base_patch14_dinov2.lvd142m",
        "img_size": _CACHED_MODEL.img_size if loaded else DEFAULT_IMG_SIZE,
        "num_classes": len(_CACHED_MODEL.classes) if loaded else 37,
        "device": str(_CACHED_MODEL.device) if loaded else "uninitialized",
        "confidence_threshold": DEFAULT_CONFIDENCE_THRESHOLD,
    }


def predict_landmark(
    image_bytes: bytes,
    *,
    confidence_threshold: float | None = None,
    destination_id: str | None = None,
    top_k: int = 3,
) -> VisionPrediction:
    """Classify a single image and enforce the Hanoi Lens UNKNOWN threshold contract.

    Rules enforced (PROJECT_STRUCTURE_AND_NAMING.md §5 & openapi.yaml):
    - Always validates and decodes `image_bytes` first (rejecting corrupt/non-image files).
    - If top probability < `threshold` (default 0.75), returns `UNKNOWN` and `landmark_id=None`.
    - If the matched class is not yet mapped to a seeded PostgreSQL landmark UUID, or belongs
      to a different destination than `destination_id` (when provided), returns `UNKNOWN`
      and `landmark_id=None` so the backend never receives an invalid or cross-heritage UUID.
    """
    threshold = (
        DEFAULT_CONFIDENCE_THRESHOLD
        if confidence_threshold is None
        else float(confidence_threshold)
    )
    if not (0.0 < threshold <= 1.0):
        raise ValueError("confidence_threshold must be in (0.0, 1.0].")

    label_map = _get_label_map()

    if _TEST_SCORE_FN is not None:
        # Still run full image decoding/preprocessing to validate image bytes in contract tests.
        _ = preprocess_image_bytes(image_bytes, img_size=DEFAULT_IMG_SIZE)
        raw_classes, probs = _TEST_SCORE_FN(image_bytes)
        classes = [normalize_label_name(c) for c in raw_classes]
    else:
        model = get_or_load_model()
        batch = preprocess_image_bytes(image_bytes, img_size=model.img_size)
        classes, probs = model.predict_proba(batch)

    if len(classes) == 0 or len(probs) != len(classes):
        raise ModelNotAvailableError("Model output class dimension mismatch.")

    ranked_indices = np.argsort(-probs)
    k = max(1, min(top_k, len(classes)))
    candidates: list[TopCandidate] = []
    for idx in ranked_indices[:k]:
        cls_label = classes[int(idx)]
        score = round(float(np.clip(probs[int(idx)], 0.0, 1.0)), 4)
        meta = label_map.get(cls_label, {})
        candidates.append(
            TopCandidate(
                label=meta.get("display_name") or cls_label,
                confidence=score,
                landmark_id=meta.get("landmark_id"),
                landmark_slug=meta.get("landmark_slug"),
                destination_id=meta.get("destination_id"),
            )
        )

    best = candidates[0]
    best_raw_label = classes[int(ranked_indices[0])]
    best_meta = label_map.get(best_raw_label, {})
    mapped_landmark_id: str | None = best_meta.get("landmark_id")
    mapped_destination_id: str | None = best_meta.get("destination_id")
    mapped_slug: str | None = best_meta.get("landmark_slug")

    destination_mismatch = (
        destination_id is not None
        and destination_id.strip() != ""
        and mapped_destination_id is not None
        and mapped_destination_id.lower() != destination_id.strip().lower()
    )

    if (
        best.confidence < threshold
        or not mapped_landmark_id
        or destination_mismatch
    ):
        return VisionPrediction(
            result=UNKNOWN_RESULT,
            landmark_id=None,
            confidence=best.confidence,
            threshold=threshold,
            predicted_label=best.label,
            landmark_slug=mapped_slug,
            destination_id=mapped_destination_id,
            candidates=candidates,
        )

    return VisionPrediction(
        result=RECOGNIZED_RESULT,
        landmark_id=mapped_landmark_id,
        confidence=best.confidence,
        threshold=threshold,
        predicted_label=best.label,
        landmark_slug=mapped_slug,
        destination_id=mapped_destination_id,
        candidates=candidates,
    )
