"""Image decoding, validation, and DINOv2 evaluation preprocessing (Model 1).

Matches the exact evaluation pipeline used during training in Hanoilens_recognition.ipynb:
1. Validate byte size, format (JPEG/PNG/WEBP), and pixel count (decompression-bomb guard).
2. Apply EXIF orientation transpose and convert alpha transparency onto white RGB background.
3. Resize shorter edge to round(img_size / 0.875), center-crop to (img_size, img_size),
   and normalize with ImageNet mean/std to CHW float32 tensor array.
"""

from __future__ import annotations

import base64
import binascii
import io
from typing import Final

import numpy as np
from PIL import Image, ImageOps, UnidentifiedImageError

MAX_IMAGE_BYTES: Final[int] = 25 * 1024 * 1024  # 25 MB (docs/API.md §8)
MAX_IMAGE_PIXELS: Final[int] = 40_000_000       # 40 MP decompression-bomb guard
ALLOWED_IMAGE_FORMATS: Final[frozenset[str]] = frozenset({"JPEG", "PNG", "WEBP"})

DEFAULT_IMG_SIZE: Final[int] = 336
DEFAULT_CROP_PCT: Final[float] = 0.875

IMAGENET_MEAN: Final[np.ndarray] = np.array([0.485, 0.456, 0.406], dtype=np.float32)
IMAGENET_STD: Final[np.ndarray] = np.array([0.229, 0.224, 0.225], dtype=np.float32)

_RESAMPLE_NS = getattr(Image, "Resampling", Image)
RESAMPLE_BICUBIC = _RESAMPLE_NS.BICUBIC


class InvalidImageError(ValueError):
    """Raised when input bytes are empty, oversized, corrupt, or an unsupported format."""


def decode_base64_image(image_base64: str) -> bytes:
    """Decode a raw or data-URI base64 string into raw image bytes without logging payload."""
    cleaned = image_base64.strip()
    if not cleaned:
        raise InvalidImageError("Image base64 payload must not be empty.")

    if cleaned.startswith("data:") and "," in cleaned:
        _, cleaned = cleaned.split(",", 1)

    try:
        raw_bytes = base64.b64decode(cleaned, validate=True)
    except (binascii.Error, ValueError) as exc:
        raise InvalidImageError("Malformed base64 image payload.") from exc

    if not raw_bytes:
        raise InvalidImageError("Decoded image payload is empty.")
    if len(raw_bytes) > MAX_IMAGE_BYTES:
        raise InvalidImageError(f"Image exceeds maximum allowed size of {MAX_IMAGE_BYTES} bytes.")
    return raw_bytes


def load_and_normalize_pil(image_bytes: bytes) -> Image.Image:
    """Validate raw image bytes, apply EXIF orientation, and convert to clean RGB."""
    if not image_bytes:
        raise InvalidImageError("Image payload is empty.")
    if len(image_bytes) > MAX_IMAGE_BYTES:
        raise InvalidImageError(f"Image exceeds maximum allowed size of {MAX_IMAGE_BYTES} bytes.")

    try:
        with Image.open(io.BytesIO(image_bytes)) as opened:
            fmt = (opened.format or "").upper()
            if fmt not in ALLOWED_IMAGE_FORMATS:
                raise InvalidImageError(
                    f"Unsupported image format '{fmt or 'UNKNOWN'}'. Allowed: JPEG, PNG, WEBP."
                )
            width, height = opened.size
            if width <= 0 or height <= 0 or (width * height) > MAX_IMAGE_PIXELS:
                raise InvalidImageError("Image dimensions are invalid or exceed pixel limit.")

            transposed = ImageOps.exif_transpose(opened)
            if transposed.mode in ("RGBA", "LA") or (
                transposed.mode == "P" and "transparency" in transposed.info
            ):
                background = Image.new("RGB", transposed.size, (255, 255, 255))
                rgba = transposed.convert("RGBA")
                background.paste(rgba, mask=rgba.split()[3])
                return background
            return transposed.convert("RGB")
    except InvalidImageError:
        raise
    except (UnidentifiedImageError, Image.DecompressionBombError, OSError, ValueError) as exc:
        raise InvalidImageError("Unable to decode a valid image from payload.") from exc


def normalize_to_chw(img: np.ndarray) -> np.ndarray:
    """Normalize HWC uint8 RGB array to CHW float32 array using ImageNet statistics."""
    arr = img.astype(np.float32) / 255.0
    arr = (arr - IMAGENET_MEAN) / IMAGENET_STD
    return np.transpose(arr, (2, 0, 1)).astype(np.float32)


class HanoiLensEvalTransform:
    """Exact evaluation transform used by DINOv2 in Hanoilens_recognition.ipynb."""

    def __init__(self, img_size: int = DEFAULT_IMG_SIZE, crop_pct: float = DEFAULT_CROP_PCT) -> None:
        if img_size <= 0:
            raise ValueError("img_size must be positive.")
        if not (0.0 < crop_pct <= 1.0):
            raise ValueError("crop_pct must be in (0, 1].")
        self.img_size = img_size
        self.resize_size = int(round(img_size / crop_pct))

    def __call__(self, pil_img: Image.Image) -> np.ndarray:
        img = pil_img.convert("RGB")
        width, height = img.size
        if width < height:
            new_w = self.resize_size
            new_h = max(self.resize_size, int(round(height * self.resize_size / max(width, 1))))
        else:
            new_h = self.resize_size
            new_w = max(self.resize_size, int(round(width * self.resize_size / max(height, 1))))

        resized = img.resize((new_w, new_h), RESAMPLE_BICUBIC)
        left = (new_w - self.img_size) // 2
        top = (new_h - self.img_size) // 2
        cropped = resized.crop((left, top, left + self.img_size, top + self.img_size))
        return normalize_to_chw(np.array(cropped, dtype=np.uint8))


def preprocess_image_bytes(
    image_bytes: bytes,
    img_size: int = DEFAULT_IMG_SIZE,
    crop_pct: float = DEFAULT_CROP_PCT,
) -> np.ndarray:
    """Decode raw bytes and return a batched NCHW float32 array of shape (1, 3, H, W)."""
    pil_img = load_and_normalize_pil(image_bytes)
    chw = HanoiLensEvalTransform(img_size=img_size, crop_pct=crop_pct)(pil_img)
    return np.expand_dims(chw, axis=0)
