from __future__ import annotations

import os
from dataclasses import dataclass
from pathlib import Path

SERVICE_ROOT = Path(__file__).resolve().parent.parent


@dataclass(frozen=True)
class CvSettings:
    rembg_model: str
    u2net_home: Path
    siamese_onnx_path: Path
    internal_api_key: str
    model_name: str = "cv-u2net-siamese-v1"


def get_settings() -> CvSettings:
    rembg_model = os.getenv("CV_REMBG_MODEL", "u2netp").strip() or "u2netp"
    u2net_home_raw = os.getenv("CV_U2NET_HOME", "").strip()
    u2net_home = Path(u2net_home_raw) if u2net_home_raw else (SERVICE_ROOT / "models" / "u2net")

    siamese_raw = os.getenv("CV_SIAMESE_ONNX_PATH", "").strip()
    siamese_path = Path(siamese_raw) if siamese_raw else (SERVICE_ROOT / "models" / "siamese_damage.onnx")

    internal_api_key = os.getenv("CV_INTERNAL_API_KEY", "").strip()
    return CvSettings(
        rembg_model=rembg_model,
        u2net_home=u2net_home,
        siamese_onnx_path=siamese_path,
        internal_api_key=internal_api_key,
    )
