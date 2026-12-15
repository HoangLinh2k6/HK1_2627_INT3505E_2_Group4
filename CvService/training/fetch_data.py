from __future__ import annotations

import hashlib
import io
import sys
import time
from concurrent.futures import ThreadPoolExecutor, as_completed
from pathlib import Path

import requests
from ddgs import DDGS
from PIL import Image, ImageOps, UnidentifiedImageError

SERVICE_ROOT = Path(__file__).resolve().parent.parent
RAW_DIR = SERVICE_ROOT / "training" / "data" / "raw"

MIN_CLEAN_IMAGES = 1000
TARGET_CLEAN_IMAGES = 1350
MIN_SIDE_PX = 160
MAX_LONG_EDGE_PX = 800

BROWSER_HEADERS = {
    "User-Agent": (
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    ),
    "Accept": "image/avif,image/webp,image/apng,image/*,*/*;q=0.8",
}

WIKI_HEADERS = {
    "User-Agent": "Group4CourtBookingCvTrainer/1.0 (https://example.org; contact@example.org)",
}

PRIMARY_QUERIES: list[tuple[str, int]] = [
    ("badminton racket", 180),
    ("tennis racket", 180),
    ("pickleball paddle", 150),
    ("soccer ball", 180),
    ("basketball ball", 150),
    ("volleyball ball", 150),
    ("football cleats shoes", 180),
    ("goalkeeper gloves", 150),
    ("badminton shuttlecock tube", 120),
    ("sports training bib vest", 120),
]

FALLBACK_QUERIES: list[tuple[str, int]] = [
    ("sports sneaker", 150),
    ("table tennis paddle", 150),
    ("tennis ball", 150),
    ("badminton shoes", 150),
    ("futsal ball", 120),
    ("tennis grip overgrip", 120),
    ("yonex badminton racket", 120),
    ("victor badminton racket", 120),
    ("wilson tennis racket", 120),
    ("babolat tennis racket", 120),
    ("joola pickleball paddle", 120),
    ("selkirk pickleball paddle", 120),
    ("adidas soccer ball", 120),
    ("nike soccer ball", 120),
    ("spalding basketball", 120),
    ("molten basketball", 120),
    ("mikasa volleyball", 120),
    ("nike football cleats", 120),
    ("adidas soccer boots", 120),
    ("goalkeeper gloves latex", 120),
    ("feather shuttlecock tube", 120),
    ("soccer pinnies training vest", 120),
    ("indoor court shoes badminton", 120),
    ("squash racket", 120),
]


def _slugify(text: str) -> str:
    return "_".join(text.lower().strip().split())


def _search_ddgs_urls(query: str, max_results: int) -> list[tuple[str, str]]:
    """Return list of (primary_url, thumbnail_url) pairs from DuckDuckGo Images."""
    pairs: list[tuple[str, str]] = []
    try:
        with DDGS() as ddgs:
            results = ddgs.images(query, max_results=max_results)
            for item in results:
                img_url = str(item.get("image") or "").strip()
                thumb_url = str(item.get("thumbnail") or "").strip()
                if img_url or thumb_url:
                    pairs.append((img_url, thumb_url))
    except Exception as exc:
        print(f"[fetch_data] DDGS search error for '{query}': {exc}", flush=True)
    return pairs


def _search_wikimedia_urls(query: str, max_results: int = 80) -> list[tuple[str, str]]:
    """Query Wikimedia Commons API for real photos matching query."""
    pairs: list[tuple[str, str]] = []
    try:
        params = {
            "action": "query",
            "format": "json",
            "generator": "search",
            "gsrnamespace": 6,
            "gsrsearch": f"{query} filetype:bitmap",
            "gsrlimit": min(50, max_results),
            "prop": "imageinfo",
            "iiprop": "url|mime",
            "iiurlwidth": 800,
        }
        resp = requests.get(
            "https://commons.wikimedia.org/w/api.php",
            params=params,
            headers=WIKI_HEADERS,
            timeout=15,
        )
        if resp.status_code != 200:
            return pairs
        pages = resp.json().get("query", {}).get("pages", {})
        for page in pages.values():
            infos = page.get("imageinfo") or []
            if not infos:
                continue
            info = infos[0]
            mime = str(info.get("mime") or "").lower()
            if mime not in ("image/jpeg", "image/png", "image/webp"):
                continue
            thumb = str(info.get("thumburl") or "").strip()
            orig = str(info.get("url") or "").strip()
            if thumb or orig:
                pairs.append((thumb or orig, orig))
    except Exception as exc:
        print(f"[fetch_data] Wikimedia search error for '{query}': {exc}", flush=True)
    return pairs


def _download_bytes(url: str, timeout: float = 8.0) -> bytes | None:
    if not url or not url.startswith(("http://", "https://")):
        return None
    lower = url.lower().split("?", 1)[0]
    if lower.endswith((".svg", ".gif", ".ico")):
        return None
    try:
        headers = WIKI_HEADERS if "wikimedia.org" in url else BROWSER_HEADERS
        resp = requests.get(url, headers=headers, timeout=timeout, allow_redirects=True)
        if resp.status_code != 200:
            return None
        ctype = resp.headers.get("Content-Type", "").lower()
        if "svg" in ctype or "gif" in ctype or "html" in ctype:
            return None
        if len(resp.content) < 2048:
            return None
        return resp.content
    except Exception:
        return None


def _download_and_validate(url_pair: tuple[str, str]) -> tuple[bytes, str] | None:
    """Download image (falling back to thumbnail if primary fails), validate, resize <= 800px, return (jpeg_bytes, sha256)."""
    primary_url, thumb_url = url_pair
    raw_bytes = _download_bytes(primary_url)
    if raw_bytes is None and thumb_url and thumb_url != primary_url:
        raw_bytes = _download_bytes(thumb_url)
    if raw_bytes is None:
        return None

    try:
        with Image.open(io.BytesIO(raw_bytes)) as img:
            if getattr(img, "is_animated", False) and getattr(img, "n_frames", 1) > 1:
                return None
            if img.mode not in ("RGB", "RGBA"):
                return None

            img = ImageOps.exif_transpose(img)
            w, h = img.size
            if w < MIN_SIDE_PX or h < MIN_SIDE_PX:
                return None

            if img.mode == "RGBA":
                bg = Image.new("RGB", img.size, (255, 255, 255))
                bg.paste(img, mask=img.split()[3])
                rgb = bg
            else:
                rgb = img.convert("RGB")

            long_edge = max(w, h)
            if long_edge > MAX_LONG_EDGE_PX:
                scale = MAX_LONG_EDGE_PX / float(long_edge)
                new_size = (max(1, int(round(w * scale))), max(1, int(round(h * scale))))
                rgb = rgb.resize(new_size, Image.Resampling.LANCZOS)

            digest = hashlib.sha256(rgb.tobytes()).hexdigest()
            buf = io.BytesIO()
            rgb.save(buf, format="JPEG", quality=92, optimize=True)
            return buf.getvalue(), digest
    except (UnidentifiedImageError, OSError, ValueError, SyntaxError):
        return None


def main() -> None:
    RAW_DIR.mkdir(parents=True, exist_ok=True)

    # Preserve existing clean images if re-running, hashing them first for dedup
    seen_hashes: set[str] = set()
    existing_files = sorted(RAW_DIR.glob("*.jpg"))
    for ef in existing_files:
        try:
            with Image.open(ef) as img:
                seen_hashes.add(hashlib.sha256(img.convert("RGB").tobytes()).hexdigest())
        except Exception:
            ef.unlink(missing_ok=True)

    total_attempted = len(seen_hashes)
    total_clean = len(seen_hashes)
    print(f"[fetch_data] Starting with {total_clean} existing clean images in {RAW_DIR}", flush=True)

    def run_queries(queries: list[tuple[str, int]], stop_at: int | None = None) -> None:
        nonlocal total_attempted, total_clean
        for query, target_count in queries:
            if stop_at is not None and total_clean >= stop_at:
                break
            slug = _slugify(query)
            print(f"[fetch_data] Searching '{query}' (target={target_count})...", flush=True)

            # Collect candidate URLs from DDGS + Wikimedia Commons
            candidates = _search_ddgs_urls(query, max_results=int(target_count * 1.4))
            if len(candidates) < target_count:
                candidates.extend(_search_wikimedia_urls(query, max_results=50))

            # Deduplicate candidate primary URLs
            uniq_candidates: list[tuple[str, str]] = []
            seen_urls: set[str] = set()
            for p_url, t_url in candidates:
                key = p_url or t_url
                if key not in seen_urls:
                    seen_urls.add(key)
                    uniq_candidates.append((p_url, t_url))

            total_attempted += len(uniq_candidates)
            kept = 0
            existing_for_slug = len(list(RAW_DIR.glob(f"{slug}_*.jpg")))
            counter = existing_for_slug

            with ThreadPoolExecutor(max_workers=12) as pool:
                futures = [pool.submit(_download_and_validate, pair) for pair in uniq_candidates]
                for fut in as_completed(futures):
                    if kept >= target_count:
                        break
                    res = fut.result()
                    if res is None:
                        continue
                    jpeg_bytes, digest = res
                    if digest in seen_hashes:
                        continue
                    seen_hashes.add(digest)
                    counter += 1
                    kept += 1
                    total_clean += 1
                    (RAW_DIR / f"{slug}_{counter:04d}.jpg").write_bytes(jpeg_bytes)

            print(
                f"[fetch_data]   -> candidates={len(uniq_candidates)}, clean_kept={kept}, total_clean={total_clean}",
                flush=True,
            )
            time.sleep(1.0)

    run_queries(PRIMARY_QUERIES, stop_at=TARGET_CLEAN_IMAGES)

    if total_clean < MIN_CLEAN_IMAGES:
        print(
            f"[fetch_data] Below {MIN_CLEAN_IMAGES} clean images ({total_clean}); running fallback queries...",
            flush=True,
        )
        run_queries(FALLBACK_QUERIES, stop_at=MIN_CLEAN_IMAGES + 150)

    print(
        f"[fetch_data] DONE: candidates_attempted={total_attempted}, clean_saved={total_clean}, dir={RAW_DIR}",
        flush=True,
    )
    if total_clean < MIN_CLEAN_IMAGES:
        print(
            f"[fetch_data] WARNING: Only collected {total_clean} clean images (< {MIN_CLEAN_IMAGES}).",
            file=sys.stderr,
        )


if __name__ == "__main__":
    main()
