from __future__ import annotations

import os
from dataclasses import dataclass
from pathlib import Path
from typing import Callable

import cv2
import numpy as np
from PIL import Image

NEUTRAL_GRAY_RGB: tuple[int, int, int] = (128, 128, 128)
MIN_FG_RATIO = 0.03
MAX_FG_RATIO = 0.96
PADDING_FRACTION = 0.08
FALLBACK_CENTER_CROP = 0.85
FALLBACK_SEG_SCORE = 0.45


@dataclass(frozen=True)
class SegmentationResult:
    image_rgb: np.ndarray
    fg_ratio: float
    seg_score: float
    fallback_used: bool
    bbox: tuple[int, int, int, int] | None


def letterbox_square(rgb_image: np.ndarray, fill_rgb: tuple[int, int, int] = NEUTRAL_GRAY_RGB) -> np.ndarray:
    """Pad an RGB image to a square canvas with neutral gray background without distorting aspect ratio."""
    h, w = rgb_image.shape[:2]
    side = max(h, w)
    if side == 0:
        return np.full((1, 1, 3), fill_rgb, dtype=np.uint8)
    canvas = np.full((side, side, 3), fill_rgb, dtype=np.uint8)
    y_off = (side - h) // 2
    x_off = (side - w) // 2
    canvas[y_off : y_off + h, x_off : x_off + w] = rgb_image
    return canvas


def center_crop_fraction(rgb_image: np.ndarray, fraction: float = FALLBACK_CENTER_CROP) -> np.ndarray:
    h, w = rgb_image.shape[:2]
    crop_h = max(1, int(round(h * fraction)))
    crop_w = max(1, int(round(w * fraction)))
    y0 = max(0, (h - crop_h) // 2)
    x0 = max(0, (w - crop_w) // 2)
    return rgb_image[y0 : y0 + crop_h, x0 : x0 + crop_w].copy()


class ForegroundSegmenter:
    """Class-agnostic foreground segmenter backed by rembg (u2netp ONNX) with injectable mask provider."""

    def __init__(
        self,
        model_name: str = "u2netp",
        u2net_home: str | Path | None = None,
        mask_fn: Callable[[Image.Image], np.ndarray] | None = None,
    ) -> None:
        self.model_name = model_name
        self.u2net_home = Path(u2net_home) if u2net_home is not None else None
        self._mask_fn = mask_fn
        self._session = None

    def _get_session(self):
        if self._session is None:
            if self.u2net_home is not None:
                self.u2net_home.mkdir(parents=True, exist_ok=True)
                os.environ["U2NET_HOME"] = str(self.u2net_home)
            from rembg import new_session

            self._session = new_session(model_name=self.model_name)
        return self._session

    def _predict_alpha_mask(self, rgb_image: np.ndarray) -> np.ndarray:
        pil_img = Image.fromarray(rgb_image, mode="RGB")
        if self._mask_fn is not None:
            mask = self._mask_fn(pil_img)
        else:
            from rembg import remove

            session = self._get_session()
            mask_pil = remove(pil_img, session=session, only_mask=True)
            mask = np.asarray(mask_pil)

        if mask.ndim == 3:
            mask = mask[:, :, 0]
        if mask.shape[:2] != rgb_image.shape[:2]:
            mask = cv2.resize(mask, (rgb_image.shape[1], rgb_image.shape[0]), interpolation=cv2.INTER_LINEAR)
        return mask.astype(np.uint8)

    @staticmethod
    def _filter_connected_components(binary_mask: np.ndarray) -> np.ndarray:
        num_labels, labels, stats, _ = cv2.connectedComponentsWithStats(binary_mask, connectivity=8)
        if num_labels <= 1:
            return np.zeros_like(binary_mask, dtype=np.uint8)

        areas = stats[1:, cv2.CC_STAT_AREA]
        max_area = int(areas.max())
        if max_area <= 0:
            return np.zeros_like(binary_mask, dtype=np.uint8)

        min_keep_area = max(1, int(round(0.10 * max_area)))
        kept = np.zeros_like(binary_mask, dtype=np.uint8)
        for label_idx in range(1, num_labels):
            if stats[label_idx, cv2.CC_STAT_AREA] >= min_keep_area:
                kept[labels == label_idx] = 1
        return kept

    @staticmethod
    def _compute_seg_score(fg_ratio: float, alpha_float: np.ndarray, kept_mask: np.ndarray) -> float:
        # Separation crispness: high alpha inside fg, low alpha outside fg
        fg_pixels = alpha_float[kept_mask > 0]
        bg_pixels = alpha_float[kept_mask == 0]
        mean_fg = float(fg_pixels.mean()) if fg_pixels.size > 0 else 0.0
        mean_bg = float(bg_pixels.mean()) if bg_pixels.size > 0 else 0.0
        separation = max(0.0, min(1.0, mean_fg - mean_bg))

        if 0.08 <= fg_ratio <= 0.85:
            ratio_score = 0.96
        elif fg_ratio < 0.08:
            ratio_score = 0.72 + 0.24 * ((fg_ratio - MIN_FG_RATIO) / (0.08 - MIN_FG_RATIO))
        else:
            ratio_score = 0.72 + 0.24 * ((MAX_FG_RATIO - fg_ratio) / (MAX_FG_RATIO - 0.85))

        score = 0.55 * ratio_score + 0.45 * (0.65 + 0.35 * separation)
        return round(max(0.50, min(0.98, score)), 4)

    def segment(self, rgb_image: np.ndarray) -> SegmentationResult:
        h, w = rgb_image.shape[:2]
        total_pixels = max(1, h * w)

        alpha_u8 = self._predict_alpha_mask(rgb_image)
        binary_mask = (alpha_u8 > 127).astype(np.uint8)
        kept_mask = self._filter_connected_components(binary_mask)

        fg_pixels = int(kept_mask.sum())
        fg_ratio = fg_pixels / float(total_pixels)

        if fg_ratio < MIN_FG_RATIO or fg_ratio > MAX_FG_RATIO or fg_pixels == 0:
            cropped = center_crop_fraction(rgb_image, FALLBACK_CENTER_CROP)
            squared = letterbox_square(cropped, NEUTRAL_GRAY_RGB)
            return SegmentationResult(
                image_rgb=squared,
                fg_ratio=round(fg_ratio, 4),
                seg_score=FALLBACK_SEG_SCORE,
                fallback_used=True,
                bbox=None,
            )

        # Smooth alpha blending onto neutral gray RGB(128, 128, 128)
        alpha_float = (alpha_u8.astype(np.float32) / 255.0) * kept_mask.astype(np.float32)
        alpha_3 = alpha_float[:, :, None]
        bg = np.full_like(rgb_image, NEUTRAL_GRAY_RGB, dtype=np.float32)
        blended = (rgb_image.astype(np.float32) * alpha_3 + bg * (1.0 - alpha_3)).clip(0, 255).astype(np.uint8)

        # Tight bounding box with 8% padding
        ys, xs = np.where(kept_mask > 0)
        y_min, y_max = int(ys.min()), int(ys.max()) + 1
        x_min, x_max = int(xs.min()), int(xs.max()) + 1

        box_h = y_max - y_min
        box_w = x_max - x_min
        pad_y = int(round(box_h * PADDING_FRACTION))
        pad_x = int(round(box_w * PADDING_FRACTION))

        cy0 = max(0, y_min - pad_y)
        cy1 = min(h, y_max + pad_y)
        cx0 = max(0, x_min - pad_x)
        cx1 = min(w, x_max + pad_x)

        cropped = blended[cy0:cy1, cx0:cx1]
        squared = letterbox_square(cropped, NEUTRAL_GRAY_RGB)
        seg_score = self._compute_seg_score(fg_ratio, alpha_u8.astype(np.float32) / 255.0, kept_mask)

        return SegmentationResult(
            image_rgb=squared,
            fg_ratio=round(fg_ratio, 4),
            seg_score=seg_score,
            fallback_used=False,
            bbox=(cx0, cy0, cx1, cy1),
        )
