# AGENTS.md - Nuxeo Labs OCR

Nuxeo LTS 2025 plugin: an OCR service with pluggable providers. The only provider shipped is Tesseract (the default), run as a command line installed in the Nuxeo Docker image.

Standard Nuxeo plugin conventions apply. Notes below are repo-specific only. User-facing usage docs live in `README.md` — don't duplicate them here, and keep the README in sync when a property, an operation or a behaviour changes.

`docs-how-it-works/` holds the diagrams of the OCR flow (ways in, checks, chunk loop, limits): SVG and PNG built by `src/build.py` (Python 3, `rsvg-convert`), a `README.md` for GitHub and an HTML page. Keep them in sync too: update the `src/d*.py` file when a way in, a check, a limit, an HTTP status or a default value changes, then run `python3 docs-how-it-works/src/build.py` and commit the regenerated files. The main README shows `png/01-ways-in.png`.

Parent: `org.nuxeo:nuxeo-parent:2025.24`. Target platform: `2025.16` (the package refuses older servers: the audit contribution needs the `routes` point of 2025.16). Project version: `2025.1.0-SNAPSHOT`. Nothing released yet. Existing code uses `@since 2025.1`; new public API uses the `@since` of the current `<version>` in the parent POM (not the parent's `2025.24`). After each release, bump this line to the new snapshot.

## Modules

- `nuxeo-labs-ocr-core` — the bundle.
- `nuxeo-labs-ocr-package` — Marketplace package wrapper.

Java package: `nuxeo.labs.ocr`. Core bundle SymbolicName: `nuxeo.labs.ocr.nuxeo-labs-ocr-core`. Test bundle: same with `.tests` suffix. These exact strings are the prefix of every `@Deploy` annotation — if you rename them, update every test.

## Architecture

| Component (`OSGI-INF/`) | Content |
| --- | --- |
| `ocr-core-types-contrib.xml` | Schema `ocr` (`schemas/ocr.xsd`) and facet `OCR` |
| `ocr-service.xml` | `OCRService` (`OCRServiceImpl`) and its extension points: `provider` (`OCRProviderDescriptor`) and `automatic` (`OCRAutomaticDescriptor`) |
| `ocr-tesseract-contrib.xml` | Registers `TesseractOCRProvider`, its eleven `CommandLineExecutor` commands and the `OMP_THREAD_LIMIT` environment |
| `ocr-operations-contrib.xml` | `OCR.ExtractText`, `OCR.ToSearchablePDF`, `OCR.GetInfo`, `OCR.ProcessDocuments` |
| `ocr-fulltext-contrib.xml` | `ocrFulltext` converter (`OCRFulltextConverter`) |
| `ocr-automatic-contrib.xml` | Default `automatic` contribution, `OCRAutomaticListener`, `OCRPictureViewsListener`, work queue `ocr` |
| `ocr-bulk-contrib.xml` | Bulk action `ocrDocuments` (`OCRBulkAction`) |
| `ocr-audit-contrib.xml` | Adds the `ocrDone` event to the `default` audit route, enabled by `nuxeo.labs.ocr.audit.enabled`. `OCRAuditComponent` adds it to the `eventTypes` vocabulary |
| `deployment-fragment.xml` | Appends the translations of `ocrDone` to the Web UI JSON files and to the server `messages*.properties` |

### The service is provider-agnostic — keep it that way

`OCRService`, `OCRProvider`, `OCROptions`, `OCRResult`, the operations, the converter and the automatic OCR (package `automatic`) must not know about Tesseract. The whole point of the design is that another OCR engine is added by contributing a new `OCRProvider`, with no change elsewhere.

- Anything engine-specific (dpi, page segmentation mode, ...) travels in `OCROptions.parameters()` / the `parameters` operation parameter, and is interpreted by the provider. Do not add engine-specific fields to `OCROptions` or parameters to the operations.
- The syntax of `languages` belongs to the provider (`eng+fra` is Tesseract's). The service passes it through untouched.
- `OCROptions.maxPages` and `timeLimit` are the provider-agnostic limits of a call; a provider applies the lower of `maxPages` and its own limit, honors `timeLimit` as best it can (Tesseract: checked between chunks, no chunk is started after it; the first chunk always runs) and sets `OCRResult.truncated`.
- One provider instance is shared by all threads: providers must be stateless or thread-safe.
- The default provider is the nuxeo.conf property `nuxeo.labs.ocr.default.provider` (default `tesseract`), read at each call.
- A provider that cannot be instantiated is logged and skipped; it must never prevent Nuxeo from starting.
- `OCRProvider.getVersion()` is optional (`null` by default, also when the version cannot be read): `OCR.GetInfo` then shows `OCRGetInfoOp.UNKNOWN_VERSION` (owner's choice). Tesseract reads the first `tesseract x.y.z` line of `ocr-tesseract-version` (`tesseract --version`, on stdout for 4.1.1 and 5.x).
- `OCRServiceImpl.stop()` (shutdown, hot reload) replaces the map, then calls `OCRProvider.close()` on each old provider (no-op by default). A failing `close()` is logged (WARN) and must never prevent the others nor Nuxeo from stopping: without the catch, it breaks the restart of the components.

### Tesseract provider

- **No Tesseract in the Marketplace package, by design.** A package is installed as the `nuxeo` user (uid 900) and cannot install system packages. Tesseract is installed by the user's Dockerfile (snippet in the README). Do not try to bundle binaries or JNI bindings (Tess4J, Bytedeco): running OCR inside the JVM was evaluated and rejected (a native crash takes Nuxeo down, no way to kill a runaway OCR).
- **Target is Tesseract 4.1.1**, the version packaged for Oracle Linux 9, the base of the Nuxeo 2025 image. Local dev machines usually have 5.x. Only use CLI features present in both. Output formats are selected with the trailing config names (`txt`, `pdf`), which work in both.
- Pipeline: count the pages (`ocr-pdfinfo` for a PDF, `ocr-tiff-pages` for a TIFF, 1 otherwise), then **one chunk of `chunk.pages` pages at a time**, up to `max.pages` (default 200, 0 = no limit), each in its own folder deleted after it: a PDF goes through `pdftoppm -f -l` and a TIFF through ImageMagick `magick` (`ocr-tiff-split`, frame range `[a-b]`), one image per page; a PNG, JPEG or BMP is used as is → a text file listing the images → one `tesseract` run. The texts are appended; the searchable PDFs of the chunks are merged with `ocr-pdfunite` (a single chunk is used as is). No Python, no other tool: only what the Nuxeo image has (poppler-utils, ImageMagick 7), plus Tesseract.
- Chunks bound the disk used by page images (RES-02 of the review). Do not go back to rasterizing the whole document at once.
- **No page image sent to Tesseract exceeds `nuxeo.labs.ocr.tesseract.max.pixels`** (50,000,000, 0 = no limit, read at each call, `Job.maxPixels`): memory and time of pdftoppm, magick and Tesseract grow with the pixels. `checkPages` runs once, before any page is converted, on the pages to process, and refuses the file (413) when a page is over the limit. Nothing is adapted or downscaled (owner's choice, simplified in December 2026). Keep it: never send an image whose size was not checked when the limit is on.
  - PDF: `ocr-pdfinfo-boxes` (`pdfinfo -box -f -l`) gives the **MediaBox**, the area pdftoppm renders (sides `ceil(pts * dpi / 72)`). Not the `size` line: it is the CropBox, which can be much smaller (`largePagePdfBlob` tests that trap).
  - Images and TIFF pages: `ocr-image-size` (`magick identify -ping`, no pixel decoded), always from frame 0: ImageMagick 7.1 fails to `-ping` a TIFF from another frame.
  - `ocr-tiff-split` has `-limit memory 256MiB -limit area 64MP`: above, ImageMagick caches the pixels on disk, in the chunk folder.
- **A JPEG with an EXIF orientation is turned upright before the OCR** (owner's choice, December 2026): Tesseract ignores the orientation and reads a phone photo taken sideways as garbage. `ocr-image-size` also prints `%[orientation]` (given by `-ping`, verified on ImageMagick 7.1.1 and 7.1.2); `checkPages` reads it for a JPEG even when `max.pixels` is 0, and anything but `TopLeft`/`Undefined` sets `Job.autoOrient`. The chunk then sends the output of `ocr-image-orient` (`magick jpeg:... -auto-orient`, same `-limit` options, PNG or JPEG for a searchable PDF) instead of the file. Other formats are not oriented, and an upright JPEG is still sent as is.
- **Other formats are not converted** (owner's choice, December 2026: a conversion of WebP, GIF, PSD... through ImageMagick was designed and dropped, see the README "Other formats"). Do not add any without asking: each format exposes an ImageMagick decoder to uploaded files, and the policy of the Nuxeo image blocks no coder (SVG, MVG, MSL, PS included).
- `OCRResult.truncated` is set when pages were left because `max.pages` or the time limit was reached. A failure of any chunk is thrown: no partial result (owner's choice, simplified in December 2026), never a PDF with missing pages. With a searchable PDF the provider fails early instead of truncating (413): before any page when `max.pages` is below the page count, and when the `timeLimit` is reached before the last chunk.
- A TIFF is split because Tesseract reads only the first page of a TIFF named in a list. `magick` gets `tiff:` before the input path, so that it reads nothing but a TIFF.
- pdftoppm and magick write PNG for text-only OCR and JPEG when a searchable PDF is requested (Tesseract embeds JPEG as is; PNG pages make a huge PDF). `-gray` was tried: pdftoppm still writes RGB PNG files, no gain.
- pdftoppm exits with an error when the page range is past the end: the page count comes first, the ranges never exceed it. `magick identify -format %n` prints the count once per frame: the first line is used.
- Commands go through `CommandLineExecutorService`, never `ProcessBuilder`: this gives the kill-on-timeout and lets an administrator override a command by XML. The variable part of the Tesseract arguments is one **list** parameter (`#{options}`), which the executor expands to several arguments, each passed as is (no shell).
- **The content of an image is checked against its type before any command runs** (`SIGNATURES`, the first bytes), and **Tesseract always reads a list file written by the provider**, never the caller's file. Tesseract reads a file it does not recognize as an image as a list of image paths: a text file declared as an image made it OCR any image of the server. Keep both protections and their tests (`testTextDeclaredAsImageIsRejected`, `testCallerFileIsNeverReadAsAList`).
- **Mime types are compared normalized**, with `OCRMimeTypes.normalize` (no parameters, lower case, then the alias of the Nuxeo mimetype registry: `image/pjpeg` gives `image/jpeg`): in `canOCR`, the provider (`resolveMimeType`), `OCRAutomaticConfiguration.acceptsMimeType` (both sides) and the PDF checks of the converter and the processor. The declared type is trusted this way, never sniffed, and the content check runs on the normalized type (`testContentOfAnAliasIsChecked`). Any new mime type comparison must normalize too.
- A `dpi` passed by a caller in `parameters` is capped by `nuxeo.labs.ocr.tesseract.max.dpi` (400, 400 Bad Request above); the nuxeo.conf `dpi` is not (72-600). Pixels, disk and time grow with the square of the dpi.
- **Languages are validated before any command runs** (`LANGUAGE_PATTERN`, then against `--list-langs`). The value comes from callers, ends up as a command argument and names a file: do not relax the pattern, and keep the test `testMalformedLanguagesAreRejected`.
- Configuration is read from nuxeo.conf with `Framework.getProperty` at each call (property names are the `PROP_` constants). Exceptions: `timeout` and `threads` are expanded in the XML when the component is loaded.
- `cleanText` cleans the text returned: Tesseract writes a form feed at the end of each page (not a valid XML character) and many empty lines, or lines of spaces, for the blank areas of a page (189 lines, 129 of them blank, for a 2-page bank statement). Form feeds and `\r\n` become `\n`, horizontal spaces at the end of a line (`\h`, no-break spaces included) are removed, empty lines in a row are reduced to one, then the text is stripped. Spaces at the start and inside a line are kept. The searchable PDF is not affected (its text layer comes from Tesseract). Results stored before this cleanup keep their empty lines until OCRed again with `force=true`.
- The work folder (`nxocr-*` under the Nuxeo temp folder) is always deleted, and each chunk folder (`chunk-N`) right after its chunk. The searchable PDF is moved out of the work folder first, to a temp file tracked by Nuxeo.

### Synchronous operations

`OCR.ExtractText` and `OCR.ToSearchablePDF` run the OCR in the request thread and transaction (RES-04 of the review).

- Both go through `OCROperationHelper.ocr`: a per-node `Semaphore` of `nuxeo.labs.ocr.sync.max.concurrent` permits (2, 0 = no limit, read at each call, replaced when the value changes), taken with `tryAcquire()` without waiting, else `NuxeoException` 503. Any new synchronous OCR operation must use it. The automatic OCR and `OCR.ProcessDocuments` do not: they run in the `ocr` work queue, bounded by its threads. The fulltext converter has no concurrency limit.
- `OCROperationHelper.ocr` sets `timeLimit = OCRTimeLimits.beforeTransactionTimeout()` (the lower of it and a time limit already in the options). `OCR.ExtractText` returns the text of the pages done, flagged `truncated`. `OCR.ToSearchablePDF` fails (413) on any `truncated` result, whatever the provider: a PDF with missing pages would not tell it. The contract is on `OCROptions.searchablePdf`.

### Fulltext converter

Nuxeo's fulltext extraction calls `any2text`, which picks **the last registered converter** from the blob's mime type to `text/plain`. `ocrFulltext` registers for `application/pdf` (replacing `pdf2text`) and for image types (which have no extractor by default).

- `pdf2text` is registered by **two** components: `org.nuxeo.ecm.core.convert.plugins` and `org.nuxeo.ecm.platform.convert.plugins` (`nuxeo-platform-convert`, always on a server). Registering a converter again merges the descriptors and puts it back last for its mime types, so `ocr-fulltext-contrib.xml` **requires both**. With only the first one, `pdf2text` won on a real server and PDFs were never OCRed.
- It is therefore **always in the path of PDF text extraction**, even when the feature is off. When `nuxeo.labs.ocr.fulltext.enabled` is not `true` it must behave exactly like the platform: delegate PDFs to `pdf2text`, return an empty text for images. Do not add any other behaviour to the disabled path.
- An OCR failure is logged and swallowed: it must never fail the indexing of a document. Except an interruption (thread interrupted, or `ExceptionUtils.hasInterruptedCause`): rethrown with the interrupt status set, so that an empty text is not indexed when the node stops.
- **The OCR runs in the transaction of `FulltextExtractorWork`**: it is bounded by `nuxeo.labs.ocr.fulltext.max.pages` (30) and the time limit min(`fulltext.max.duration` (120s), `OCRTimeLimits.beforeTransactionTimeout()`: TTL − 60s). Under 10 s left (`MIN_DURATION`), no OCR (WARN). Do not remove these bounds: a long scan would otherwise time out the transaction and lose the indexing (RES-01 of the review).
- No concurrency limit (owner's choice, simplified in December 2026): a limit without waiting left most scans of an import without OCR. Each OCR holds a thread of the `common` queue, bounded by the page and time limits.
- **Cache.** The extraction reads all the blobs of a document each time one changes. The conversion service only caches a `CachableBlobHolder` (`ConversionCacheEntry.persist`), by converter and digest, per node, until its GC or a restart. So the text of a complete OCR is returned in a `SimpleCachableBlobHolder`, and the unchanged blobs are not OCRed again. A skipped or failed OCR, the placeholder, and a result cut by the time limit (`isComplete`: truncated with fewer pages than `fulltext.max.pages`; a cut by the page limit is cached) go in a plain `SimpleBlobHolder`: not cached, OCRed again at the next extraction. Keep that split: a cached empty text would hide a scan until the cache drops it. The disabled path returns the holder of `pdf2text` (cached, as on the platform).
- **The placeholder of the Picture views is never OCRed** (`isPicturePlaceholder`): same file-name check as `OCRDocumentProcessor.getPictureViewCandidate` (`PictureViewsHelper.getEmptyPicturePath()`). Owner's choice: no other skip by name (the views are recognizable by name, but a user file could match); a configurable exclusion list may come later.
- Do **not** register other converters keyed on real mime type pairs (for example image → `application/pdf`): the last registered wins platform-wide, and every image-to-PDF conversion would then run an OCR. Expose new features as operations instead.

### Automatic OCR

Opt-in (`nuxeo.labs.ocr.automatic.enabled`, or a contribution to `automatic`). Flow: `OCRAutomaticListener` (synchronous) → `OCRWork` on the `ocr` queue → `OCRDocumentProcessor` → `ocr:results` + `ocrDone` event. Names shared between classes are in `OCRConstants`.

- **The listener is synchronous on purpose** (`documentCreated`, `beforeDocumentModification`): the dirty flag of a property is the only way to know a blob was replaced, and it is gone after the commit. Keep it cheap: no conversion, no OCR, no query. When the configuration is disabled it must return at once. Owner's choice (COR-01 of the review): the stale result is then kept when a file is replaced or removed while `enabled` is off, with `disableOCRListener`, or for a document or XPath no longer in the configuration. Documented in the README (Limits): ask before changing it.
- The listener **removes the stale result in the same save** when a blob is replaced or removed (and the facet with the last result). `removeResult` always writes the list: `removeFacet` does nothing for a facet declared on the type (Studio can do that to show `ocr:results`). Do not move this to the work: a text must never outlive its blob (when the listener runs: see the previous bullet).
- `OCRDocumentProcessor.process` works in three steps: find candidates in a transaction, **OCR outside any transaction**, store in a new one. Do not merge them: a command line run in a transaction is killed when the transaction is about to time out. `TestOCRDocumentProcessor` guards this step, the dropped result of a replaced blob and the failure that does not fail the work: each of its tests was verified to fail when its guard is removed.
- Before storing, the digest of the blob is compared with the one that was OCRed; the result is dropped if the blob changed meanwhile. The stored digest is also what makes `force=false` skip a blob already OCRed, checked twice: before the OCR (`findCandidates`) and before storing (a work that ended first stored it meanwhile: no second save, no second `ocrDone`).
- **The stored text is capped** at `nuxeo.labs.ocr.text.max.chars` (1,000,000, 0 = no limit, read at each store, `OCRDocumentProcessor.cut` never splits a surrogate pair). `ocr:results/*/truncated` is set when the text was cut or the provider returned `truncated`; the audit comment then ends with `, truncated`. Keep a cap: a MongoDB document cannot exceed 16 MB, and a failed save loses the whole OCR (RES-03 of the review).
- The result is stored with a **silent save** (`setSilentSave`: no version, no dublincore, no audit, no notification, and `disableOCRListener` so the plugin does not react to its own save). Any new save made by the plugin must use it.
- `ocr:results/*/text` has the `clob` type of `ocr.xsd` (`maxLength 999999999`, as the platform's `note.xsd`): a plain `xs:string` is `NVARCHAR2(2000)` on VCS Oracle and `NVARCHAR(4000)` on SQL Server, and the save of a result fails. Any new free-text field must use it too. VCS does not change the type of an existing column.
- **The audit entry is opt-in and comes from the `ocrDone` event**, never from the save: do not remove `DISABLE_AUDIT_LOGGER` from the silent save (it would log a `documentModified` by `system`). The audit reads that flag from the event context, which the `ocrDone` context does not carry. The comment of the entry is set on the event (`ctx.setComment`), cut to 1024 characters (comment column of the SQL audit backend).
- The audit contribution uses the `routes` extension point, which exists since Nuxeo 2025.16: this is the minimum server version of the plugin. Do not go back to the deprecated `event` point.
- An OCR failure is logged (WARN) and never fails the work. Except an interruption (node stopping): rethrown with the interrupt status set, so that the work is not marked done and runs again after the restart. Same check as the platform's `WorkComputation`.
- The `automatic` descriptor has a single id: a contribution **replaces** the previous one, lists are not merged. Empty lists mean defaults (PDF, `file:content`, all documents, views `OriginalJpeg` then `FullHD`). `doc-type` is an exact match. `doc-type` and `facet` are combined with OR (type listed, or any of the facets), in `OCRAutomaticConfiguration.accepts`, the single filter used by both listeners and the processor. A document that no longer matches (facet removed) is ignored: its result is not cleaned up, on purpose. No wildcard XPath.
- `OCRAutomaticConfiguration` is built once in `OCRServiceImpl.start()`. `enabled` only governs the listeners: `OCR.ProcessDocuments` uses the rest of the configuration even when it is off.
- The bulk action only **schedules one `OCRWork` per document**, so the `ocr` queue is the single concurrency cap. The bulk command is therefore completed when the works are scheduled, not when the OCRs are done.
- `OCRPdfTextHelper` holds the "this PDF already has text" check (`nuxeo.labs.ocr.pdf.min.chars`, `isTextLayer`), shared by the converter and the processor.

### Picture documents

Opt-in, off by default: `<pictures enabled>` in `automatic` (`nuxeo.labs.ocr.automatic.pictures.enabled`, read at startup). The main file (`PICTURE_XPATH`, `file:content`) of a document with the `Picture` facet is OCRed from one of its JPEG views instead of the file itself (a PSD, a RAW, a huge image).

- **Not at upload**: the views are placeholders then. `OCRAutomaticListener` still removes the stale result in the same save, but schedules nothing for it.
- `OCRPictureViewsListener` (synchronous, it only schedules an `OCRWork` after the commit) listens to `pictureViewsGenerationDone`. The platform fires it from its `recomputeViews` bulk action, in the transaction that saves the views, also when an administrator recomputes them, and **also when the views failed** (placeholders kept, or views holding a copy of the original when ImageMagick cannot convert it). It is not fired when the file is removed, nor when the computation throws.
- `OCRDocumentProcessor.getPictureViewCandidate` picks the first view of the list, by `title`, that is not the placeholder (name from `PictureViewsHelper.getEmptyPicturePath()`) and that the default provider can read (`canOCR`). The candidate keeps the XPath and the **digest of the main file**: the stale check, `force=false` and `ocrDone` work unchanged. `ocr:results/*/view` records the view.
- `mime-type` does not apply to it, `doc-type` and `facet` do. With the feature off, a Picture is handled as any other document.
- `DISABLE_OCR_LISTENER` on the upload save does not reach `pictureViewsGenerationDone` (fresh event context): the OCR of the views still runs. Documented in the README.
- `nuxeo-platform-imaging-core` is a `provided` dependency: it is always in the server.
- Fulltext option: Nuxeo extracts the text of a new Picture once, at creation, while the views hold the placeholder (skipped by the converter, see Fulltext converter). `RecomputeViewsAction` enables `DownloadBlobGuard` before saving the views ("Avoid triggering fulltext extractor on the generated views"): that save schedules a `FulltextExtractorWork` with `updateBinaryText=false`. So the views are only OCRed by a later binary extraction: `extractBinaryFulltext`, or a creation extraction that starts after the views are saved (busy `common` queue). The converter receives a blob only, no document nor XPath: it cannot tell a view from another image. Verified on a 2025.30 server (December 2026, DEBUG/TRACE logs): JPEG Picture, 1 OCR (the file); PSD Picture, no OCR and no text; with the `common` queue busy, 5 OCRs of the views. The README gives the repository exclusion `picture:views/*/content`, verified on a MongoDB server. `picture:views` alone does nothing: the exclusion paths must match the `/*/` paths of the dirty check and of `BlobsExtractor`.

### Audit event in Web UI

Web UI shows an audit event in three places, each translated differently:

- History tab and Administration > Audit: JSON key `eventType.<eventId>`. Activity panel of a document: JSON key `activity.<eventId>`. Web UI builds these keys: no other key can be used. Files: `web/nuxeo.war/ui/i18n/messages*.json`.
- "Performed actions" filter: the rows of the `eventTypes` vocabulary. `Directory.SuggestEntries` (`localize=true`) translates their labels with the **server** bundle, `nuxeo.war/WEB-INF/classes/messages*.properties`; a missing key shows as the key. Files: `OSGI-INF/l10n/messages_*.properties`. The label of the `ocrDone` row is the key `nuxeo.labs.audit.event.ocrDone`.

The `ocrDone` row:

- Added by `OCRAuditComponent.start()`, **only when `nuxeo.labs.ocr.audit.enabled` is true**, from `directories/nuxeo-labs-ocr-event-types.csv` (same columns as the platform's `event-types.csv`; a unique name, the server has a flat class path).
- With `DirectoryService.loadFromCSV(..., skip_duplicate)`: a row already there is kept (an administrator may have changed its label). Inside `ClusterService.runAtomically` (nodes starting together on a new database), a transaction and `doPrivileged`. Any error is logged, never thrown: it must not prevent Nuxeo from starting. No `eventTypes` directory: skipped at DEBUG (the directory service starts before, order 97 vs 1000).
- **Never contribute a `<dataFile>` to `eventTypes`**: a directory has a single data file, the merge of the descriptors replaces the platform's (51 rows lost on a new database), and the `legacy` policy only loads it when the table is created.
- Not removed when the property is set back to `false`: the audit entries stay too.

`deployment-fragment.xml`:

- `<require>all</require>` on purpose: Web UI copies `messages-fr.json` to `-fr-FR`/`-fr-CA`, and `nuxeo-platform-lang`/`-lang-ext` copy files over `messages.properties`, `messages_en`, `messages_fr`. Appending before them would be erased. Do not replace it with `<require>org.nuxeo.web.ui</require>` (that also logs an "Unknown bundle" error without Web UI).
- `<append>` merges two JSON files key by key (Jackson): an invalid JSON file breaks the deployment. `.properties` files are appended as text: ASCII only, other characters as `\u00e9` escapes.
- Only English and French. Web UI has no per-key fallback to English: in other languages it shows the key.
- Verified on a Nuxeo 2025.30 server (December 2026): the keys are appended to the 4 Web UI JSON files (`fr-FR`/`fr-CA` included) and to the 3 `.properties` files. The display in Web UI was not checked: the README says so.

## Testing

`mvn clean install` at the repo root runs everything. Single test: `mvn -pl nuxeo-labs-ocr-core test -Dtest=TestTesseractOCRProvider#testScannedPdf`.

| Class | Needs Tesseract? | Covers |
| --- | --- | --- |
| `TestOCRService` | No | Provider registry, default provider, disabling a provider; providers closed on a hot deploy, a failing `close()` does not prevent the others from being closed; `canOCR` normalizes the mime type |
| `TestOCROperations` | No | The three operations, against `MockOCRProvider`; time limit passed by both, a `truncated` searchable PDF refused (413); 503 when `sync.max.concurrent` is reached (`MockOCRProvider.started`/`release` hold an OCR), then the place is released; `OCR.GetInfo`, with the version of each provider and `UNKNOWN_VERSION` when it gives none (`MockOCRProvider.version`) |
| `TestOCRFulltextConverter` | No (needs `pdftotext` for the PDF cases) | Enabled/disabled paths, through `any2text`; `ocrFulltext` wins over the `pdf2text` of `nuxeo-platform-convert`; page and time limits, no OCR near the transaction timeout; text-layer threshold; an interruption is rethrown; complete OCRs cached, skipped, failed and time-cut ones not; the Picture placeholder not OCRed. Clears the conversion cache before and after each test (static map, shared by the tests of the JVM) |
| `TestTesseractOCRProvider` | Yes (and ImageMagick for the TIFF cases) | The real pipeline: image, PDF, multi-page TIFF, searchable PDF, languages, page and time limits, searchable PDF refused over `max.pages` (no page run) or failing on the time limit after the first chunk, `max.dpi`, chunks (order, merged PDF, failed chunk); `max.pixels`: a PDF page (MediaBox larger than its CropBox), an image and a TIFF page over the limit are refused (413) before any conversion (commands recorded by `recordingProvider`); content check and list file; mime type aliases (accepted, content still checked); a sideways phone photo turned upright (EXIF orientation 6 written by `OCRTestUtils.sidewaysPhotoBlob`, also without `max.pixels` and for a searchable PDF), an upright JPEG sent as is; the version (`testVersionParsing` gives the outputs of `tesseract --version`, runs without Tesseract); the cleanup of the text (`testTextCleanup`, runs without Tesseract); one end-to-end automatic OCR |
| `TestOCRDocumentProcessor` | No | `OCRDocumentProcessor.process` called directly, automatic OCR off, `MockOCRProvider.onOCR` acting during the OCR: the OCR runs outside any transaction, a blob replaced during the OCR gets no result, a failed OCR does not stop the other blobs, an interruption is rethrown, a result stored meanwhile is not stored again unless `force` |
| `TestOCRAutomatic` | No (needs `pdftotext` for the text PDF case) | Listener, work and processor, against `MockOCRProvider`: what is OCRed, what is not, silent save, replaced and removed blobs (also with the `OCR` facet on the type, `test-ocr-doctype-contrib.xml`), `ocrDone`, text cap and `truncated` flag |
| `TestOCRAutomaticConfiguration` | No | Disabled by default, contribution replacing the default one, document type and facet filters (OR), Picture defaults, normalized mime types |
| `TestOCRAutomaticPictures` | No | Picture documents, against `MockOCRProvider`: not OCRed at upload, view chosen after `pictureViewsGenerationDone` (OriginalJpeg, FullHD, configured), placeholders and unreadable views skipped, recompute, file replaced, existing Pictures, feature off |
| `TestOCRAutomaticProperty` | No | Enabling from the nuxeo.conf property alone |
| `TestOCRBulkAction` | No | `OCR.ProcessDocuments`: processing, `force`, administrators only |
| `TestOCRAudit` | No | Audit entry of `ocrDone` when the property is on (comment, `, truncated` suffix, `system` user), the save stays silent; `ocrDone` row added to `eventTypes`, platform rows kept, row re-added if removed, changed label kept |
| `TestOCRAuditDisabled` | No | No audit entry and no `eventTypes` row by default |
| `automatic.TestOCRTextCut` | No | Plain JUnit: the cut of the stored text keeps surrogate pairs whole (the test repository drops surrogates, so this cannot be tested through a document) |
| `TestOCRTranslations` | No | Plain JUnit on `target/classes`: JSON valid with the Web UI keys, EN/FR same keys, `.properties` ASCII, CSV labels translated, every `<append from>` of the fragment exists |

- Tests needing an external command use `Assume`: they are **skipped, not failed**, when the command is missing. When you touch the Tesseract provider, check the build output shows `Skipped: 0` — otherwise you have tested nothing.
- Test files (image of a text, scanned PDF, text PDF) are generated at run time by `OCRTestUtils`. Do not commit binary test files.
- `MockOCRProvider` returns a fixed text (flagged with the static `truncated`), records the last `OCROptions` and the last blob it received, whether a transaction was active (`lastInTransaction`) and counts its calls (`CALLS`); it accepts PDF, PNG and JPEG. `close()` sets the instance field `closed`, and throws when `closeFails` is set. Its `onOCR` hook runs inside `ocr()`: it can throw or change the document while the OCR is in progress. `getVersion()` returns the static `version` (`VERSION` by default, `null` for an unknown one). Reset the static hooks after use. It is deployed only via `@Deploy` of `test-mock-provider-contrib.xml`.
- Automatic OCR tests wait for the works with `TransactionalFeature.nextTransaction()`, never with a sleep. A test asserting that no OCR happened checks `MockOCRProvider.CALLS`, after a positive control.
- The `automatic` test contributions (`test-automatic-*.xml`) are deployed per class or per method with `@Deploy`; they are not in the test bundle manifest. A property expanded in XML at startup (`nuxeo.labs.ocr.automatic.enabled`) needs a **class-level** `@WithFrameworkProperty`.
- Properties are set per test with `@WithFrameworkProperty`. **Never override a class-level property at method level**: on restore, the harness checks `Properties.contains(key)`, which searches the values, so the property is removed and the next methods of the class run without it (a converter test ran the real Tesseract instead of the mock this way).
- Tests that do not deploy the audit log `nuxeo.labs.ocr.audit references missing [target=org.nuxeo.audit.service.AuditComponent;point=routes]` at startup: expected, the audit is always there on a server.
- Tests that do not deploy `nuxeo-platform-convert` log `nuxeo.labs.ocr.fulltext requires [service:org.nuxeo.ecm.platform.convert.plugins]` (pending): expected, `ocrFulltext` is then not registered. Only `TestOCRFulltextConverter` needs it.
- `TestOCRFulltextConverter` deploys `org.nuxeo.ecm.platform.convert:OSGI-INF/convert-service-contrib.xml` as a **single contribution**, not the whole bundle: the harness deploys bundles in `HashSet` order (not the order of the `@Deploy`), then the single contributions of bundles not deployed, after all of them. This reproduces the server order every time: the test fails without the `require`. Do not change it to `@Deploy("org.nuxeo.ecm.platform.convert")`, which passes by chance.
- The audit tests share `AbstractTestOCRAudit`. `AuditFeature` must be listed **before** `CoreFeature` (it refuses to start otherwise), and they call `nextTransaction()` twice: once for the OCR work, once for the audit of the event that work fires.
- `AbstractTestOCRAudit` deploys `test-vocabulary-template-contrib.xml`: it supplies `template-vocabulary` (from `org.nuxeo.ecm.default.config`, not deployed by the test features), without which `eventTypes` is not registered and the vocabulary tests would test nothing. `getEventType` checks the platform rows are there (positive control).
- `TestOCRAutomaticPictures` deploys only the Picture types (`picture-schemas-contrib.xml`, plus `faceted-tag-service-core-types.xml` for the `NXTag` facet it requires, test dependency `nuxeo-platform-tag`), not the imaging listeners: no ImageMagick needed. Each test sets the views itself (placeholders, then fake JPEG views) and fires `pictureViewsGenerationDone`, as the platform does. Two checks were verified to fail when their code is removed (skip at upload, placeholder check): keep them meaningful.
- Fulltext search on `ocr:results/*/text` is **not tested** by the unit tests: the test repository (H2) has fulltext search disabled. It was verified on a running server (MongoDB + OpenSearch default mapping, NXQL and `default_search`, word after the 256th character).
- What is not automated: the provider running inside a real Nuxeo container. After a change to the commands, build a Nuxeo image with the Dockerfile snippet of the README and run the same commands in it (Tesseract 4.1.1 there, not the 5.x of the dev machine).

## Build & release

- No CI: presales projects do not use GitHub Actions. Builds run locally — always run `mvn clean install` before committing code changes. Do not add a workflow without asking.
- Marketplace zip: `nuxeo-labs-ocr-package/target/nuxeo-labs-ocr-package-<version>.zip`.
- `production-state="testing"` and `supported="false"` in `package.xml` are intentional; don't flip them.
- `documents-and-tests/` is in `.gitignore` and must stay there: it holds internal notes, not project files.
- Release: run the `nuxeo-release-plugin` command (do not hand-edit versions in the three POMs).
