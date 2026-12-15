from __future__ import annotations

from typing import Literal

from pydantic import BaseModel, Field

CONDITION_STATUSES: tuple[str, ...] = (
    "INTACT",
    "MINOR_WEAR",
    "DAMAGED",
    "SEVERE_DAMAGE",
)

ConditionStatusLiteral = Literal["INTACT", "MINOR_WEAR", "DAMAGED", "SEVERE_DAMAGE"]
FindingSeverityLiteral = Literal["LOW", "MEDIUM", "HIGH"]


class ImageInput(BaseModel):
    dataBase64: str = Field(..., min_length=1, description="Base64-encoded image bytes")
    mimeType: str = Field(default="image/jpeg", description="MIME type of the image")


class DamageAssessRequest(BaseModel):
    equipmentName: str = Field(default="Dụng cụ thể thao", max_length=255)
    checkInOverview: ImageInput
    checkOutOverview: ImageInput
    checkInDetail: ImageInput
    checkOutDetail: ImageInput


class FindingItem(BaseModel):
    area: str
    severity: FindingSeverityLiteral
    description: str


class DamageAssessResponse(BaseModel):
    modelName: str = "cv-u2net-siamese-v1"
    conditionStatus: ConditionStatusLiteral
    damageScore: int = Field(..., ge=0, le=100)
    confidence: float = Field(..., ge=0.0, le=1.0)
    findings: list[FindingItem]
    recommendation: str


class HealthResponse(BaseModel):
    status: str
    modelName: str
    rembgModel: str
    siameseModelLoaded: bool
