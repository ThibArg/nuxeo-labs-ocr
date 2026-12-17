"""Diagram 3: the checks of the Tesseract provider, in their order, before any page is converted."""

from chain import chain, column_header
from common import PALETTE, Svg

W = 930
X, NW, GAP, PW = 30, 470, 60, 340


def items():
    return [
        dict(sep=("NO COMMAND RUNS ON THE FILE YET", ""), kind="prov"),
        dict(kind="prov", decision=True, title=["Supported file type?"],
             lines=["mime type normalized (registry aliases),", "else the file extension:",
                    "PDF, PNG, JPEG, TIFF, BMP"], down="yes",
             exit=dict(label="no", kind="err", lines=["400: type not supported"])),
        dict(kind="prov", decision=True, title=["Content matches the type?"],
             lines=["first bytes of an image (a PDF is not checked):", "a text file named .png is refused"],
             java=["SIGNATURES"], down="yes",
             exit=dict(label="no", kind="err", lines=["400: not a valid image"])),
        dict(kind="prov", decision=True, title=["Languages valid and installed?"],
             lines=["codes joined with + (letters, digits, _),", "then checked against tesseract --list-langs"],
             java=["LANGUAGE_PATTERN"], down="yes",
             exit=dict(label="no", kind="err", lines=["400: invalid, or not installed"])),
        dict(kind="prov", decision=True, title=["dpi and psm in range?"],
             lines=["dpi 72 to 600, psm 0 to 13; a dpi passed by", "a caller ≤ tesseract.max.dpi (400)"],
             down="yes", exit=dict(label="no", kind="err", lines=["400: invalid parameter"])),
        dict(sep=("READS THE FILE, DECODES NO PIXEL", ""), kind="prov"),
        dict(kind="prov", title=["Count the pages"],
             lines=["PDF: pdfinfo · TIFF: magick identify", "PNG, JPEG, BMP: 1 page"],
             java=["ocr-pdfinfo, ocr-tiff-pages"],
             exit=dict(label="fails", kind="err", lines=["500: cannot read", "the page count"])),
        dict(kind="prov", title=["Pages to process"],
             lines=["lowest of the page count, tesseract.max.pages", "(200, 0 = all) and the caller's maxPages",
                    "(fulltext: 30)"]),
        dict(kind="prov", decision=True, title=["Searchable PDF, and pages left out?"],
             lines=["more pages than the pages to process"], down="no",
             exit=dict(label="yes", kind="err", lines=["413: no PDF with missing", "pages; no page OCRed"])),
        dict(kind="prov", decision=True, title=["A page over max.pixels?"],
             lines=["tesseract.max.pixels: 50,000,000 (0 = no limit)", "PDF: MediaBox at the dpi (pdfinfo -box)",
                    "images, TIFF pages: magick identify -ping,", "which also gives the EXIF orientation"],
             java=["checkPages"], down="no",
             exit=dict(label="yes", kind="err", lines=["413: page too large;", "nothing converted"])),
        dict(sep=("CONVERTS AND OCRS, CHUNK BY CHUNK", ""), kind="prov"),
        dict(kind="prov", title=["Chunk loop"], lines=["see diagram 4"], java=["ocrChunk"]),
    ]


def build():
    svg = Svg("03-provider-checks", W, 0, "nuxeo-labs-ocr: the checks of the Tesseract provider")
    top = column_header(svg, X, 16, W - 2 * X, "prov", "TESSERACT PROVIDER · SHARED BY ALL THE WAYS IN",
                        ["TesseractOCRProvider.ocr(blob, options)"],
                        ["A refusal is an exception with an HTTP status: the operations return it,",
                         "the automatic OCR and the fulltext extraction log a WARN and go on."]) + 6
    _, bottom = chain(svg, X, top, NW, items(), X + NW + GAP, PW, bg=PALETTE["prov"][1])
    foot = ["Properties without their nuxeo.labs.ocr. prefix, read from nuxeo.conf at each call.",
            "No page image is ever created or sent to Tesseract before all these checks pass."]
    for i, line in enumerate(foot):
        svg.text(X, bottom + 28 + i * 16, line, "e", "start")
    svg.height = bottom + 28 + 16 * len(foot) + 10
    svg.band(10, 6, W - 20, svg.height - 12, "prov")
    return svg
