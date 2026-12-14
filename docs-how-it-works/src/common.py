"""Shared helpers of the diagram generator: palette, text measure, boxes, pills, arrows, SVG output."""

import sys
from dataclasses import dataclass
from xml.sax.saxutils import escape

# kind -> (strong, band, tint). The colour tells where it runs, or what the outcome is.
PALETTE = {
    "req": ("#1565c0", "#eef4fb", "#d7e7f8"),   # in the caller's request / transaction
    "bg": ("#e65100", "#fff6ec", "#ffe3c4"),    # in the background, ocr queue
    "ft": ("#00838f", "#e9f6f7", "#c9eaed"),    # fulltext extraction, common queue
    "prov": ("#6a1b9a", "#f6eefa", "#e8d5f2"),  # the provider, shared by all
    "err": ("#c62828", "#fdecea", "#f9d3d0"),   # refused or failed
    "skip": ("#5f6368", "#f3f4f6", "#e4e6ea"),  # skipped, nothing happens
    "ok": ("#2e7d32", "#edf7ee", "#d3ecd5"),    # returned or stored
}

FONT = "Helvetica, Arial, sans-serif"
MONO = "Menlo, Consolas, monospace"

# class -> (font size, line gap, bold, mono)
STYLES = {
    "t": (13.5, 17, True, False),   # box title
    "s": (12, 15, False, False),    # box line
    "j": (10.5, 14, False, True),   # Java name, grey
    "p": (11.5, 14, True, False),   # pill text
    "l": (11, 14, True, False),     # caps label
    "e": (11, 14, False, False),    # edge label, italic
    "h": (15, 19, True, False),     # column header title
}

CSS = f"""
text{{font-family:{FONT};fill:#222}}
.t{{font-size:13.5px;font-weight:700}}
.s{{font-size:12px}}
.j{{font-size:10.5px;fill:#757575;font-family:{MONO}}}
.p{{font-size:11.5px;font-weight:700}}
.l{{font-size:11px;font-weight:700;letter-spacing:.5px}}
.e{{font-size:11px;font-style:italic;fill:#555}}
.h{{font-size:15px;font-weight:700}}
"""


def text_width(s, cls):
    """Rough width of a text, in px, for Helvetica (good enough to detect an overflow)."""
    size, _, bold, mono = STYLES[cls]
    if mono:
        return len(s) * 0.602 * size
    w = 0.0
    for ch in s:
        if ch in "il.,:;'|!":
            f = 0.25
        elif ch in "jtfrI()[]{} -/":
            f = 0.33
        elif ch in "mwMW":
            f = 0.86
        elif ch in "≤≥→−":
            f = 0.6
        elif ch.isupper():
            f = 0.70
        elif ch.isdigit():
            f = 0.556
        else:
            f = 0.54
        w += f
    if cls == "l":
        w += 0.04 * len(s)
    return w * size * (1.07 if bold else 1.0)


@dataclass
class Box:
    x: float
    y: float
    w: float
    h: float

    @property
    def cx(self):
        return self.x + self.w / 2

    @property
    def cy(self):
        return self.y + self.h / 2

    @property
    def right(self):
        return self.x + self.w

    @property
    def bottom(self):
        return self.y + self.h


def content_height(items):
    return 9 + sum(STYLES[cls][1] for _, cls in items) + 6


class Svg:
    def __init__(self, name, width, height, title):
        self.name, self.width, self.height, self.title = name, width, height, title
        self.back, self.parts, self.front = [], [], []
        self.markers = set()

    # ==================== Primitives ====================

    def rect(self, x, y, w, h, fill, stroke=None, sw=1.5, rx=8, dash=None, layer=None):
        s = f'<rect x="{x:.1f}" y="{y:.1f}" width="{w:.1f}" height="{h:.1f}" rx="{rx}" fill="{fill}"'
        if stroke:
            s += f' stroke="{stroke}" stroke-width="{sw}"'
        if dash:
            s += f' stroke-dasharray="{dash}"'
        (self.parts if layer is None else layer).append(s + "/>")

    def text(self, x, y, s, cls, anchor="middle", fill=None, maxw=None, layer=None):
        if maxw is not None and text_width(s, cls) > maxw:
            print(f"WARN {self.name}: '{s}' ({text_width(s, cls):.0f}px) > {maxw:.0f}px", file=sys.stderr)
        f = f' style="fill:{fill}"' if fill else ""
        (self.parts if layer is None else layer).append(
            f'<text x="{x:.1f}" y="{y:.1f}" class="{cls}" text-anchor="{anchor}"{f}>{escape(s)}</text>')

    def lines(self, x, top, items, anchor="middle", maxw=None, colors=None):
        """Writes the (text, class) items one under the other from top. Returns the bottom."""
        cursor = top
        for text, cls in items:
            size, gap, _, _ = STYLES[cls]
            fill = (colors or {}).get(cls)
            self.text(x, cursor + (gap - size) / 2 + size * 0.8, text, cls, anchor, fill, maxw)
            cursor += gap
        return cursor

    # ==================== Shapes ====================

    def band(self, x, y, w, h, kind, label=None, label_lines=()):
        strong, band, _ = PALETTE[kind]
        self.rect(x, y, w, h, band, rx=10, layer=self.back)
        if label:
            self.text(x + 14, y + 22, label, "l", "start", strong, layer=self.back)
        for i, line in enumerate(label_lines):
            self.text(x + 14, y + 38 + i * 15, line, "s", "start", "#555", layer=self.back)

    def box(self, x, y, w, kind, title=(), lines=(), java=(), h=None, decision=False, fill=None):
        """A step (filled) or a check (white, rounder). Height computed from the text when h is None."""
        strong, _, tint = PALETTE[kind]
        items = ([(t, "t") for t in title] + [(t, "s") for t in lines] + [(t, "j") for t in java])
        need = content_height(items)
        h = need if h is None else h
        bg = fill or ("#ffffff" if decision else tint)
        self.rect(x, y, w, h, bg, strong, 2 if decision else 1.5, 14 if decision else 6)
        self.lines(x + w / 2, y + (h - need) / 2 + 9, items, maxw=w - 14)
        return Box(x, y, w, h)

    def pill(self, x, y, w, kind, lines, h=None):
        strong, _, tint = PALETTE[kind]
        h = h or (12 + 14 * len(lines))
        self.rect(x, y, w, h, tint, strong, 1.2, min(h / 2, 14))
        self.lines(x + w / 2, y + (h - 14 * len(lines)) / 2, [(t, "p") for t in lines], maxw=w - 10,
                   colors={"p": strong})
        return Box(x, y, w, h)

    def arrow(self, points, color="#777", label=None, at=None, anchor="start", dash=None, head=True,
              label_bg=None):
        mid = "m" + color.lstrip("#")
        if head:
            self.markers.add((mid, color))
        d = "M" + " L".join(f"{x:.1f},{y:.1f}" for x, y in points)
        s = f'<path d="{d}" fill="none" stroke="{color}" stroke-width="1.6"'
        if dash:
            s += f' stroke-dasharray="{dash}"'
        if head:
            s += f' marker-end="url(#{mid})"'
        self.parts.append(s + "/>")
        if label:
            lx, ly = at
            if label_bg:
                w = text_width(label, "e") + 6
                x0 = lx - 3 if anchor == "start" else lx - w + 3 if anchor == "end" else lx - w / 2
                self.rect(x0, ly - 11, w, 15, label_bg, rx=3, layer=self.front)
            self.text(lx, ly, label, "e", anchor, layer=self.front)

    # ==================== Output ====================

    def render(self):
        defs = "".join(
            f'<marker id="{mid}" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" '
            f'orient="auto-start-reverse"><path d="M0,0 L10,5 L0,10 z" fill="{color}"/></marker>'
            for mid, color in sorted(self.markers))
        body = "\n".join(self.back + self.parts + self.front)
        return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {self.width} {self.height}" '
                f'width="{self.width}" height="{self.height}">\n<title>{escape(self.title)}</title>\n'
                f'<style>{CSS}</style>\n<defs>{defs}</defs>\n'
                f'<rect width="100%" height="100%" fill="#ffffff"/>\n{body}\n</svg>\n')
