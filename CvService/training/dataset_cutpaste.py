from __future__ import annotations

import json
import math
import random
from dataclasses import dataclass
from pathlib import Path
from typing import Sequence

import cv2
import numpy as np
import torch
from PIL import Image
from torch.utils.data import Dataset

from app.config import get_settings
from app.segmenter import ForegroundSegmenter, NEUTRAL_GRAY_RGB, letterbox_square

IMAGENET_MEAN = np.array([0.485, 0.456, 0.406], dtype=np.float32)
IMAGENET_STD = np.array([0.229, 0.224, 0.225], dtype=np.float32)
IMAGE_EXTENSIONS = {".jpg", ".jpeg", ".png", ".webp", ".bmp"}


@dataclass(frozen=True)
class LoadedDataset:
    items: list[tuple[np.ndarray, np.ndarray]]
    paths: list[Path]
    num_raw_images: int
    num_segmented_images: int
    num_dropped_fallback: int


def _to_tensor(rgb_image: np.ndarray, size: int = 224) -> torch.Tensor:
    resized = cv2.resize(rgb_image, (size, size), interpolation=cv2.INTER_AREA)
    arr = resized.astype(np.float32) / 255.0
    arr = (arr - IMAGENET_MEAN) / IMAGENET_STD
    arr = np.transpose(arr, (2, 0, 1))
    return torch.from_numpy(arr.astype(np.float32))


def _estimate_object_mask(rgb_image: np.ndarray) -> np.ndarray:
    """Estimate foreground mask on neutral gray RGB(128,128,128) background."""
    bg = np.array(NEUTRAL_GRAY_RGB, dtype=np.int16)
    diff = np.abs(rgb_image.astype(np.int16) - bg).max(axis=2)
    mask = (diff > 10).astype(np.uint8)
    if mask.sum() < 0.03 * mask.size:
        h, w = mask.shape
        mask = np.zeros((h, w), dtype=np.uint8)
        cv2.rectangle(mask, (w // 6, h // 6), (5 * w // 6, 5 * h // 6), 1, -1)
    return mask


def generate_synthetic_equipment_image(index: int, size: int = 224) -> tuple[np.ndarray, np.ndarray]:
    """Synthesize diverse equipment shapes (racket, ball, shoe/insole, tube/grip) on neutral gray RGB(128,128,128)."""
    rng = random.Random(10_000 + index)
    img = np.full((size, size, 3), NEUTRAL_GRAY_RGB, dtype=np.uint8)
    mask = np.zeros((size, size), dtype=np.uint8)

    shape_type = index % 4
    primary = (rng.randint(30, 230), rng.randint(30, 230), rng.randint(30, 230))
    secondary = (rng.randint(20, 240), rng.randint(20, 240), rng.randint(20, 240))
    accent = (rng.randint(15, 245), rng.randint(15, 245), rng.randint(15, 245))

    cx = size // 2 + rng.randint(-10, 10)
    cy = size // 2 + rng.randint(-10, 10)

    if shape_type == 0:
        head_cy = cy - 26
        axes = (rng.randint(36, 48), rng.randint(48, 60))
        cv2.ellipse(img, (cx, head_cy), axes, 0, 0, 360, primary, -1)
        cv2.ellipse(mask, (cx, head_cy), axes, 0, 0, 360, 1, -1)
        inner_axes = (max(10, axes[0] - 8), max(12, axes[1] - 8))
        cv2.ellipse(img, (cx, head_cy), inner_axes, 0, 0, 360, (220, 220, 215), -1)
        for gx in range(cx - inner_axes[0], cx + inner_axes[0], 9):
            cv2.line(img, (gx, head_cy - inner_axes[1]), (gx, head_cy + inner_axes[1]), (90, 90, 95), 1)
        for gy in range(head_cy - inner_axes[1], head_cy + inner_axes[1], 9):
            cv2.line(img, (cx - inner_axes[0], gy), (cx + inner_axes[0], gy), (90, 90, 95), 1)
        cv2.ellipse(img, (cx, head_cy), axes, 0, 0, 360, primary, 8)
        shaft_top = head_cy + axes[1] - 4
        cv2.rectangle(img, (cx - 5, shaft_top), (cx + 5, shaft_top + 36), secondary, -1)
        cv2.rectangle(mask, (cx - 5, shaft_top), (cx + 5, shaft_top + 36), 1, -1)
        cv2.rectangle(img, (cx - 10, shaft_top + 30), (cx + 10, min(size - 8, shaft_top + 78)), accent, -1)
        cv2.rectangle(mask, (cx - 10, shaft_top + 30), (cx + 10, min(size - 8, shaft_top + 78)), 1, -1)

    elif shape_type == 1:
        radius = rng.randint(52, 68)
        cv2.circle(img, (cx, cy), radius, primary, -1)
        cv2.circle(mask, (cx, cy), radius, 1, -1)
        cv2.ellipse(img, (cx, cy), (radius, radius // 2), rng.randint(0, 180), 0, 360, secondary, 3)
        cv2.ellipse(img, (cx, cy), (radius // 2, radius), rng.randint(0, 180), 0, 360, accent, 3)
        cv2.circle(img, (cx - radius // 3, cy - radius // 3), radius // 5, (240, 240, 240), -1)

    elif shape_type == 2:
        pts = np.array(
            [
                [cx - 68, cy + 28],
                [cx - 58, cy - 22],
                [cx - 12, cy - 34],
                [cx + 38, cy - 12],
                [cx + 72, cy + 8],
                [cx + 66, cy + 34],
                [cx - 64, cy + 36],
            ],
            dtype=np.int32,
        )
        cv2.fillPoly(img, [pts], primary)
        cv2.fillPoly(mask, [pts], 1)
        cv2.line(img, (cx - 64, cy + 24), (cx + 66, cy + 24), (235, 235, 235), 7)
        for i in range(4):
            lx = cx - 20 + i * 14
            cv2.line(img, (lx, cy - 18), (lx + 8, cy - 4), accent, 3)

    else:
        w_half = rng.randint(24, 34)
        h_half = rng.randint(60, 74)
        cv2.rectangle(img, (cx - w_half, cy - h_half), (cx + w_half, cy + h_half), primary, -1)
        cv2.rectangle(mask, (cx - w_half, cy - h_half), (cx + w_half, cy + h_half), 1, -1)
        cv2.ellipse(img, (cx, cy - h_half), (w_half, 10), 0, 0, 360, secondary, -1)
        cv2.ellipse(mask, (cx, cy - h_half), (w_half, 10), 0, 0, 360, 1, -1)
        cv2.ellipse(img, (cx, cy + h_half), (w_half, 10), 0, 0, 360, secondary, -1)
        cv2.ellipse(mask, (cx, cy + h_half), (w_half, 10), 0, 0, 360, 1, -1)
        cv2.rectangle(img, (cx - w_half, cy - 22), (cx + w_half, cy + 16), accent, -1)
        cv2.line(img, (cx - w_half, cy - 5), (cx + w_half, cy - 5), (240, 240, 240), 4)

    noise = np.random.RandomState(index + 77).randint(-8, 9, size=img.shape, dtype=np.int16)
    textured = np.clip(img.astype(np.int16) + noise, 0, 255).astype(np.uint8)
    bg = np.full_like(img, NEUTRAL_GRAY_RGB)
    out = np.where(mask[:, :, None] > 0, textured, bg)
    return out, mask


def _augment_benign(rgb: np.ndarray, mask: np.ndarray, rng: random.Random) -> tuple[np.ndarray, np.ndarray]:
    """Benign check-out variation: rotation +-18 deg, brightness/contrast jitter, small shift, keeping neutral gray bg."""
    h, w = rgb.shape[:2]
    angle = rng.uniform(-18.0, 18.0)
    tx = rng.uniform(-0.04 * w, 0.04 * w)
    ty = rng.uniform(-0.04 * h, 0.04 * h)
    mat = cv2.getRotationMatrix2D((w / 2.0, h / 2.0), angle, rng.uniform(0.94, 1.06))
    mat[0, 2] += tx
    mat[1, 2] += ty

    warped_img = cv2.warpAffine(
        rgb, mat, (w, h), flags=cv2.INTER_LINEAR, borderMode=cv2.BORDER_CONSTANT, borderValue=NEUTRAL_GRAY_RGB
    )
    warped_mask = cv2.warpAffine(
        mask, mat, (w, h), flags=cv2.INTER_NEAREST, borderMode=cv2.BORDER_CONSTANT, borderValue=0
    )

    # Lighting/exposure jitter on foreground only (covers +-18% brightness variation)
    alpha = rng.uniform(0.82, 1.22)
    beta = rng.uniform(-18.0, 18.0)
    adjusted = np.clip(warped_img.astype(np.float32) * alpha + beta, 0, 255).astype(np.uint8)
    bg = np.full_like(warped_img, NEUTRAL_GRAY_RGB)
    out_img = np.where(warped_mask[:, :, None] > 0, adjusted, bg)
    return out_img, warped_mask


def _apply_damage_inside_mask(rgb: np.ndarray, mask: np.ndarray, severity_class: int, rng: random.Random) -> np.ndarray:
    """Apply CutPaste patches and/or cracks strictly inside the foreground object mask."""
    out = rgb.copy()
    ys, xs = np.where(mask > 0)
    if ys.size < 25:
        return out

    fg_area = float(ys.size)
    y_min, y_max = int(ys.min()), int(ys.max())
    x_min, x_max = int(xs.min()), int(xs.max())

    def _draw_crack(num_strokes: int, thickness: int, dark_val: int) -> None:
        for _ in range(num_strokes):
            idx = rng.randrange(0, ys.size)
            cy, cx = int(ys[idx]), int(xs[idx])
            length = rng.randint(18, 52) if severity_class >= 2 else rng.randint(12, 30)
            angle = rng.uniform(0, 2 * math.pi)
            pts = [(cx, cy)]
            for step in range(1, 5):
                nx = int(cx + (length * step / 4.0) * math.cos(angle) + rng.randint(-5, 5))
                ny = int(cy + (length * step / 4.0) * math.sin(angle) + rng.randint(-5, 5))
                pts.append((nx, ny))
            crack_layer = out.copy()
            color = (dark_val, dark_val, dark_val)
            for p1, p2 in zip(pts, pts[1:]):
                cv2.line(crack_layer, p1, p2, color, thickness, lineType=cv2.LINE_AA)
            out[mask > 0] = crack_layer[mask > 0]

    def _apply_cutpaste(area_frac_low: float, area_frac_high: float, darken: bool) -> None:
        target_area = rng.uniform(area_frac_low, area_frac_high) * fg_area
        side = max(8, int(round(math.sqrt(target_area))))
        ph = min(side, max(8, y_max - y_min))
        pw = min(side, max(8, x_max - x_min))
        if ph < 4 or pw < 4:
            return
        idx_src = rng.randrange(0, ys.size)
        sy = max(y_min, min(y_max - ph, int(ys[idx_src]) - ph // 2))
        sx = max(x_min, min(x_max - pw, int(xs[idx_src]) - pw // 2))
        patch = out[sy : sy + ph, sx : sx + pw].copy()
        patch = cv2.rotate(patch, rng.choice([cv2.ROTATE_90_CLOCKWISE, cv2.ROTATE_180, cv2.ROTATE_90_COUNTERCLOCKWISE]))
        if darken:
            patch = np.clip(patch.astype(np.float32) * rng.uniform(0.30, 0.60), 0, 255).astype(np.uint8)
        else:
            patch = np.clip(patch.astype(np.float32) * rng.uniform(0.65, 1.35) + rng.uniform(-25, 25), 0, 255).astype(np.uint8)

        idx_dst = rng.randrange(0, ys.size)
        dy = max(y_min, min(y_max - ph, int(ys[idx_dst]) - ph // 2))
        dx = max(x_min, min(x_max - pw, int(xs[idx_dst]) - pw // 2))

        sub_mask = mask[dy : dy + ph, dx : dx + pw] > 0
        if patch.shape[:2] != (ph, pw):
            patch = cv2.resize(patch, (pw, ph), interpolation=cv2.INTER_LINEAR)
        region = out[dy : dy + ph, dx : dx + pw]
        region[sub_mask] = patch[sub_mask]
        out[dy : dy + ph, dx : dx + pw] = region

    if severity_class == 1:
        if rng.random() < 0.55:
            _draw_crack(num_strokes=rng.randint(1, 2), thickness=2, dark_val=rng.randint(35, 90))
        else:
            _apply_cutpaste(0.06, 0.11, darken=False)
    elif severity_class == 2:
        _draw_crack(num_strokes=rng.randint(2, 3), thickness=3, dark_val=rng.randint(15, 55))
        _apply_cutpaste(0.10, 0.18, darken=True)
    elif severity_class == 3:
        _draw_crack(num_strokes=rng.randint(3, 5), thickness=4, dark_val=rng.randint(5, 35))
        _apply_cutpaste(0.18, 0.30, darken=True)

    return out


class CutPasteSiameseDataset(Dataset):
    """Generates balanced (CHECK_IN, CHECK_OUT) pairs on neutral gray RGB(128,128,128) across 4 damage classes."""

    SCORE_RANGES: dict[int, tuple[float, float]] = {
        0: (0.02, 0.12),
        1: (0.24, 0.44),
        2: (0.52, 0.72),
        3: (0.76, 0.95),
    }

    def __init__(
        self,
        base_items: Sequence[tuple[np.ndarray, np.ndarray]],
        pairs_per_image: int = 4,
        seed: int = 42,
        deterministic: bool = False,
    ) -> None:
        self.base_items = list(base_items)
        self.pairs_per_image = pairs_per_image
        self.seed = seed
        self.deterministic = deterministic

    def __len__(self) -> int:
        return len(self.base_items) * self.pairs_per_image

    def __getitem__(self, idx: int) -> tuple[torch.Tensor, torch.Tensor, torch.Tensor, torch.Tensor]:
        img_idx = idx // self.pairs_per_image
        label = idx % 4
        rng = random.Random(self.seed + idx) if self.deterministic else random.Random()

        base_rgb, base_mask = self.base_items[img_idx]
        img_out, mask_out = _augment_benign(base_rgb, base_mask, rng)
        if label > 0:
            img_out = _apply_damage_inside_mask(img_out, mask_out, label, rng)

        lo, hi = self.SCORE_RANGES[label]
        target_score = rng.uniform(lo, hi)

        t_in = _to_tensor(base_rgb)
        t_out = _to_tensor(img_out)
        return (
            t_in,
            t_out,
            torch.tensor(label, dtype=torch.long),
            torch.tensor(target_score, dtype=torch.float32),
        )


def load_base_images_from_dir(
    data_dir: Path,
    pre_segment: bool = False,
    segmenter: ForegroundSegmenter | None = None,
    cache_dir: Path | None = None,
    size: int = 224,
) -> LoadedDataset:
    raw_paths = sorted(p for p in data_dir.rglob("*") if p.is_file() and p.suffix.lower() in IMAGE_EXTENSIONS)
    if not raw_paths:
        raise ValueError(f"No image files found in {data_dir}")

    num_raw = len(raw_paths)
    items: list[tuple[np.ndarray, np.ndarray]] = []
    kept_paths: list[Path] = []
    dropped_fallback = 0

    if pre_segment:
        seg_cache_dir = cache_dir if cache_dir is not None else (data_dir.parent / "segmented")
        seg_cache_dir.mkdir(parents=True, exist_ok=True)
        failed_manifest = seg_cache_dir / "_failed_fallback.json"
        failed_names: set[str] = set()
        if failed_manifest.is_file():
            try:
                failed_names = set(json.loads(failed_manifest.read_text(encoding="utf-8")))
            except Exception:
                failed_names = set()

        settings = get_settings()
        seg = segmenter or ForegroundSegmenter(
            model_name=settings.rembg_model,
            u2net_home=settings.u2net_home,
        )

        newly_processed = 0
        cache_hits = 0

        for idx, path in enumerate(raw_paths, start=1):
            cached_file = seg_cache_dir / f"{path.stem}.png"
            if cached_file.is_file():
                with Image.open(cached_file) as pil_cached:
                    rgb = np.asarray(pil_cached.convert("RGB"), dtype=np.uint8)
                if rgb.shape[:2] != (size, size):
                    rgb = cv2.resize(rgb, (size, size), interpolation=cv2.INTER_AREA)
                items.append((rgb, _estimate_object_mask(rgb)))
                kept_paths.append(cached_file)
                cache_hits += 1
                continue

            if path.name in failed_names:
                dropped_fallback += 1
                continue

            try:
                with Image.open(path) as pil_img:
                    rgb_orig = np.asarray(pil_img.convert("RGB"), dtype=np.uint8)
            except Exception:
                failed_names.add(path.name)
                dropped_fallback += 1
                continue

            seg_res = seg.segment(rgb_orig)
            newly_processed += 1
            if seg_res.fallback_used:
                failed_names.add(path.name)
                dropped_fallback += 1
            else:
                rgb_resized = cv2.resize(seg_res.image_rgb, (size, size), interpolation=cv2.INTER_AREA)
                Image.fromarray(rgb_resized, mode="RGB").save(cached_file, format="PNG")
                items.append((rgb_resized, _estimate_object_mask(rgb_resized)))
                kept_paths.append(cached_file)

            if idx % 100 == 0 or idx == num_raw:
                failed_manifest.write_text(json.dumps(sorted(failed_names), indent=2), encoding="utf-8")
                print(
                    f"[pre_segment] {idx}/{num_raw} processed (kept={len(items)}, dropped_fallback={dropped_fallback}, cache_hits={cache_hits})",
                    flush=True,
                )

        failed_manifest.write_text(json.dumps(sorted(failed_names), indent=2), encoding="utf-8")
    else:
        for path in raw_paths:
            with Image.open(path) as pil_img:
                rgb = np.asarray(pil_img.convert("RGB"), dtype=np.uint8)
            rgb = letterbox_square(rgb, NEUTRAL_GRAY_RGB)
            rgb = cv2.resize(rgb, (size, size), interpolation=cv2.INTER_AREA)
            items.append((rgb, _estimate_object_mask(rgb)))
            kept_paths.append(path)

    return LoadedDataset(
        items=items,
        paths=kept_paths,
        num_raw_images=num_raw,
        num_segmented_images=len(items),
        num_dropped_fallback=dropped_fallback,
    )


def build_synthetic_base_images(num_samples: int = 240, size: int = 224) -> list[tuple[np.ndarray, np.ndarray]]:
    return [generate_synthetic_equipment_image(i, size=size) for i in range(num_samples)]
