"""Compare a CI screenshot with a FigCraft reference frame.

Pixel comparison is done on unmasked pixels: rectangles covering
photo/cover content (which the app renders as placeholders because no
image backend is in scope) are excluded from the pass/fail metrics but
still shown in the annotated diff image. Fonts and antialiasing differ
between FigCraft and the real renderers, so the tolerance is generous;
the per-region grid in the JSON report pinpoints where layout drifts.

Exit code is non-zero when the mean absolute difference or the share
of differing pixels exceeds the thresholds, unless
UI_COMPARE_REPORT_ONLY=1 (first calibration runs).
"""
import argparse
import json
import os
import sys

from PIL import Image, ImageChops, ImageDraw


def parse_mask(text):
    x1, y1, x2, y2 = (int(v) for v in text.split(","))
    return (x1, y1, x2, y2)


def mask_area(masks, width, height):
    # Masks are expected not to overlap; clamp to the image anyway.
    total = 0
    for x1, y1, x2, y2 in masks:
        x1, y1 = max(0, x1), max(0, y1)
        x2, y2 = min(width, x2), min(height, y2)
        if x2 > x1 and y2 > y1:
            total += (x2 - x1) * (y2 - y1)
    return total


def diff_stats(diff, unmasked_pixels, tolerance):
    hist = diff.histogram()
    total = unmasked_pixels * 3
    weighted = sum(i * hist[c * 256 + i] for c in range(3) for i in range(256))
    mean_abs = weighted / total if total else 0.0
    luma = diff.convert("L")
    lhist = luma.histogram()
    differing = sum(lhist[tolerance + 1:])
    pct = 100.0 * differing / unmasked_pixels if unmasked_pixels else 0.0
    return mean_abs, pct


def region_grid(diff, masks, cols, rows, tolerance):
    width, height = diff.size
    grid = []
    for r in range(rows):
        row = []
        for c in range(cols):
            box = (width * c // cols, height * r // rows,
                   width * (c + 1) // cols, height * (r + 1) // rows)
            cell = diff.crop(box)
            _, pct = diff_stats(cell, cell.width * cell.height, tolerance)
            row.append(round(pct, 2))
        grid.append(row)
    return grid


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--screenshot", required=True)
    parser.add_argument("--ref", required=True)
    parser.add_argument("--report", required=True)
    parser.add_argument("--diff", required=True)
    parser.add_argument("--mask", action="append", default=[],
                        help="x1,y1,x2,y2 in reference pixels, repeatable")
    parser.add_argument("--tolerance", type=int, default=24)
    args = parser.parse_args()

    masks = [parse_mask(m) for m in args.mask]
    ref = Image.open(args.ref).convert("RGB")
    shot = Image.open(args.screenshot).convert("RGB")
    resized = shot.size != ref.size
    if resized:
        shot = shot.resize(ref.size, Image.LANCZOS)

    diff = ImageChops.difference(ref, shot)
    for box in masks:
        diff.paste((0, 0, 0), box)
    unmasked = ref.width * ref.height - mask_area(masks, ref.width, ref.height)
    mean_abs, pct = diff_stats(diff, unmasked, args.tolerance)

    small_ref = ref.resize((72, 48), Image.BOX).convert("L")
    small_shot = shot.resize((72, 48), Image.BOX).convert("L")
    small_diff = ImageChops.difference(small_ref, small_shot)
    shist = small_diff.histogram()
    block_mean = sum(i * shist[i] for i in range(256)) / (72 * 48)

    annotated = ImageChops.difference(ref, shot).point(lambda v: min(255, v * 3))
    draw = ImageDraw.Draw(annotated)
    for x1, y1, x2, y2 in masks:
        draw.rectangle([x1, y1, x2 - 1, y2 - 1], outline=(0, 128, 255), width=3)
    annotated.save(args.diff)

    max_mean = float(os.environ.get("UI_COMPARE_MAX_MEAN", "20"))
    max_pct = float(os.environ.get("UI_COMPARE_MAX_PCT", "30"))
    report_only = os.environ.get("UI_COMPARE_REPORT_ONLY") == "1"
    passed = mean_abs <= max_mean and pct <= max_pct
    report = {
        "screenshot": args.screenshot,
        "reference": args.ref,
        "reference_size": list(ref.size),
        "screenshot_resized": resized,
        "method": "unmasked pixels; masks cover photo/cover content",
        "masks": [list(m) for m in masks],
        "tolerance": args.tolerance,
        "mean_abs_diff": round(mean_abs, 3),
        "pct_pixels_differing": round(pct, 3),
        "block_mean_abs_diff_72x48": round(block_mean, 3),
        "region_pct_differing_4x3": region_grid(diff, masks, 4, 3, args.tolerance),
        "thresholds": {"max_mean_abs_diff": max_mean, "max_pct_differing": max_pct},
        "report_only": report_only,
        "passed": passed,
    }
    with open(args.report, "w", encoding="utf-8") as fh:
        json.dump(report, fh, indent=2)
        fh.write("\n")
    print(json.dumps(report, indent=2))
    if not passed and not report_only:
        print("UI comparison FAILED (see report/diff artifacts)", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())