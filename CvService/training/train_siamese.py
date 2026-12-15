from __future__ import annotations

import argparse
import inspect
import json
import sys
from pathlib import Path

SERVICE_ROOT = Path(__file__).resolve().parent.parent
if str(SERVICE_ROOT) not in sys.path:
    sys.path.insert(0, str(SERVICE_ROOT))

import torch
import torch.nn as nn
from torch.utils.data import DataLoader

from training.dataset_cutpaste import (
    CutPasteSiameseDataset,
    build_synthetic_base_images,
    load_base_images_from_dir,
)
from training.siamese_model import CLASS_NAMES, SiameseDamageNet


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Train SiameseDamageNet and export to ONNX (opset 17).")
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--data-dir", type=Path, help="Directory of real equipment images.")
    mode.add_argument(
        "--synthetic-bootstrap",
        action="store_true",
        help="Generate synthetic equipment images on neutral gray RGB(128,128,128) to bootstrap & verify.",
    )
    parser.add_argument("--pre-segment", action="store_true", help="Run ForegroundSegmenter on --data-dir images.")
    parser.add_argument("--num-samples", type=int, default=240, help="Number of synthetic base images (default: 240).")
    parser.add_argument("--epochs", type=int, default=5, help="Training epochs (default: 5).")
    parser.add_argument("--batch-size", type=int, default=16, help="Mini-batch size (default: 16).")
    parser.add_argument("--lr", type=float, default=1e-3, help="Learning rate (default: 1e-3).")
    parser.add_argument("--seed", type=int, default=42, help="Random seed.")
    parser.add_argument("--no-pretrained", action="store_true", help="Disable ImageNet pretrained weights.")
    parser.add_argument(
        "--output-dir",
        type=Path,
        default=SERVICE_ROOT / "models",
        help="Output directory for siamese_damage.onnx and model_meta.json.",
    )
    return parser.parse_args()


def export_to_onnx(model: SiameseDamageNet, onnx_path: Path) -> None:
    model_cpu = model.to("cpu").eval()
    dummy_in = torch.randn(1, 3, 224, 224, dtype=torch.float32)
    dummy_out = torch.randn(1, 3, 224, 224, dtype=torch.float32)

    export_kwargs: dict = {
        "input_names": ["img_in", "img_out"],
        "output_names": ["damage_score", "class_logits"],
        "dynamic_axes": {
            "img_in": {0: "batch"},
            "img_out": {0: "batch"},
            "damage_score": {0: "batch"},
            "class_logits": {0: "batch"},
        },
        "opset_version": 17,
        "do_constant_folding": True,
    }
    sig = inspect.signature(torch.onnx.export)
    if "dynamo" in sig.parameters:
        export_kwargs["dynamo"] = False

    torch.onnx.export(model_cpu, (dummy_in, dummy_out), str(onnx_path), **export_kwargs)


def main() -> None:
    args = parse_args()
    torch.manual_seed(args.seed)

    device = torch.device("cuda" if torch.cuda.is_available() else "cpu")
    print(f"[train_siamese] Using device: {device}")

    if args.synthetic_bootstrap:
        print(f"[train_siamese] Generating {args.num_samples} synthetic equipment images...")
        base_items = build_synthetic_base_images(num_samples=args.num_samples)
    else:
        print(f"[train_siamese] Loading images from {args.data_dir} (pre_segment={args.pre_segment})...")
        base_items = load_base_images_from_dir(args.data_dir, pre_segment=args.pre_segment)

    split_idx = max(1, int(len(base_items) * 0.8))
    train_items = base_items[:split_idx]
    val_items = base_items[split_idx:] if split_idx < len(base_items) else base_items[-max(1, len(base_items) // 5) :]

    train_ds = CutPasteSiameseDataset(train_items, pairs_per_image=4, seed=args.seed, deterministic=False)
    val_ds = CutPasteSiameseDataset(val_items, pairs_per_image=4, seed=args.seed + 999, deterministic=True)

    train_loader = DataLoader(train_ds, batch_size=args.batch_size, shuffle=True, num_workers=0)
    val_loader = DataLoader(val_ds, batch_size=args.batch_size, shuffle=False, num_workers=0)

    model = SiameseDamageNet(num_classes=len(CLASS_NAMES), pretrained=not args.no_pretrained).to(device)
    optimizer = torch.optim.AdamW(model.parameters(), lr=args.lr, weight_decay=1e-4)
    ce_loss_fn = nn.CrossEntropyLoss()
    l1_loss_fn = nn.SmoothL1Loss()

    val_acc = 0.0
    val_mae_score = 0.0

    for epoch in range(1, args.epochs + 1):
        model.train()
        running_loss = 0.0
        for img_in, img_out, labels, target_scores in train_loader:
            img_in = img_in.to(device)
            img_out = img_out.to(device)
            labels = labels.to(device)
            target_scores = target_scores.to(device)

            optimizer.zero_grad()
            pred_scores, class_logits = model(img_in, img_out)
            pred_norm = pred_scores.squeeze(-1) / 100.0
            loss = ce_loss_fn(class_logits, labels) + 2.0 * l1_loss_fn(pred_norm, target_scores)
            loss.backward()
            optimizer.step()
            running_loss += float(loss.item()) * img_in.size(0)

        train_loss = running_loss / max(1, len(train_ds))

        model.eval()
        correct = 0
        total = 0
        abs_err_sum = 0.0
        with torch.no_grad():
            for img_in, img_out, labels, target_scores in val_loader:
                img_in = img_in.to(device)
                img_out = img_out.to(device)
                labels = labels.to(device)
                target_scores_100 = target_scores.to(device) * 100.0

                pred_scores, class_logits = model(img_in, img_out)
                preds = class_logits.argmax(dim=1)
                correct += int((preds == labels).sum().item())
                total += int(labels.size(0))
                abs_err_sum += float(torch.abs(pred_scores.squeeze(-1) - target_scores_100).sum().item())

        val_acc = correct / max(1, total)
        val_mae_score = abs_err_sum / max(1, total)
        print(
            f"[train_siamese] Epoch {epoch}/{args.epochs} "
            f"train_loss={train_loss:.4f} val_acc={val_acc:.4f} val_mae_score={val_mae_score:.2f}"
        )

    args.output_dir.mkdir(parents=True, exist_ok=True)
    onnx_path = args.output_dir / "siamese_damage.onnx"
    meta_path = args.output_dir / "model_meta.json"

    export_to_onnx(model, onnx_path)
    onnx_size = onnx_path.stat().st_size

    meta = {
        "model_name": "cv-u2net-siamese-v1",
        "class_names": list(CLASS_NAMES),
        "val_acc": round(val_acc, 4),
        "val_mae_score": round(val_mae_score, 2),
        "device": str(device),
        "epochs": args.epochs,
        "onnx_size_bytes": onnx_size,
    }
    meta_path.write_text(json.dumps(meta, indent=2, ensure_ascii=False), encoding="utf-8")
    print(f"[train_siamese] Exported ONNX model to {onnx_path} ({onnx_size / (1024 * 1024):.2f} MB)")
    print(f"[train_siamese] Saved metadata to {meta_path}")


if __name__ == "__main__":
    main()
