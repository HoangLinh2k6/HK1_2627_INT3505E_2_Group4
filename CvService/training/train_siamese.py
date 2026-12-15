from __future__ import annotations

import argparse
import copy
import inspect
import json
import random
import sys
import time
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
    parser = argparse.ArgumentParser(description="Train SiameseDamageNet and export best checkpoint to ONNX (opset 17).")
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--data-dir", type=Path, help="Directory of real equipment images.")
    mode.add_argument(
        "--synthetic-bootstrap",
        action="store_true",
        help="Generate synthetic equipment images on neutral gray RGB(128,128,128) to bootstrap & verify.",
    )
    parser.add_argument("--pre-segment", action="store_true", help="Run & cache ForegroundSegmenter on --data-dir images.")
    parser.add_argument("--cache-dir", type=Path, default=None, help="Cache dir for pre-segmented images.")
    parser.add_argument("--num-samples", type=int, default=240, help="Number of synthetic base images (default: 240).")
    parser.add_argument("--epochs", type=int, default=25, help="Training epochs (default: 25).")
    parser.add_argument("--batch-size", type=int, default=16, help="Mini-batch size (default: 16).")
    parser.add_argument("--backbone-lr", type=float, default=1e-4, help="Backbone learning rate (default: 1e-4).")
    parser.add_argument("--head-lr", type=float, default=1e-3, help="Head learning rate (default: 1e-3).")
    parser.add_argument("--seed", type=int, default=42, help="Random seed (default: 42).")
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
    t_start = time.perf_counter()

    random.seed(args.seed)
    torch.manual_seed(args.seed)
    if torch.cuda.is_available():
        torch.cuda.manual_seed_all(args.seed)

    device = torch.device("cuda" if torch.cuda.is_available() else "cpu")
    use_amp = device.type == "cuda"
    print(f"[train_siamese] Using device: {device} (amp={use_amp})", flush=True)

    dataset_source = "synthetic_bootstrap"
    num_raw_images = args.num_samples
    num_segmented_images = args.num_samples
    val_paths: list[str] = []

    if args.synthetic_bootstrap:
        print(f"[train_siamese] Generating {args.num_samples} synthetic equipment images...", flush=True)
        base_items = build_synthetic_base_images(num_samples=args.num_samples)
        indices = list(range(len(base_items)))
        random.Random(args.seed).shuffle(indices)
        split_idx = max(1, int(len(indices) * 0.85))
        train_items = [base_items[i] for i in indices[:split_idx]]
        val_items = [base_items[i] for i in indices[split_idx:]]
    else:
        dataset_source = "real_sports_equipment"
        print(f"[train_siamese] Loading images from {args.data_dir} (pre_segment={args.pre_segment})...", flush=True)
        loaded = load_base_images_from_dir(
            args.data_dir,
            pre_segment=args.pre_segment,
            cache_dir=args.cache_dir,
        )
        num_raw_images = loaded.num_raw_images
        num_segmented_images = loaded.num_segmented_images
        print(
            f"[train_siamese] Loaded raw={num_raw_images}, kept_segmented={num_segmented_images}, "
            f"dropped_fallback={loaded.num_dropped_fallback}",
            flush=True,
        )
        indices = list(range(len(loaded.items)))
        random.Random(args.seed).shuffle(indices)
        split_idx = max(1, int(len(indices) * 0.85))
        train_idx = indices[:split_idx]
        val_idx = indices[split_idx:] if split_idx < len(indices) else indices[-max(1, len(indices) // 6) :]

        train_items = [loaded.items[i] for i in train_idx]
        val_items = [loaded.items[i] for i in val_idx]
        val_paths = [str(loaded.paths[i]) for i in val_idx]

        # Save validation split paths for reproducible post-training verification
        val_split_file = args.data_dir.parent / "val_split.json"
        val_split_file.write_text(json.dumps(val_paths, indent=2), encoding="utf-8")

    print(
        f"[train_siamese] Base-image split (seed={args.seed}): train_images={len(train_items)}, val_images={len(val_items)}",
        flush=True,
    )

    train_ds = CutPasteSiameseDataset(train_items, pairs_per_image=4, seed=args.seed, deterministic=False)
    val_ds = CutPasteSiameseDataset(val_items, pairs_per_image=4, seed=args.seed + 999, deterministic=True)

    train_loader = DataLoader(
        train_ds,
        batch_size=args.batch_size,
        shuffle=True,
        num_workers=0,
        pin_memory=use_amp,
    )
    val_loader = DataLoader(
        val_ds,
        batch_size=args.batch_size,
        shuffle=False,
        num_workers=0,
        pin_memory=use_amp,
    )

    model = SiameseDamageNet(num_classes=len(CLASS_NAMES), pretrained=not args.no_pretrained).to(device)

    backbone_params = list(model.features.parameters()) + list(model.avgpool.parameters())
    head_params = (
        list(model.mlp.parameters())
        + list(model.score_head.parameters())
        + list(model.class_head.parameters())
    )
    optimizer = torch.optim.AdamW(
        [
            {"params": backbone_params, "lr": args.backbone_lr},
            {"params": head_params, "lr": args.head_lr},
        ],
        weight_decay=1e-4,
    )
    scheduler = torch.optim.lr_scheduler.CosineAnnealingLR(optimizer, T_max=max(1, args.epochs), eta_min=1e-6)
    scaler = torch.amp.GradScaler("cuda", enabled=use_amp)

    ce_loss_fn = nn.CrossEntropyLoss()
    l1_loss_fn = nn.SmoothL1Loss()

    best_val_loss = float("inf")
    best_epoch = 0
    best_val_acc = 0.0
    best_val_mae_score = 0.0
    best_state_dict: dict[str, torch.Tensor] | None = None

    for epoch in range(1, args.epochs + 1):
        model.train()
        running_loss = 0.0
        for img_in, img_out, labels, target_scores in train_loader:
            img_in = img_in.to(device, non_blocking=use_amp)
            img_out = img_out.to(device, non_blocking=use_amp)
            labels = labels.to(device, non_blocking=use_amp)
            target_scores = target_scores.to(device, non_blocking=use_amp)

            optimizer.zero_grad(set_to_none=True)
            with torch.amp.autocast(device_type=device.type, enabled=use_amp):
                pred_scores, class_logits = model(img_in, img_out)
                pred_norm = pred_scores.squeeze(-1) / 100.0
                loss = ce_loss_fn(class_logits, labels) + 2.0 * l1_loss_fn(pred_norm, target_scores)

            scaler.scale(loss).backward()
            scaler.step(optimizer)
            scaler.update()
            running_loss += float(loss.item()) * img_in.size(0)

        scheduler.step()
        train_loss = running_loss / max(1, len(train_ds))

        model.eval()
        val_loss_sum = 0.0
        correct = 0
        total = 0
        abs_err_sum = 0.0
        with torch.no_grad():
            for img_in, img_out, labels, target_scores in val_loader:
                img_in = img_in.to(device, non_blocking=use_amp)
                img_out = img_out.to(device, non_blocking=use_amp)
                labels = labels.to(device, non_blocking=use_amp)
                target_scores = target_scores.to(device, non_blocking=use_amp)

                with torch.amp.autocast(device_type=device.type, enabled=use_amp):
                    pred_scores, class_logits = model(img_in, img_out)
                    pred_norm = pred_scores.squeeze(-1) / 100.0
                    v_loss = ce_loss_fn(class_logits, labels) + 2.0 * l1_loss_fn(pred_norm, target_scores)

                val_loss_sum += float(v_loss.item()) * img_in.size(0)
                preds = class_logits.argmax(dim=1)
                correct += int((preds == labels).sum().item())
                total += int(labels.size(0))
                abs_err_sum += float(torch.abs(pred_scores.squeeze(-1) - target_scores * 100.0).sum().item())

        val_loss = val_loss_sum / max(1, total)
        val_acc = correct / max(1, total)
        val_mae_score = abs_err_sum / max(1, total)

        marker = ""
        if val_loss < best_val_loss:
            best_val_loss = val_loss
            best_epoch = epoch
            best_val_acc = val_acc
            best_val_mae_score = val_mae_score
            best_state_dict = copy.deepcopy(model.state_dict())
            marker = " *BEST*"

        print(
            f"[train_siamese] Epoch {epoch:02d}/{args.epochs} "
            f"train_loss={train_loss:.4f} val_loss={val_loss:.4f} "
            f"val_acc={val_acc:.4f} val_mae_score={val_mae_score:.2f}{marker}",
            flush=True,
        )

    if best_state_dict is not None:
        model.load_state_dict(best_state_dict)

    args.output_dir.mkdir(parents=True, exist_ok=True)
    onnx_path = args.output_dir / "siamese_damage.onnx"
    meta_path = args.output_dir / "model_meta.json"

    export_to_onnx(model, onnx_path)
    onnx_size = onnx_path.stat().st_size
    elapsed_sec = round(time.perf_counter() - t_start, 2)

    meta = {
        "model_name": "cv-u2net-siamese-v1",
        "dataset_source": dataset_source,
        "num_raw_images": num_raw_images,
        "num_segmented_images": num_segmented_images,
        "best_epoch": best_epoch,
        "epochs": args.epochs,
        "val_acc": round(best_val_acc, 4),
        "val_mae_score": round(best_val_mae_score, 2),
        "best_val_loss": round(best_val_loss, 4),
        "device": str(device),
        "classes": list(CLASS_NAMES),
        "class_names": list(CLASS_NAMES),
        "onnx_size_bytes": onnx_size,
        "train_time_seconds": elapsed_sec,
    }
    meta_path.write_text(json.dumps(meta, indent=2, ensure_ascii=False), encoding="utf-8")
    print(
        f"[train_siamese] Exported BEST checkpoint (epoch {best_epoch}) to {onnx_path} "
        f"({onnx_size / (1024 * 1024):.2f} MB) in {elapsed_sec:.1f}s",
        flush=True,
    )
    print(f"[train_siamese] Saved metadata to {meta_path}", flush=True)


if __name__ == "__main__":
    main()
