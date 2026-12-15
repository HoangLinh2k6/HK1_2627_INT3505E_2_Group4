from __future__ import annotations

import logging

import torch
import torch.nn as nn
import torch.nn.functional as F
from torchvision.models import MobileNet_V3_Small_Weights, mobilenet_v3_small

logger = logging.getLogger(__name__)

CLASS_NAMES: tuple[str, ...] = (
    "INTACT",
    "MINOR_WEAR",
    "DAMAGED",
    "SEVERE_DAMAGE",
)


class SiameseDamageNet(nn.Module):
    """Two-branch Siamese network with MobileNetV3-Small backbone for class-agnostic damage assessment."""

    def __init__(self, num_classes: int = len(CLASS_NAMES), pretrained: bool = True) -> None:
        super().__init__()
        backbone = self._load_backbone(pretrained=pretrained)
        self.features = backbone.features
        self.avgpool = backbone.avgpool
        self.feature_dim = 576
        self.num_classes = num_classes

        fused_dim = self.feature_dim * 4  # [f1, f2, |f1 - f2|, f1 * f2] = 2304
        self.mlp = nn.Sequential(
            nn.Linear(fused_dim, 256),
            nn.ReLU(inplace=True),
            nn.Dropout(p=0.2),
            nn.Linear(256, 64),
            nn.ReLU(inplace=True),
        )
        self.score_head = nn.Linear(64, 1)
        self.class_head = nn.Linear(64, num_classes)

    @staticmethod
    def _load_backbone(pretrained: bool) -> nn.Module:
        if pretrained:
            try:
                return mobilenet_v3_small(weights=MobileNet_V3_Small_Weights.DEFAULT)
            except Exception as exc:  # pragma: no cover - offline fallback
                logger.warning("Could not load pretrained MobileNetV3-Small weights (%s); using random init.", exc)
        return mobilenet_v3_small(weights=None)

    def encode(self, x: torch.Tensor) -> torch.Tensor:
        feat = self.features(x)
        feat = self.avgpool(feat)
        feat = torch.flatten(feat, 1)
        return F.normalize(feat, p=2, dim=1)

    def forward(self, img_in: torch.Tensor, img_out: torch.Tensor) -> tuple[torch.Tensor, torch.Tensor]:
        f1 = self.encode(img_in)
        f2 = self.encode(img_out)
        fused = torch.cat([f1, f2, torch.abs(f1 - f2), f1 * f2], dim=1)
        hidden = self.mlp(fused)
        damage_score = torch.sigmoid(self.score_head(hidden)) * 100.0
        class_logits = self.class_head(hidden)
        return damage_score, class_logits
