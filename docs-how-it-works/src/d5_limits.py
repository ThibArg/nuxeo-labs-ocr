"""Diagram 5: concurrency and limits of each way in, and what all of them share."""

from common import PALETTE, Svg

W = 1100
X0 = 15
COLS = [(["WAY IN"], 170), (["RUNS IN"], 200), (["AT THE SAME TIME,", "PER NODE"], 175),
        (["WHEN NO PLACE", "IS FREE"], 145), (["TIME LIMIT"], 205), (["PAGES"], 175)]
BORDER = "#d9dde3"

ROWS = [
    ("req", (["Operations"], ["ExtractText,", "ToSearchablePDF"]),
     ["the request thread,", "inside its transaction"],
     ["2: sync.max.concurrent", "(0 = no limit)"],
     ["503 at once,", "no wait"],
     ["transaction left − 60 s;", "searchable PDF: 413", "when it is reached"],
     ["tesseract.max.pages", "(200); searchable", "PDF: 413 above"]),
    ("bg", (["Automatic OCR,", "ProcessDocuments"], ["OCRWork"]),
     ["the ocr queue, the OCR", "outside any transaction"],
     ["2: automatic.threads", "(read at startup)"],
     ["the works wait", "in the queue"],
     ["none; each command is", "killed after", "tesseract.timeout (1800 s)"],
     ["tesseract.max.pages", "(200), then flagged", "truncated"]),
    ("ft", (["Fulltext", "extraction"], ["OCRFulltextConverter"]),
     ["the common queue, inside", "its transaction; a client", "@convert: in the request"],
     ["no limit of its own:", "the common threads (4),", "shared with other works"],
     ["the extraction waits", "in the common queue"],
     ["lowest of 120 s", "(fulltext.max.duration) and", "transaction left − 60 s;", "< 10 s left: no OCR"],
     ["fulltext.max.pages", "(30)"]),
    ("skip", (["Your Java code"], ["OCRService.ocr"]),
     ["the caller's thread"],
     ["no limit"],
     ["–"],
     ["only the one set in", "OCROptions.timeLimit"],
     ["OCROptions.maxPages", "and tesseract.max.pages"]),
]

CARDS = [
    ("One provider instance", ["shared by all the threads and ways in:", "a provider must be thread-safe"]),
    ("One thread per Tesseract process",
     ["tesseract.threads (1, read at startup):", "OMP_THREAD_LIMIT of each process"]),
    ("A time limit per command",
     ["tesseract.timeout (1800 s); in a transaction,", "cut to the time left, no start under 5 s"]),
    ("Disk", ["one chunk of page images at a time:", "tesseract.chunk.pages (10)"]),
    ("Memory and time of a page",
     ["no page over tesseract.max.pixels (50 M);", "a caller's dpi ≤ tesseract.max.dpi (400)"]),
    ("Stored text", ["automatic OCR and ProcessDocuments:", "≤ text.max.chars (1,000,000)"]),
]


def build():
    svg = Svg("05-concurrency-and-limits", W, 0, "nuxeo-labs-ocr: concurrency and limits")
    svg.text(X0, 24, "CONCURRENCY AND LIMITS · PER WAY IN", "l", "start", "#555")
    y = 40
    x = X0
    for labels, w in COLS:
        svg.lines(x + 12, y + 4, [(t, "l") for t in labels], "start", maxw=w - 14, colors={"l": "#888"})
        x += w
    y += 40
    for kind, (title, java), *cells in ROWS:
        strong, band, _ = PALETTE[kind]
        n = max(len(title) * 17 + len(java) * 14, *(15 * len(c) for c in cells))
        h = n + 22
        svg.rect(X0, y, sum(w for _, w in COLS), h, band, BORDER, 1, rx=6)
        svg.rect(X0, y, 6, h, strong, rx=2)
        x = X0
        bottom = svg.lines(x + 14, y + 8, [(t, "t") for t in title], "start", maxw=COLS[0][1] - 18)
        svg.lines(x + 14, bottom, [(t, "j") for t in java], "start", maxw=COLS[0][1] - 18)
        x += COLS[0][1]
        for (_, w), cell in zip(COLS[1:], cells):
            color = {"s": PALETTE["err"][0]} if cell[0].startswith("503") else None
            svg.lines(x + 12, y + 11, [(t, "s") for t in cell], "start", maxw=w - 16, colors=color)
            x += w
        y += h + 8

    # ==================== Shared by all ====================
    y += 14
    svg.text(X0, y + 14, "SHARED BY ALL THE WAYS IN · THE PROVIDER", "l", "start", "#555")
    y += 26
    cw = (sum(w for _, w in COLS) - 2 * 14) / 3
    prov = PALETTE["prov"][0]
    for i, (title, lines) in enumerate(CARDS):
        cx = X0 + (i % 3) * (cw + 14)
        cy = y + (i // 3) * 84
        svg.rect(cx, cy, cw, 72, "#ffffff", BORDER, 1, rx=8)
        svg.rect(cx, cy, cw, 5, prov, rx=2)
        bottom = svg.lines(cx + 14, cy + 12, [(title, "t")], "start", maxw=cw - 20, colors={"t": prov})
        svg.lines(cx + 14, bottom + 2, [(t, "s") for t in lines], "start", maxw=cw - 20)
    y += 2 * 84 + 8

    # ==================== Worst case ====================
    total = sum(w for _, w in COLS)
    err = PALETTE["err"]
    svg.rect(X0, y, total, 50, err[1], err[0], 1.2, rx=8)
    svg.lines(X0 + 16, y + 9, [("Worst case on one node: 2 (operations) + 2 (ocr queue) + 4 (common queue) "
                                "Tesseract processes at once,", "t"),
                               ("plus the conversions asked by clients and your own code. Size the CPUs and "
                                "the memory of the node for it.", "s")],
              "start", maxw=total - 30, colors={"t": err[0]})
    svg.height = y + 50 + 14
    return svg
