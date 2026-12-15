from __future__ import annotations

import base64
import io
from pathlib import Path

import cv2
import numpy as np
import pytest
from fastapi.testclient import TestClient
from PIL import Image

from app.main import app, get_pipeline
from app.pipeline import DamageAssessmentPipeline
from app.quality import assess_image_quality
from app.schemas import CONDITION_STATUSES, DamageAssessRequest, ImageInput
from app.segmenter import FALLBACK_SEG_SCORE, ForegroundSegmenter, NEUTRAL_GRAY_RGB
from app.siamese_infer import SiameseOnnxEvaluator, SiamesePairResult

SERVICE_ROOT = Path(__file__).resolve().parent.parent
ONNX_MODEL_PATH = SERVICE_ROOT / "models" / "siamese_damage.onnx"


def _encode_rgb_to_b64(rgb: np.ndarray, fmt: str = "PNG") -> str:
    buf = io.BytesIO()
    Image.fromarray(rgb, mode="RGB").save(buf, format=fmt)
    return base64.b64encode(buf.getvalue()).decode("ascii")


def _make_sharp_equipment_image(seed: int = 1, h: int = 240, w: int = 320) -> np.ndarray:
    rng = np.random.RandomState(seed)
    img = rng.randint(150, 210, size=(h, w, 3), dtype=np.uint8)
    # Draw sharp high-contrast object in center
    cv2.rectangle(img, (w // 4, h // 5), (3 * w // 4, 4 * h // 5), (30, 80, 200), -1)
    for x in range(w // 4 + 8, 3 * w // 4, 12):
        cv2.line(img, (x, h // 5), (x, 4 * h // 5), (240, 240, 240), 2)
    for y in range(h // 5 + 8, 4 * h // 5, 12):
        cv2.line(img, (w // 4, y), (3 * w // 4, y), (20, 20, 20), 2)
    return img


def _center_rect_mask_fn(pil_img: Image.Image) -> np.ndarray:
    w, h = pil_img.size
    mask = np.zeros((h, w), dtype=np.uint8)
    cv2.rectangle(mask, (w // 4, h // 5), (3 * w // 4, 4 * h // 5), 255, -1)
    return mask


class _StubEvaluator:
    def predict_pair(self, img_in_rgb: np.ndarray, img_out_rgb: np.ndarray) -> SiamesePairResult:
        return SiamesePairResult(
            damage_score=9.5,
            class_probs=[0.94, 0.04, 0.01, 0.01],
            predicted_class="INTACT",
            top_prob=0.94,
        )


def test_quality_gate_penalizes_blurry_and_dark_images_below_threshold() -> None:
    blurry = np.full((224, 224, 3), 120, dtype=np.uint8)
    dark = np.full((224, 224, 3), 10, dtype=np.uint8)

    q_blur = assess_image_quality(blurry)
    q_dark = assess_image_quality(dark)
    assert "blurry" in q_blur.issues
    assert q_blur.quality_score < 0.55
    assert "too_dark" in q_dark.issues
    assert q_dark.quality_score < 0.55

    # End-to-end pipeline confidence must drop below 0.75 on blurry/dark images
    segmenter = ForegroundSegmenter(mask_fn=_center_rect_mask_fn)
    pipeline = DamageAssessmentPipeline(segmenter=segmenter, evaluator=_StubEvaluator())
    sharp = _make_sharp_equipment_image()

    req = DamageAssessRequest(
        equipmentName="Vợt cầu lông Yonex",
        checkInOverview=ImageInput(dataBase64=_encode_rgb_to_b64(blurry)),
        checkOutOverview=ImageInput(dataBase64=_encode_rgb_to_b64(sharp)),
        checkInDetail=ImageInput(dataBase64=_encode_rgb_to_b64(dark)),
        checkOutDetail=ImageInput(dataBase64=_encode_rgb_to_b64(sharp)),
    )
    res = pipeline.assess(req)
    assert res.confidence < 0.75
    assert res.modelName == "cv-u2net-siamese-v1"


def test_foreground_segmenter_standard_and_fallback_branches() -> None:
    img = _make_sharp_equipment_image(h=200, w=320)

    # 1. Standard segmentation branch: square output on neutral gray RGB(128,128,128)
    seg_ok = ForegroundSegmenter(mask_fn=_center_rect_mask_fn).segment(img)
    assert seg_ok.fallback_used is False
    assert seg_ok.image_rgb.shape[0] == seg_ok.image_rgb.shape[1]
    assert seg_ok.seg_score >= 0.80
    # Corners of letterboxed square must be neutral gray RGB(128,128,128)
    assert tuple(seg_ok.image_rgb[0, 0].tolist()) == NEUTRAL_GRAY_RGB
    assert tuple(seg_ok.image_rgb[-1, -1].tolist()) == NEUTRAL_GRAY_RGB

    # 2. Fallback when mask is empty (fg_ratio < 0.03)
    empty_seg = ForegroundSegmenter(mask_fn=lambda p: np.zeros((p.size[1], p.size[0]), dtype=np.uint8)).segment(img)
    assert empty_seg.fallback_used is True
    assert empty_seg.seg_score == FALLBACK_SEG_SCORE
    assert empty_seg.image_rgb.shape[0] == empty_seg.image_rgb.shape[1]

    # 3. Fallback when mask covers entire frame (fg_ratio > 0.96)
    full_seg = ForegroundSegmenter(mask_fn=lambda p: np.full((p.size[1], p.size[0]), 255, dtype=np.uint8)).segment(img)
    assert full_seg.fallback_used is True
    assert full_seg.seg_score == FALLBACK_SEG_SCORE
    assert full_seg.image_rgb.shape[0] == full_seg.image_rgb.shape[1]


def test_siamese_onnx_evaluator_runs_on_exported_model() -> None:
    if not ONNX_MODEL_PATH.is_file():
        pytest.skip(f"ONNX model not found at {ONNX_MODEL_PATH}")

    evaluator = SiameseOnnxEvaluator(onnx_path=ONNX_MODEL_PATH)
    img_in = _make_sharp_equipment_image(seed=10, h=224, w=224)
    img_out = _make_sharp_equipment_image(seed=10, h=224, w=224)

    result = evaluator.predict_pair(img_in, img_out)
    assert 0.0 <= result.damage_score <= 100.0
    assert result.predicted_class in CONDITION_STATUSES
    assert len(result.class_probs) == len(CONDITION_STATUSES)
    assert abs(sum(result.class_probs) - 1.0) < 1e-3
    assert 0.0 <= result.top_prob <= 1.0


def test_fastapi_endpoints_health_auth_and_validation(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("CV_INTERNAL_API_KEY", "secret-cv-key")

    segmenter = ForegroundSegmenter(mask_fn=_center_rect_mask_fn)
    test_pipeline = DamageAssessmentPipeline(segmenter=segmenter, evaluator=_StubEvaluator())
    app.dependency_overrides[get_pipeline] = lambda: test_pipeline

    try:
        client = TestClient(app)

        # GET /health -> 200
        health_res = client.get("/health")
        assert health_res.status_code == 200
        health_body = health_res.json()
        assert health_body["status"] == "ok"
        assert health_body["modelName"] == "cv-u2net-siamese-v1"

        img_b64 = _encode_rgb_to_b64(_make_sharp_equipment_image())
        valid_payload = {
            "equipmentName": "Vợt Pickleball Joola",
            "checkInOverview": {"dataBase64": img_b64, "mimeType": "image/png"},
            "checkOutOverview": {"dataBase64": img_b64, "mimeType": "image/png"},
            "checkInDetail": {"dataBase64": img_b64, "mimeType": "image/png"},
            "checkOutDetail": {"dataBase64": img_b64, "mimeType": "image/png"},
        }

        # Wrong API key -> 401
        res_unauth = client.post(
            "/internal/v1/damage-assess",
            json=valid_payload,
            headers={"X-Internal-Api-Key": "wrong-key"},
        )
        assert res_unauth.status_code == 401

        # Missing required images -> 422
        res_missing = client.post(
            "/internal/v1/damage-assess",
            json={"equipmentName": "Vợt", "checkInOverview": {"dataBase64": img_b64}},
            headers={"X-Internal-Api-Key": "secret-cv-key"},
        )
        assert res_missing.status_code in (400, 422)

        # Valid 4 images + valid API key -> 200
        res_ok = client.post(
            "/internal/v1/damage-assess",
            json=valid_payload,
            headers={"X-Internal-Api-Key": "secret-cv-key"},
        )
        assert res_ok.status_code == 200
        body = res_ok.json()
        assert body["modelName"] == "cv-u2net-siamese-v1"
        assert body["conditionStatus"] in CONDITION_STATUSES
        assert 0 <= body["damageScore"] <= 100
        assert 0.05 <= body["confidence"] <= 0.99
        assert len(body["findings"]) >= 2
        assert body["recommendation"]
    finally:
        app.dependency_overrides.clear()
