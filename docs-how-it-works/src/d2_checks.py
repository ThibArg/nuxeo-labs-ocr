"""Diagram 2a: the checks of the operations and of the fulltext extraction, before and after the provider."""

from chain import chain, column_header
from common import PALETTE, Svg

W = 1100
COLS = ((14, "req"), (558, "ft"))
CW, NW, GAP = 528, 300, 50
PW = CW - 28 - NW - GAP


def column(svg, i, header, items, foot=()):
    x, kind = COLS[i]
    node_x = x + 14
    top = column_header(svg, node_x, 14, CW - 28, kind, *header) + 14
    _, bottom = chain(svg, node_x, top, NW, items, node_x + NW + GAP, PW, bg=PALETTE[kind][1])
    for j, line in enumerate(foot):
        svg.text(node_x, bottom + 22 + j * 15, line, "e", "start")
    return bottom + 22 + 15 * len(foot)


def build():
    svg = Svg("02a-checks-operations-and-fulltext", W, 0,
              "nuxeo-labs-ocr: checks of the operations and of the fulltext extraction")
    ops = [
        dict(kind="req", decision=True, title=["Input is a document:", "a file at the xpath?"],
             lines=["xpath: file:content by default", "a blob input skips this check"], down="yes",
             exit=dict(label="no", kind="err", lines=["400 Bad Request"])),
        dict(kind="req", decision=True, title=["A free place on this node?"],
             lines=["nuxeo.labs.ocr.sync.max.concurrent", "2 by default, 0 = no limit"], down="yes",
             exit=dict(label="no", kind="err", lines=["503, at once,", "no wait"])),
        dict(kind="req", title=["Time limit set"],
             lines=["time left in the transaction − 60 s", "(or the caller's limit, if lower)"],
             java=["OCRTimeLimits"]),
        dict(kind="req", decision=True, title=["Provider known?"],
             lines=["provider parameter, else", "nuxeo.labs.ocr.default.provider"], down="yes",
             exit=dict(label="no", kind="err", lines=["400 Bad Request"])),
        dict(kind="prov", title=["Provider: checks and OCR"], lines=["see diagrams 3 and 4"],
             java=["OCRService.ocr"],
             exit=dict(label="error", kind="err", lines=["400 or 413: refused", "500: OCR failed"])),
        dict(kind="req", decision=True, title=["ToSearchablePDF:", "all the pages done?"],
             lines=["the result is not truncated"], down="yes",
             exit=dict(label="no", kind="err", lines=["413: no PDF with", "missing pages"])),
        dict(kind="ok", title=["The response"],
             lines=["ExtractText: JSON or text, flagged", "truncated when pages were left out",
                    "ToSearchablePDF: the searchable PDF"]),
    ]
    h1 = column(svg, 0, ("OPERATIONS · IN THE REQUEST", ["OCR.ExtractText, OCR.ToSearchablePDF"],
                         ["In the request thread and its transaction"],
                         ["OCRExtractTextOp, OCRToSearchablePdfOp, OCROperationHelper"]),
                ops, ["The place on the node is released in all cases, also on an error."])

    fulltext = [
        dict(kind="ft", decision=True, title=["Fulltext option on?"], lines=["nuxeo.labs.ocr.fulltext.enabled"],
             down="yes", exit=dict(label="no", kind="skip", lines=["as the platform:", "pdf2text text,",
                                                                      "nothing for an image"])),
        dict(kind="ft", decision=True, title=["A PDF with a text layer?"],
             lines=["pdf2text gives ≥ pdf.min.chars (50)", "(an image never has one)"], down="no",
             exit=dict(label="yes", kind="ok", lines=["its pdf2text text", "is indexed, no OCR"])),
        dict(kind="ft", decision=True, title=["The placeholder of", "a Picture view?"],
             lines=["file name empty_picture.png,", "until the views are computed"], down="no",
             exit=dict(label="yes", kind="skip", lines=["no text,", "no OCR"])),
        dict(kind="ft", decision=True, title=["≥ 10 s left in the transaction?"],
             lines=["after the 60 s margin"], down="yes",
             exit=dict(label="no", kind="skip", lines=["WARN, indexed", "without OCR,", "not cached"])),
        dict(kind="ft", title=["Limits set"],
             lines=["pages: fulltext.max.pages (30)", "time: lowest of fulltext.max.duration",
                    "(120 s) and transaction left − 60 s"]),
        dict(kind="prov", title=["Provider: checks and OCR"], lines=["see diagrams 3 and 4"],
             java=["OCRService.ocr"],
             exit=dict(label="fails", kind="skip", lines=["WARN, indexed", "without OCR,", "not cached"])),
        dict(kind="ok", title=["Text indexed"],
             lines=["ecm:binarytext, the pages done only", "cached by file digest, unless",
                    "the time limit cut the OCR"]),
    ]
    h2 = column(svg, 1, ("FULLTEXT EXTRACTION · COMMON QUEUE", ["any2text → the ocrFulltext converter"],
                         ["In FulltextExtractorWork, inside its transaction"], ["OCRFulltextConverter"]),
                fulltext, ["Node stopping (interruption): rethrown, no empty text indexed.",
                           "PDF, PNG, JPEG, TIFF and BMP only: the other types never reach it."])

    svg.height = max(h1, h2) + 16
    for x, kind in COLS:
        svg.band(x, 4, CW, svg.height - 8, kind)
    return svg
