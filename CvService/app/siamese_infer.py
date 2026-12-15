from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path

import cv2
import numpy as np
import onnxruntime as ort

from app.schemas import CONDITION_STATUSES

IMAGENET_MEAN = np.array([0.485, 0.456, 0.406], dtype=np.float32)
IMAGENET_STD = np.array([0.229, 0.224, 0.225], dtype=np.float32)
INPUT_SIZE = 224


@dataclass(frozen=True)
class SiamesePairResult:
    damage_score: float
    class_probs: list[float]
    predicted_class: str
    top_prob: float


def preprocess_for_siamese(rgb_image: np.ndarray, size: int = INPUT_SIZE) -> np.ndarray:
    """Resize to 224x224, normalize with ImageNet mean/std, and return NCHW float32 tensor [1, 3, H, W]."""
    resized = cv2.resize(rgb_image, (size, size), interpolation=cv2.INTER_AREA)
    arr = resized.astype(np.float32) / 255.0
    arr = (arr - IMAGENET_MEAN) / IMAGENET_STD
    arr = np.transpose(arr, (2, 0, 1))
    return np.expand_dims(arr, axis=0).astype(np.float32)


def _softmax(logits: np.ndarray) -> np.ndarray:
    shifted = logits - np.max(logits)
    exp = np.exp(shifted)
    return exp / np.sum(exp)


class SiameseOnnxEvaluator:
    """Runs ONNX Runtime inference on SiameseDamageNet (MobileNetV3-Small backbone)."""

    def __init__(self, onnx_path: str | Path, class_names: tuple[str, ...] = CONDITION_STATUSES) -> None:
        self.onnx_path = Path(onnx_path)
        self.class_names = class_names
        if not self.onnx_path.is_file():
            raise FileNotFoundError(f"Siamese ONNX model not found at {self.onnx_path}")

        sess_options = ort.SessionOptions()
        sess_options.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
        self.session = ort.InferenceSession(
            str(self.onnx_path),
            sess_options=sess_options,
            providers=["CPUExecutionProvider"],
        )

    def predict_pair(self, img_in_rgb: np.ndarray, img_out_rgb: np.ndarray) -> SiamesePairResult:
        t_in = preprocess_for_siamese(img_in_rgb)
        t_out = preprocess_for_siamese(img_out_rgb)

        outputs = self.session.run(
            ["damage_score", "class_logits"],
            {"img_in": t_in, "img_out": t_out},
        )
        raw_score = float(np.asarray(outputs[0]).reshape(-1)[0])
        logits = np.asarray(outputs[1], dtype=np.float32).reshape(-1)
        probs = _softmax(logits)

        damage_score = max(0.0, min(100.0, raw_score))
        best_idx = int(np.argmax(probs))
        predicted_class = self.class_names[best_idx] if best_idx < len(self.class_names) else self.class_names[0]
        top_prob = float(probs[best_idx])

        return SiamesePairResult(
            damage_score=round(damage_score, 2),
            class_probs=[float(p) for p in probs],
            predicted_class=predicted_class,
            top_prob=round(top_prob, 4),
        )
