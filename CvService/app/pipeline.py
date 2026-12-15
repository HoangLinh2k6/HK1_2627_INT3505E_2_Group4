from __future__ import annotations

import base64
import binascii
import io
from typing import Protocol

import numpy as np
from PIL import Image, UnidentifiedImageError

from app.quality import QualityMetrics, assess_image_quality
from app.schemas import CONDITION_STATUSES, DamageAssessRequest, DamageAssessResponse, FindingItem
from app.segmenter import ForegroundSegmenter, SegmentationResult
from app.siamese_infer import SiamesePairResult

OVERVIEW_WEIGHT = 0.4
DETAIL_WEIGHT = 0.6
FG_RATIO_MISMATCH_THRESHOLD = 3.5


class PairEvaluatorProtocol(Protocol):
    def predict_pair(self, img_in_rgb: np.ndarray, img_out_rgb: np.ndarray) -> SiamesePairResult: ...


def decode_base64_image(data_b64: str, slot_label: str) -> np.ndarray:
    raw = data_b64.strip()
    if "," in raw and raw.lower().startswith("data:"):
        raw = raw.split(",", 1)[1]
    try:
        image_bytes = base64.b64decode(raw, validate=True)
    except (binascii.Error, ValueError) as exc:
        raise ValueError(f"Invalid base64 image payload for {slot_label}.") from exc
    if not image_bytes:
        raise ValueError(f"Empty image payload for {slot_label}.")
    try:
        with Image.open(io.BytesIO(image_bytes)) as img:
            rgb = img.convert("RGB")
            return np.asarray(rgb, dtype=np.uint8)
    except (UnidentifiedImageError, OSError) as exc:
        raise ValueError(f"Unsupported or corrupted image data for {slot_label}.") from exc


def _ratio_mismatch(r1: float, r2: float) -> float:
    lo = max(min(r1, r2), 1e-4)
    hi = max(r1, r2)
    return hi / lo


def _severity_for_score(score: float) -> str:
    if score >= 65.0:
        return "HIGH"
    if score >= 30.0:
        return "MEDIUM"
    return "LOW"


def _recommendation_for_status(status: str, equipment_name: str) -> str:
    if status == "INTACT":
        return f"{equipment_name} ở tình trạng nguyên vẹn, đủ điều kiện xác nhận trả đồ và hoàn cọc."
    if status == "MINOR_WEAR":
        return f"{equipment_name} có dấu hiệu hao mòn/xước nhẹ; đề nghị nhân viên đối chiếu nhanh trước khi hoàn cọc."
    if status == "DAMAGED":
        return f"{equipment_name} có dấu hiệu hư hại rõ rệt so với lúc nhận; cần kiểm tra trực tiếp và áp dụng chính sách bồi thường."
    return f"{equipment_name} hư hại nghiêm trọng; tạm giữ tiền cọc và lập biên bản xác nhận với khách hàng."


class DamageAssessmentPipeline:
    """Two-stage class-agnostic CV pipeline: Quality Gate -> U2-Net Foreground Segmenter -> Siamese ONNX."""

    def __init__(
        self,
        segmenter: ForegroundSegmenter,
        evaluator: PairEvaluatorProtocol,
        model_name: str = "cv-u2net-siamese-v1",
    ) -> None:
        self.segmenter = segmenter
        self.evaluator = evaluator
        self.model_name = model_name

    def assess(self, request: DamageAssessRequest) -> DamageAssessResponse:
        equipment = (request.equipmentName or "Dụng cụ thể thao").strip() or "Dụng cụ thể thao"

        in_overview = decode_base64_image(request.checkInOverview.dataBase64, "checkInOverview")
        out_overview = decode_base64_image(request.checkOutOverview.dataBase64, "checkOutOverview")
        in_detail = decode_base64_image(request.checkInDetail.dataBase64, "checkInDetail")
        out_detail = decode_base64_image(request.checkOutDetail.dataBase64, "checkOutDetail")

        # 1. Quality Gate on ORIGINAL images before background removal
        qualities: dict[str, QualityMetrics] = {
            "Tổng quan lúc nhận": assess_image_quality(in_overview),
            "Tổng quan lúc trả": assess_image_quality(out_overview),
            "Cận cảnh lúc nhận": assess_image_quality(in_detail),
            "Cận cảnh lúc trả": assess_image_quality(out_detail),
        }
        quality_score = min(q.quality_score for q in qualities.values())

        # 2. Tier 1: U2-Net Foreground Segmentation -> neutral gray RGB(128,128,128) + tight crop + square letterbox
        seg_in_ov: SegmentationResult = self.segmenter.segment(in_overview)
        seg_out_ov: SegmentationResult = self.segmenter.segment(out_overview)
        seg_in_dt: SegmentationResult = self.segmenter.segment(in_detail)
        seg_out_dt: SegmentationResult = self.segmenter.segment(out_detail)

        seg_scores = [seg_in_ov.seg_score, seg_out_ov.seg_score, seg_in_dt.seg_score, seg_out_dt.seg_score]
        findings: list[FindingItem] = []

        # Report quality issues if any
        for slot_name, q in qualities.items():
            if q.issues:
                issue_desc = ", ".join(q.issues)
                findings.append(
                    FindingItem(
                        area=f"Chất lượng ảnh ({slot_name})",
                        severity="MEDIUM",
                        description=(
                            f"Ảnh {slot_name.lower()} có chất lượng thấp ({issue_desc}; "
                            f"độ nét={q.blur_variance:.1f}, độ sáng={q.mean_brightness:.1f}), độ tin cậy phân tích giảm."
                        ),
                    )
                )

        # Check extreme foreground ratio mismatch between CHECK_IN and CHECK_OUT of the same angle
        ov_mismatch = _ratio_mismatch(seg_in_ov.fg_ratio, seg_out_ov.fg_ratio)
        if ov_mismatch > FG_RATIO_MISMATCH_THRESHOLD:
            seg_scores[0] = min(seg_scores[0], 0.40)
            seg_scores[1] = min(seg_scores[1], 0.40)
            findings.append(
                FindingItem(
                    area="Góc chụp tổng quan",
                    severity="MEDIUM",
                    description=(
                        f"Tỷ lệ kích thước vật thể giữa ảnh nhận và ảnh trả chênh lệch lớn ({ov_mismatch:.1f}x), "
                        "có thể do thay đổi khoảng cách chụp hoặc sai vật thể."
                    ),
                )
            )

        dt_mismatch = _ratio_mismatch(seg_in_dt.fg_ratio, seg_out_dt.fg_ratio)
        if dt_mismatch > FG_RATIO_MISMATCH_THRESHOLD:
            seg_scores[2] = min(seg_scores[2], 0.40)
            seg_scores[3] = min(seg_scores[3], 0.40)
            findings.append(
                FindingItem(
                    area="Góc chụp cận cảnh",
                    severity="MEDIUM",
                    description=(
                        f"Tỷ lệ kích thước vật thể ở góc cận cảnh chênh lệch lớn ({dt_mismatch:.1f}x), "
                        "cần kiểm tra lại góc chụp hoặc đối chiếu bằng mô hình dự phòng."
                    ),
                )
            )

        # 3. Tier 2: Siamese ONNX evaluation for OVERVIEW (0.4) & DETAIL (0.6)
        ov_res = self.evaluator.predict_pair(seg_in_ov.image_rgb, seg_out_ov.image_rgb)
        dt_res = self.evaluator.predict_pair(seg_in_dt.image_rgb, seg_out_dt.image_rgb)

        combined_score = int(round(max(0.0, min(100.0, OVERVIEW_WEIGHT * ov_res.damage_score + DETAIL_WEIGHT * dt_res.damage_score))))

        num_classes = len(CONDITION_STATUSES)
        ov_probs = ov_res.class_probs if len(ov_res.class_probs) == num_classes else [1.0 / num_classes] * num_classes
        dt_probs = dt_res.class_probs if len(dt_res.class_probs) == num_classes else [1.0 / num_classes] * num_classes
        combined_probs = [OVERVIEW_WEIGHT * ov_probs[i] + DETAIL_WEIGHT * dt_probs[i] for i in range(num_classes)]

        best_idx = int(np.argmax(combined_probs))
        condition_status = CONDITION_STATUSES[best_idx]
        siamese_prob = float(combined_probs[best_idx])

        avg_seg_score = sum(seg_scores) / len(seg_scores)
        raw_conf = min(quality_score, 0.45 * avg_seg_score + 0.55 * siamese_prob)
        confidence = round(max(0.05, min(0.99, raw_conf)), 2)

        findings.append(
            FindingItem(
                area="Tổng quan thiết bị",
                severity=_severity_for_score(ov_res.damage_score),
                description=(
                    f"So sánh cặp ảnh tổng quan của {equipment} ghi nhận mức điểm thay đổi "
                    f"{ov_res.damage_score:.1f}/100 (phân loại: {ov_res.predicted_class})."
                ),
            )
        )
        findings.append(
            FindingItem(
                area="Chi tiết bề mặt thiết bị",
                severity=_severity_for_score(dt_res.damage_score),
                description=(
                    f"So sánh cặp ảnh cận cảnh của {equipment} ghi nhận mức điểm thay đổi "
                    f"{dt_res.damage_score:.1f}/100 (phân loại: {dt_res.predicted_class})."
                ),
            )
        )

        return DamageAssessResponse(
            modelName=self.model_name,
            conditionStatus=condition_status,  # type: ignore[arg-type]
            damageScore=combined_score,
            confidence=confidence,
            findings=findings,
            recommendation=_recommendation_for_status(condition_status, equipment),
        )
