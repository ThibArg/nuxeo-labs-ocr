"""Diagram 2b: the automatic OCR. The checks of the listener during the save, then the three steps of the work."""

from chain import chain, column_header
from common import PALETTE, Svg

W = 1100
COLS = ((14, "req"), (558, "bg"))
CW, NW, GAP = 528, 300, 50
PW = CW - 28 - NW - GAP
GREY = "#777"


def listener_items():
    return [
        dict(kind="req", decision=True, title=["Automatic OCR enabled?"],
             lines=["automatic.enabled, or an", "automatic contribution"], down="yes",
             exit=dict(label="no", kind="skip", lines=["nothing"])),
        dict(kind="req", decision=True, title=["A live document?"], lines=["not a proxy, not a version"],
             down="yes", exit=dict(label="no", kind="skip", lines=["ignored"])),
        dict(kind="req", decision=True, title=["Type or facet accepted?"],
             lines=["doc-type OR facet lists", "(both empty: all the documents)"], down="yes",
             exit=dict(label="no", kind="skip", lines=["ignored"])),
        dict(kind="req", decision=True, title=["disableOCRListener not set?"],
             lines=["context data of this save"], down="not set",
             exit=dict(label="set", kind="skip", lines=["skipped", "for this save"])),
        dict(note="for each configured xpath (file:content by default)"),
        dict(kind="req", decision=True, title=["The file was changed?"], lines=["always yes at creation"],
             down="yes", exit=dict(label="no", kind="skip", lines=["next xpath"])),
        dict(kind="req", title=["Previous result removed"],
             lines=["in the same save (not at creation):", "a text never outlives its file"]),
        dict(kind="req", decision=True, title=["Main file of a Picture?"],
             lines=["when Picture documents are handled"], down="no",
             exit=dict(label="yes", kind="bg", lines=["OCRed later,", "from a view (below)"])),
        dict(kind="req", decision=True, title=["Mime type accepted?"],
             lines=["mime-type list, PDF by default"], down="yes",
             exit=dict(label="no", kind="skip", lines=["not OCRed"])),
        dict(id="sched", kind="bg", title=["OCRWork scheduled"],
             lines=["after the commit, for the files", "accepted above"], java=["WorkManager.schedule"]),
        dict(sep=("OTHER WAYS IN", ""), kind="bg"),
        dict(id="pic", kind="bg", link=False, title=["Picture views computed"],
             lines=["pictureViewsGenerationDone, also when", "the views failed: enabled, pictures",
                    "enabled, live Picture, type or facet"], java=["OCRPictureViewsListener"]),
        dict(kind="req", decision=True, link=False, title=["OCR.ProcessDocuments:", "an administrator?"],
             java=["OCRProcessDocumentsOp"], down="yes",
             exit=dict(label="no", kind="err", lines=["403 Forbidden"])),
        dict(id="bulk", kind="bg", title=["One OCRWork per document"],
             lines=["of the query, all the configured", "xpaths, with the force option"],
             java=["OCRBulkAction"]),
    ]


def work_items():
    return [
        dict(id="start", kind="bg", title=["OCRWork starts"],
             lines=["when a thread of the ocr queue is free"], java=["OCRDocumentProcessor.process"]),
        dict(sep=("STEP 1", "in a transaction"), kind="bg"),
        dict(kind="bg", decision=True, title=["Document there, live,", "type or facet accepted?"],
             down="yes", exit=dict(label="no", kind="skip", lines=["nothing"])),
        dict(note="for each xpath: the given ones, else the configured ones"),
        dict(kind="bg", decision=True, title=["A file, of an accepted type?"],
             lines=["type not checked for the main", "file of a Picture"], down="yes",
             exit=dict(label="no", kind="skip", lines=["next file"])),
        dict(kind="bg", decision=True, title=["Already OCRed?"], lines=["same digest stored, and no force"],
             down="no", exit=dict(label="yes", kind="skip", lines=["skipped"])),
        dict(kind="bg", decision=True, title=["Picture: a usable view?"],
             lines=["first of OriginalJpeg, FullHD that", "is computed and readable"], down="yes",
             exit=dict(label="none", kind="skip", lines=["skipped"])),
        dict(kind="bg", decision=True, title=["A PDF with a text layer?"],
             lines=["pdf2text gives ≥ pdf.min.chars (50)"], down="no",
             exit=dict(label="yes", kind="skip", lines=["no OCR"])),
        dict(sep=("STEP 2", "outside any transaction"), kind="bg"),
        dict(kind="prov", title=["Provider: checks and OCR"],
             lines=["no time limit; max.pages (200)", "see diagrams 3 and 4"], java=["OCRService.ocr"],
             exit=dict(label="fails", kind="skip", lines=["WARN,", "next file"])),
        dict(sep=("STEP 3", "in a new transaction"), kind="bg"),
        dict(kind="bg", decision=True, title=["The file is unchanged?"],
             lines=["digest compared with the OCRed one"], down="yes",
             exit=dict(label="no", kind="skip", lines=["result", "dropped"])),
        dict(kind="bg", decision=True, title=["Not stored meanwhile?"],
             lines=["by another OCR (unless force)"], down="yes",
             exit=dict(label="stored", kind="skip", lines=["result", "dropped"])),
        dict(kind="bg", title=["Text capped"],
             lines=["text.max.chars (1,000,000), then", "flagged truncated"]),
        dict(kind="ok", title=["Silent save of ocr:results"],
             lines=["facet OCR; no version, no dc:modified,", "no audit, no notification"]),
        dict(kind="ok", title=["ocrDone event"],
             lines=["+ an audit entry when", "nuxeo.labs.ocr.audit.enabled"]),
    ]


def build():
    svg = Svg("02b-checks-automatic-ocr", W, 0, "nuxeo-labs-ocr: checks of the automatic OCR")
    (lx, lk), (rx, rk) = COLS
    top = column_header(svg, lx + 14, 14, CW - 28, lk, "AUTOMATIC OCR · DURING THE SAVE",
                        ["File created or replaced"],
                        ["documentCreated, beforeDocumentModification:", "a synchronous listener, kept cheap"],
                        ["OCRAutomaticListener"]) + 14
    left, h1 = chain(svg, lx + 14, top, NW, listener_items(), lx + 14 + NW + GAP, PW, bg=PALETTE[lk][1])
    top = column_header(svg, rx + 14, 14, CW - 28, rk, "OCR WORK · IN THE BACKGROUND", ["OCRWork, ocr queue"],
                        ["nuxeo.labs.ocr.automatic.threads (2) per node:", "the other works wait in the queue"],
                        []) + 14
    right, h2 = chain(svg, rx + 14, top, NW, work_items(), rx + 14 + NW + GAP, PW, bg=PALETTE[rk][1])
    foot = ["Node stopping (interruption): rethrown, the work runs again after the restart."]
    svg.text(rx + 14, h2 + 22, foot[0], "e", "start")

    # The three ways in join a bus between the columns, to the start of the work
    bus = (lx + CW + rx) / 2
    start = right["start"]
    for key in ("sched", "pic", "bulk"):
        box = left[key]
        svg.arrow([(box.right, box.cy), (bus, box.cy)], GREY, head=False)
    svg.arrow([(bus, left["bulk"].cy), (bus, start.cy), (start.x, start.cy)], GREY)

    svg.height = max(h1, h2 + 30) + 18
    for x, kind in COLS:
        svg.band(x, 4, CW, svg.height - 8, kind)
    return svg
