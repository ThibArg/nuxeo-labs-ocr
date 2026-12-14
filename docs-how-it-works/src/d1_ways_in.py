"""Diagram 1: the ways a file reaches the OCR, where each one runs, and where the text goes."""

from common import PALETTE, Svg

W, H = 1100, 576
C1, C2, C3, C4 = (24, 236), (300, 250), (592, 196), (830, 246)
GREY = "#777"


def row(svg, kind_in, kind_run, kind_out, y, h, way, run, out):
    a = svg.box(C1[0], y, C1[1], kind_in, *way, h=h)
    b = svg.box(C2[0], y, C2[1], kind_run, *run, h=h)
    c = svg.box(C4[0], y, C4[1], kind_out, *out, h=h)
    svg.arrow([(a.right, a.cy), (b.x, b.cy)], GREY)
    return b, c


def build():
    svg = Svg("01-ways-in", W, H, "nuxeo-labs-ocr: the ways a file reaches the OCR")
    for (x, _), label in zip((C1, C2, C3, C4), ("WAY IN", "RUNS IN", "OCR", "THE TEXT GOES TO")):
        svg.text(x, 24, label, "l", "start", "#888")

    # ==================== Request ====================
    svg.band(12, 40, W - 24, 132, "req", "IN THE REQUEST")
    run_a, out_a = row(
        svg, "req", "req", "ok", 70, 92,
        (["Operations"], ["OCR.ExtractText,", "OCR.ToSearchablePDF"], ["OCRExtractTextOp,", "OCRToSearchablePdfOp"]),
        (["Request thread"], ["and its transaction", "≤ 2 at a time, else 503", "time limit: transaction − 60 s"],
         ["OCROperationHelper.ocr"]),
        (["The response"], ["JSON or plain text,", "or the searchable PDF.", "Nothing is stored"], []))

    # ==================== Background ====================
    svg.band(12, 180, W - 24, 241, "bg", "IN THE BACKGROUND")
    ways = [
        (["File created or replaced"], ["automatic.enabled=true"], ["OCRAutomaticListener"]),
        (["Picture views computed"], ["automatic.pictures.enabled=true"], ["OCRPictureViewsListener"]),
        (["OCR.ProcessDocuments"], ["existing documents, admins"], ["OCRBulkAction"]),
    ]
    cy = 309.5
    run_b = svg.box(C2[0], cy - 61, C2[1], "bg", ["OCRWork, ocr queue"],
                    ["2 at a time per node,", "the others wait in the queue", "OCR outside any transaction",
                     "no time limit but the", "command one (1800 s)"], ["OCRDocumentProcessor"], h=122)
    out_b = svg.box(C4[0], cy - 46, C4[1], "ok", ["On the document"],
                    ["ocr:results/*/text", "facet OCR, silent save,", "then the ocrDone event",
                     "(+ audit entry, optional)"], h=92)
    bus = (C1[0] + C1[1] + C2[0]) / 2
    ys = []
    for i, way in enumerate(ways):
        box = svg.box(C1[0], 210 + i * 69, C1[1], "bg", *way, h=61)
        svg.arrow([(box.right, box.cy), (bus, box.cy)], GREY, head=False)
        ys.append(box.cy)
    svg.arrow([(bus, ys[0]), (bus, ys[-1])], GREY, head=False)
    svg.arrow([(bus, cy), (run_b.x, cy)], GREY)

    # ==================== Fulltext ====================
    svg.band(12, 429, W - 24, 135, "ft", "DURING THE FULLTEXT EXTRACTION")
    run_c, out_c = row(
        svg, "ft", "ft", "ok", 459, 92,
        (["Fulltext extraction"], ["fulltext.enabled=true:", "scanned PDFs and images"], ["OCRFulltextConverter"]),
        (["common queue, shared"], ["4 threads, no limit of its own", "≤ 30 pages, ≤ 120 s,", "in its transaction"],
         ["FulltextExtractorWork"]),
        (["The search index only"], ["ecm:binarytext, hidden:", "found by the search,", "but not readable"], []))

    # ==================== Provider ====================
    prov = svg.box(C3[0], 70, C3[1], "prov", ["The provider"],
                   ["Tesseract by default,", "one instance shared", "by all threads", "", "checks the file:",
                    "type, content, languages,", "dpi, pages, pixels", "", "then OCRs it by chunks", "of pages",
                    "(diagrams 3 and 4)"], ["OCRService.ocr", "TesseractOCRProvider"], h=481)
    for run, out in ((run_a, out_a), (run_b, out_b), (run_c, out_c)):
        svg.arrow([(run.right, run.cy), (prov.x, run.cy)], PALETTE["prov"][0])
        svg.arrow([(prov.right, out.cy), (out.x, out.cy)], PALETTE["ok"][0])
    return svg
