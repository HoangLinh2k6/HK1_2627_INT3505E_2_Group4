from __future__ import annotations

from dataclasses import dataclass

import cv2
import numpy as np

BLUR_THRESHOLD = 35.0
BRIGHTNESS_MIN = 25.0
BRIGHTNESS_MAX = 235.0


@dataclass(frozen=True)
class QualityMetrics:
    blur_variance: float
    mean_brightness: float
    quality_score: float
    issues: list[str]


def assess_image_quality(rgb_image: np.ndarray) -> QualityMetrics:
    """Measure Laplacian blur variance and mean brightness on the ORIGINAL image before background removal."""
    if rgb_image is None or rgb_image.size == 0:
        return QualityMetrics(
            blur_variance=0.0,
            mean_brightness=0.0,
            quality_score=0.10,
            issues=["empty_image"],
        )

    gray = cv2.cvtColor(rgb_image, cv2.COLOR_RGB2GRAY)
    blur_var = float(cv2.Laplacian(gray, cv2.CV_64F).var())
    mean_brightness = float(np.mean(gray))

    issues: list[str] = []
    score = 0.96

    if blur_var < BLUR_THRESHOLD:
        issues.append("blurry")
        # Scale down strictly below 0.55 when blurry
        blur_ratio = max(0.0, min(1.0, blur_var / BLUR_THRESHOLD))
        score = min(score, 0.25 + 0.27 * blur_ratio)
    else:
        # Mild bonus/penalty for moderate sharpness
        sharpness_factor = min(1.0, (blur_var - BLUR_THRESHOLD) / 165.0)
        score = min(score, 0.84 + 0.14 * sharpness_factor)

    if mean_brightness < BRIGHTNESS_MIN:
        issues.append("too_dark")
        dark_ratio = max(0.0, min(1.0, mean_brightness / BRIGHTNESS_MIN))
        score = min(score, 0.20 + 0.30 * dark_ratio)
    elif mean_brightness > BRIGHTNESS_MAX:
        issues.append("too_bright")
        over_ratio = max(0.0, min(1.0, (255.0 - mean_brightness) / (255.0 - BRIGHTNESS_MAX)))
        score = min(score, 0.20 + 0.30 * over_ratio)
    else:
        # Ideal brightness around 128; mild drop near edges
        dist = abs(mean_brightness - 128.0) / 107.0
        exposure_score = 0.98 - 0.10 * min(1.0, dist)
        score = min(score, exposure_score)

    return QualityMetrics(
        blur_variance=round(blur_var, 2),
        mean_brightness=round(mean_brightness, 2),
        quality_score=round(max(0.05, min(0.99, score)), 4),
        issues=issues,
    )
