from __future__ import annotations

import hmac
from functools import lru_cache

from fastapi import Depends, FastAPI, Header, HTTPException, status

from app.config import CvSettings, get_settings
from app.pipeline import DamageAssessmentPipeline
from app.schemas import DamageAssessRequest, DamageAssessResponse, HealthResponse
from app.segmenter import ForegroundSegmenter
from app.siamese_infer import SiameseOnnxEvaluator

app = FastAPI(
    title="CvService - Class-Agnostic Rental Damage Assessment",
    version="1.0.0",
)


@lru_cache(maxsize=1)
def _build_default_pipeline(rembg_model: str, u2net_home: str, siamese_onnx_path: str, model_name: str) -> DamageAssessmentPipeline:
    segmenter = ForegroundSegmenter(model_name=rembg_model, u2net_home=u2net_home)
    evaluator = SiameseOnnxEvaluator(onnx_path=siamese_onnx_path)
    return DamageAssessmentPipeline(segmenter=segmenter, evaluator=evaluator, model_name=model_name)


def get_pipeline(settings: CvSettings = Depends(get_settings)) -> DamageAssessmentPipeline:
    return _build_default_pipeline(
        settings.rembg_model,
        str(settings.u2net_home),
        str(settings.siamese_onnx_path),
        settings.model_name,
    )


def verify_internal_api_key(
    x_internal_api_key: str | None = Header(default=None, alias="X-Internal-Api-Key"),
    settings: CvSettings = Depends(get_settings),
) -> None:
    expected = settings.internal_api_key
    if not expected:
        return
    if not x_internal_api_key or not hmac.compare_digest(x_internal_api_key, expected):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Invalid or missing X-Internal-Api-Key.",
        )


@app.get("/health", response_model=HealthResponse)
def health(settings: CvSettings = Depends(get_settings)) -> HealthResponse:
    return HealthResponse(
        status="ok",
        modelName=settings.model_name,
        rembgModel=settings.rembg_model,
        siameseModelLoaded=settings.siamese_onnx_path.is_file(),
    )


@app.post("/internal/v1/damage-assess", response_model=DamageAssessResponse)
def assess_damage(
    payload: DamageAssessRequest,
    _: None = Depends(verify_internal_api_key),
    pipeline: DamageAssessmentPipeline = Depends(get_pipeline),
) -> DamageAssessResponse:
    try:
        return pipeline.assess(payload)
    except ValueError as exc:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail=str(exc),
        ) from exc
    except FileNotFoundError as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail=str(exc),
        ) from exc
