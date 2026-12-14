"""Vertical chains of checks and steps: each item goes under the previous one, its exit goes right to a pill."""

from common import PALETTE, Box

SEP_H = 36
NOTE_H = 20


def chain(svg, x, y, w, items, exit_x, exit_w, gap=18, bg="#ffffff"):
    """Lays out the items from top to bottom, at x and of width w, and links them with arrows.

    Item keys:
      sep=(left, right), kind: a separator line between steps, its label left and right of the arrow
      note: a short italic note, right of the arrow
      node: kind, title, lines, java, decision, fill, id, down (label of the arrow to the next node),
            exit=dict(label, kind, lines, arrow_kind) (a pill on the right), link=False (no arrow from above)
    Returns (boxes by id, bottom).
    """
    boxes, prev, pending = {}, None, None
    for item in items:
        if "sep" in item:
            strong = PALETTE[item.get("kind", "skip")][0]
            mid = y + 24
            svg.arrow([(x - 6, mid), (exit_x + exit_w + 2, mid)], strong, dash="3 4", head=False)
            left, right = item["sep"]
            if _w(left, "l") > w / 2 - 16:
                # Too long for the space left of the arrow: written right of it
                lx = x + w / 2 + 10
                svg.rect(lx - 3, mid - 8, _w(left, "l") + 8, 16, bg, rx=3, layer=svg.front)
                svg.text(lx, mid + 4, left, "l", "start", strong, layer=svg.front)
                y += SEP_H
                continue
            svg.rect(x - 8, mid - 8, _w(left, "l") + 10, 16, bg, rx=3, layer=svg.front)
            svg.text(x - 3, mid + 4, left, "l", "start", strong, layer=svg.front)
            if right:
                rx = x + w / 2 + 10
                svg.rect(rx - 3, mid - 8, _w(right, "e") + 8, 16, bg, rx=3, layer=svg.front)
                svg.text(rx, mid + 4, right, "e", "start", layer=svg.front)
            y += SEP_H
            continue
        if "note" in item:
            svg.text(x + w / 2 + 10, y + 14, item["note"], "e", "start", layer=svg.front)
            y += NOTE_H
            continue
        top = y + (gap if prev is not None else 0)
        box = svg.box(x, top, w, item["kind"], item.get("title", ()), item.get("lines", ()), item.get("java", ()),
                      h=item.get("h"), decision=item.get("decision", False), fill=item.get("fill"))
        if prev is not None and item.get("link", True):
            svg.arrow([(prev.cx, prev.bottom), (prev.cx, box.y)], "#777",
                      label=pending, at=(prev.cx - 6, prev.bottom + 13), anchor="end")
        bottom = box.bottom
        exit_ = item.get("exit")
        if exit_:
            lines = exit_["lines"]
            ph = 12 + 14 * len(lines)
            pill = svg.pill(exit_x, box.cy - ph / 2, exit_w, exit_["kind"], lines)
            color = PALETTE[exit_.get("arrow_kind", exit_["kind"])][0]
            svg.arrow([(box.right, box.cy), (pill.x, box.cy)], color,
                      label=exit_.get("label"), at=((box.right + pill.x) / 2, box.cy - 5), anchor="middle")
            bottom = max(bottom, pill.bottom)
            boxes[item.get("id", "") + ":exit"] = pill
        if "id" in item:
            boxes[item["id"]] = box
        prev, pending = box, item.get("down")
        y = bottom
    return boxes, y


def _w(s, cls):
    from common import text_width
    return text_width(s, cls)


def column_header(svg, x, y, w, kind, label, title, lines=(), java=()):
    """Header of a column: caps label, then a title and lines, left aligned. Returns the bottom."""
    strong = PALETTE[kind][0]
    svg.text(x, y + 13, label, "l", "start", strong)
    bottom = svg.lines(x, y + 20, [(t, "h") for t in title], anchor="start", maxw=w)
    bottom = svg.lines(x, bottom, [(t, "s") for t in lines], anchor="start", maxw=w)
    return svg.lines(x, bottom, [(t, "j") for t in java], anchor="start", maxw=w)


def elbow(svg, start, via_x, end, color="#777", label=None, at=None):
    """Arrow from start, horizontally to via_x, vertically to end's y, then horizontally to end."""
    (x0, y0), (x1, y1) = start, end
    svg.arrow([(x0, y0), (via_x, y0), (via_x, y1), (x1, y1)], color, label=label, at=at)


__all__ = ["chain", "column_header", "elbow", "Box"]
