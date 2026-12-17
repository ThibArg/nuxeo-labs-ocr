"""Diagram 4: the chunk loop of the Tesseract provider, its time limit and its failures."""

from chain import column_header
from common import PALETTE, Svg

W, H = 1030, 1080
X, NW = 170, 380
CX = X + NW / 2
LOOP, LANE = 120, 1005
GREY, RED = "#777", PALETTE["err"][0]


def down(svg, a, b, label=None):
    svg.arrow([(CX, a.bottom), (CX, b.y)], GREY, label=label, at=(CX - 6, a.bottom + 13), anchor="end")


def build():
    svg = Svg("04-chunk-loop", W, H, "nuxeo-labs-ocr: the chunk loop of the Tesseract provider")
    column_header(svg, 30, 16, W - 60, "prov", "CHUNK LOOP · INSIDE THE PROVIDER", ["One chunk of pages at a time"],
                  ["The work folder never holds more than one chunk of page images: the disk used is bounded."])

    a = svg.box(X, 96, NW, "prov", ["N pages to process"],
                ["work folder nxocr-* created; chunks of", "tesseract.chunk.pages (10) pages"])
    b = svg.box(X, 188, NW, "prov", ["Pages left?"], decision=True, h=44)
    c = svg.box(X, 262, NW, "prov", ["Time limit reached?"],
                ["checked between chunks,", "never before the first one"], decision=True)
    down(svg, a, b)
    down(svg, b, c, "yes")

    # Time limit: a searchable PDF fails, a text stops where it is
    d = svg.box(620, c.cy - 22, 170, "prov", ["Searchable PDF?"], decision=True, h=44)
    svg.arrow([(c.right, c.cy), (d.x, c.cy)], GREY, label="yes", at=((c.right + d.x) / 2, c.cy - 5),
              anchor="middle")
    err = svg.pill(d.x, 352, d.w, "err", ["413: no PDF with", "missing pages"])
    svg.arrow([(d.cx, d.bottom), (d.cx, err.y)], RED, label="yes", at=(d.cx - 6, d.bottom + 14), anchor="end")
    stop = svg.pill(830, c.cy - 20, 150, "skip", ["stop: the text is", "flagged truncated"])
    svg.arrow([(d.right, c.cy), (stop.x, c.cy)], GREY, label="no", at=((d.right + stop.x) / 2, c.cy - 5),
              anchor="middle")

    # One chunk
    e = svg.box(X, 380, NW, "prov", ["Chunk folder chunk-N"], ["in the work folder"], fill="#ffffff")
    f = svg.box(X, 452, NW, "prov", ["Page images of the chunk"],
                ["PDF: pdftoppm -f -l, at the dpi", "TIFF: magick, frames [a-b]", "PNG, JPEG, BMP: the file as is",
                 "sideways JPEG: magick -auto-orient", "PNG for a text, JPEG for a searchable PDF"],
                ["ocr-pdftoppm, ocr-tiff-split, ocr-image-orient"], fill="#ffffff")
    g = svg.box(X, f.bottom + 24, NW, "prov", ["List file of the images"],
                ["Tesseract never reads the caller's file"], fill="#ffffff")
    h = svg.box(X, g.bottom + 24, NW, "prov", ["One tesseract run"],
                ["languages, psm; output txt (+ pdf)", "1 thread (tesseract.threads), killed after",
                 "tesseract.timeout (1800 s)"], ["ocr-tesseract"], fill="#ffffff")
    i = svg.box(X, h.bottom + 24, NW, "prov", ["Text appended, chunk PDF kept aside"],
                ["chunk folder deleted"], fill="#ffffff")
    svg.rect(X - 20, 350, NW + 40, i.bottom + 16 - 350, PALETTE["prov"][2], rx=10, dash="5 4",
             stroke=PALETTE["prov"][0], sw=1, layer=svg.back)
    svg.text(X - 8, 368, "ONE CHUNK", "l", "start", PALETTE["prov"][0], layer=svg.back)
    down(svg, c, e, "no")
    for top, bottom in ((e, f), (f, g), (g, h), (h, i)):
        down(svg, top, bottom)

    # A failed command fails the whole OCR
    fail = svg.pill(620, g.cy - 30, 340, "err", ["A command fails: the whole OCR fails,",
                                                  "no partial text, no partial PDF",
                                                  "(the work folder is still deleted)"])
    bend = 598
    svg.arrow([(f.right, f.cy), (bend, f.cy), (bend, fail.cy - 10), (fail.x, fail.cy - 10)], RED)
    svg.arrow([(h.right, h.cy), (bend, h.cy), (bend, fail.cy + 10), (fail.x, fail.cy + 10)], RED)

    # Next chunk
    svg.arrow([(i.x, i.cy), (LOOP, i.cy), (LOOP, b.cy), (b.x, b.cy)], GREY)
    svg.text(LOOP - 8, 470, "next", "e", "end")
    svg.text(LOOP - 8, 485, "chunk", "e", "end")

    # The end: no page left, or stopped by the time limit
    j = svg.box(X, i.bottom + 44, NW, "prov", ["Searchable PDF: chunk PDFs merged"],
                ["pdfunite; a single chunk used as is;", "nothing to merge for a text"], java=["ocr-pdfunite"])
    svg.arrow([(b.right, b.cy), (LANE, b.cy), (LANE, j.cy), (j.right, j.cy)], GREY, label="no",
              at=(b.right + 24, b.cy - 5), anchor="middle")
    svg.arrow([(stop.right, stop.cy), (LANE, stop.cy)], GREY, head=False)
    k = svg.box(X, j.bottom + 24, NW, "prov", ["Work folder deleted"], ["always, also when the OCR fails"])
    result = svg.box(X, k.bottom + 24, NW, "ok", ["The result"],
                     ["text: one empty line at most, no end spaces", "pageCount: the pages done",
                      "truncated: pages left (max.pages or time limit)"])
    down(svg, j, k)
    down(svg, k, result)
    svg.height = result.bottom + 24
    # The outer band goes behind everything, also behind the chunk frame
    svg.band(10, 6, W - 20, svg.height - 12, "prov")
    svg.back.insert(0, svg.back.pop())
    return svg
