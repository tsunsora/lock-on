"""Regenerate the desktop heading face with fonttools 4.55.3. Not needed to build."""
from pathlib import Path

from fontTools.ttLib import TTFont

ASSETS = Path(__file__).resolve().parents[1] / "assets"


def align_baseline(glyph):
    # Quicksand's rounded bowls extend 10 units below the baseline. At UI
    # sizes that produces a few faint pixels on a line of their own. Only
    # lift shallow dips. Leave any stroke that descends further intact.
    start = 0
    for end in glyph.endPtsOfContours:
        points = glyph.coordinates[start:end + 1]
        anchor = next((i for i, (_, y) in enumerate(points) if y >= 0), None)
        if anchor is not None:
            dip = []
            for offset in range(1, len(points) + 1):
                i = (anchor + offset) % len(points)
                if points[i][1] < 0:
                    dip.append(i)
                elif dip:
                    if all(points[j][1] >= -10 for j in dip):
                        for j in dip:
                            glyph.coordinates[start + j] = (points[j][0], 0)
                    dip.clear()
        start = end + 1


def main():
    font = TTFont(ASSETS / "quicksand-bold.ttf", recalcTimestamp=False)
    for name in font.getGlyphOrder():
        glyph = font["glyf"][name]
        if glyph.numberOfContours > 0 and glyph.yMin < 0:
            align_baseline(glyph)

    # Use a distinct family for the modified face. Retain the original
    # copyright and SIL Open Font License records and all advance widths.
    names = {1: "Lock On UI", 3: "LockOnUI-Bold-1", 4: "Lock On UI Bold",
             6: "LockOnUI-Bold", 25: "LockOnUI"}
    for record in font["name"].names:
        if record.nameID in names:
            record.string = names[record.nameID].encode(record.getEncoding())
    font.save(ASSETS / "lock-on-ui-bold.ttf")


if __name__ == "__main__":
    main()
