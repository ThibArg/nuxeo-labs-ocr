# AGENTS.md - Nuxeo Labs OCR

Nuxeo LTS 2025 plugin: an OCR service with pluggable providers. The only provider shipped is Tesseract (the default), run as a command line installed in the Nuxeo Docker image.

Standard Nuxeo plugin conventions apply. Notes below are repo-specific only. User-facing usage docs live in `README.md` — don't duplicate them here, and keep the README in sync when a property, an operation or a behaviour changes.

Parent: `org.nuxeo:nuxeo-parent:2025.24`. Target platform: `2025.*`. Project version: `2025.1.0-SNAPSHOT`. Nothing released yet. Existing code uses `@since 2025.1`; new public API uses the `@since` of the current `<version>` in the parent POM (not the parent's `2025.24`). After each release, bump this line to the new snapshot.

## Modules

- `nuxeo-labs-ocr-core` — the bundle.
- `nuxeo-labs-ocr-package` — Marketplace package wrapper.

Java package: `nuxeo.labs.ocr`. Core bundle SymbolicName: `nuxeo.labs.ocr.nuxeo-labs-ocr-core`. Test bundle: same with `.tests` suffix. These exact strings are the prefix of every `@Deploy` annotation — if you rename them, update every test.

## Architecture

| Component (`OSGI-INF/`) | Content |
| --- | --- |
| `ocr-core-types-contrib.xml` | Schema `ocr` (`schemas/ocr.xsd`) and facet `OCR` |
| `ocr-service.xml` | `OCRService` (`OCRServiceImpl`) and its extension points: `provider` (`OCRProviderDescriptor`) and `automatic` (`OCRAutomaticDescriptor`) |
| `ocr-tesseract-contrib.xml` | Registers `TesseractOCRProvider`, its three `CommandLineExecutor` commands and the `OMP_THREAD_LIMIT` environment |
| `ocr-operations-contrib.xml` | `OCR.ExtractText`, `OCR.ToSearchablePDF`, `OCR.GetInfo`, `OCR.ProcessDocuments` |
| `ocr-fulltext-contrib.xml` | `ocrFulltext` converter (`OCRFulltextConverter`) |
| `ocr-automatic-contrib.xml` | Default `automatic` contribution, `OCRAutomaticListener`, work queue `ocr` |
| `ocr-bulk-contrib.xml` | Bulk action `ocrDocuments` (`OCRBulkAction`) |
| `ocr-audit-contrib.xml` | Adds the `ocrDone` event to the `default` audit route, enabled by `nuxeo.labs.ocr.audit.enabled` |

### The service is provider-agnostic — keep it that way

`OCRService`, `OCRProvider`, `OCROptions`, `OCRResult`, the operations, the converter and the automatic OCR (package `automatic`) must not know about Tesseract. The whole point of the design is that another OCR engine is added by contributing a new `OCRProvider`, with no change elsewhere.

- Anything engine-specific (dpi, page segmentation mode, ...) travels in `OCROptions.parameters()` / the `parameters` operation parameter, and is interpreted by the provider. Do not add engine-specific fields to `OCROptions` or parameters to the operations.
- The syntax of `languages` belongs to the provider (`eng+fra` is Tesseract's). The service passes it through untouched.
- One provider instance is shared by all threads: providers must be stateless or thread-safe.
- The default provider is the nuxeo.conf property `nuxeo.labs.ocr.default.provider` (default `tesseract`), read at each call.
- A provider that cannot be instantiated is logged and skipped; it must never prevent Nuxeo from starting.

### Tesseract provider

- **No Tesseract in the Marketplace package, by design.** A package is installed as the `nuxeo` user (uid 900) and cannot install system packages. Tesseract is installed by the user's Dockerfile (snippet in the README). Do not try to bundle binaries or JNI bindings (Tess4J, Bytedeco): running OCR inside the JVM was evaluated and rejected (a native crash takes Nuxeo down, no way to kill a runaway OCR).
- **Target is Tesseract 4.1.1**, the version packaged for Oracle Linux 9, the base of the Nuxeo 2025 image. Local dev machines usually have 5.x. Only use CLI features present in both. Output formats are selected with the trailing config names (`txt`, `pdf`), which work in both.
- Pipeline for a PDF: `pdftoppm` (one image per page) → a text file listing the images → one `tesseract` run. No Python, no other tool: only what the Nuxeo image has, plus Tesseract.
- pdftoppm writes PNG for text-only OCR and JPEG when a searchable PDF is requested (Tesseract embeds JPEG as is; PNG pages make a huge PDF). `-l 0` means "up to the last page": that is how `max.pages=0` means no limit.
- Commands go through `CommandLineExecutorService`, never `ProcessBuilder`: this gives the kill-on-timeout and lets an administrator override a command by XML. The variable part of the Tesseract arguments is one **list** parameter (`#{options}`), which the executor expands to several arguments, each passed as is (no shell).
- **Languages are validated before any command runs** (`LANGUAGE_PATTERN`, then against `--list-langs`). The value comes from callers, ends up as a command argument and names a file: do not relax the pattern, and keep the test `testMalformedLanguagesAreRejected`.
- Configuration is read from nuxeo.conf with `Framework.getProperty` at each call (property names are the `PROP_` constants). Exceptions: `timeout` and `threads` are expanded in the XML when the component is loaded.
- Tesseract separates pages with a form feed; it is replaced by a line break because a form feed is not a valid XML character.
- The work folder (`nxocr-*` under the Nuxeo temp folder) is always deleted. The searchable PDF is moved out of it first, to a temp file tracked by Nuxeo.

### Fulltext converter

Nuxeo's fulltext extraction calls `any2text`, which picks **the last registered converter** from the blob's mime type to `text/plain`. `ocrFulltext` registers for `application/pdf` (replacing `pdf2text`, hence the `<require>org.nuxeo.ecm.core.convert.plugins</require>`) and for image types (which have no extractor by default).

- It is therefore **always in the path of PDF text extraction**, even when the feature is off. When `nuxeo.labs.ocr.fulltext.enabled` is not `true` it must behave exactly like the platform: delegate PDFs to `pdf2text`, return an empty text for images. Do not add any other behaviour to the disabled path.
- An OCR failure is logged and swallowed: it must never fail the indexing of a document.
- Do **not** register other converters keyed on real mime type pairs (for example image → `application/pdf`): the last registered wins platform-wide, and every image-to-PDF conversion would then run an OCR. Expose new features as operations instead.

### Automatic OCR

Opt-in (`nuxeo.labs.ocr.automatic.enabled`, or a contribution to `automatic`). Flow: `OCRAutomaticListener` (synchronous) → `OCRWork` on the `ocr` queue → `OCRDocumentProcessor` → `ocr:results` + `ocrDone` event. Names shared between classes are in `OCRConstants`.

- **The listener is synchronous on purpose** (`documentCreated`, `beforeDocumentModification`): the dirty flag of a property is the only way to know a blob was replaced, and it is gone after the commit. Keep it cheap: no conversion, no OCR, no query. When the configuration is disabled it must return at once.
- The listener **removes the stale result in the same save** when a blob is replaced or removed (and the facet with the last result). Do not move this to the work: a text must never outlive its blob.
- `OCRDocumentProcessor.process` works in three steps: find candidates in a transaction, **OCR outside any transaction**, store in a new one. Do not merge them: a command line run in a transaction is killed when the transaction is about to time out.
- Before storing, the digest of the blob is compared with the one that was OCRed; the result is dropped if the blob changed meanwhile. The stored digest is also what makes `force=false` skip a blob already OCRed.
- The result is stored with a **silent save** (`setSilentSave`: no version, no dublincore, no audit, no notification, and `disableOCRListener` so the plugin does not react to its own save). Any new save made by the plugin must use it.
- **The audit entry is opt-in and comes from the `ocrDone` event**, never from the save: do not remove `DISABLE_AUDIT_LOGGER` from the silent save (it would log a `documentModified` by `system`). The audit reads that flag from the event context, which the `ocrDone` context does not carry. The comment of the entry is set on the event (`ctx.setComment`), cut to 1024 characters (comment column of the SQL audit backend).
- The audit contribution uses the `routes` extension point, which exists since Nuxeo 2025.16: this is the minimum server version of the plugin. Do not go back to the deprecated `event` point.
- An OCR failure is logged (WARN) and never fails the work.
- The `automatic` descriptor has a single id: a contribution **replaces** the previous one, lists are not merged. Empty lists mean defaults (PDF, `file:content`, all types). `doc-type` is an exact match. No wildcard XPath.
- `OCRAutomaticConfiguration` is built once in `OCRServiceImpl.start()`. `enabled` only governs the listener: `OCR.ProcessDocuments` uses the rest of the configuration even when it is off.
- The bulk action only **schedules one `OCRWork` per document**, so the `ocr` queue is the single concurrency cap. The bulk command is therefore completed when the works are scheduled, not when the OCRs are done.
- `OCRPdfTextHelper` holds the "this PDF already has text" check (`nuxeo.labs.ocr.pdf.min.chars`), shared by the converter and the processor.

## Testing

`mvn clean install` at the repo root runs everything. Single test: `mvn -pl nuxeo-labs-ocr-core test -Dtest=TestTesseractOCRProvider#testScannedPdf`.

| Class | Needs Tesseract? | Covers |
| --- | --- | --- |
| `TestOCRService` | No | Provider registry, default provider, disabling a provider |
| `TestOCROperations` | No | The three operations, against `MockOCRProvider` |
| `TestOCRFulltextConverter` | No (needs `pdftotext` for the PDF cases) | Enabled/disabled paths, through `any2text` |
| `TestTesseractOCRProvider` | Yes | The real pipeline: image, PDF, searchable PDF, languages, limits; one end-to-end automatic OCR |
| `TestOCRAutomatic` | No (needs `pdftotext` for the text PDF case) | Listener, work and processor, against `MockOCRProvider`: what is OCRed, what is not, silent save, replaced and removed blobs, `ocrDone` |
| `TestOCRAutomaticConfiguration` | No | Disabled by default, contribution replacing the default one, document type filter |
| `TestOCRAutomaticProperty` | No | Enabling from the nuxeo.conf property alone |
| `TestOCRBulkAction` | No | `OCR.ProcessDocuments`: processing, `force`, administrators only |
| `TestOCRAudit` | No | Audit entry of `ocrDone` when the property is on (comment, `system` user), the save stays silent |
| `TestOCRAuditDisabled` | No | No audit entry by default |

- Tests needing an external command use `Assume`: they are **skipped, not failed**, when the command is missing. When you touch the Tesseract provider, check the build output shows `Skipped: 0` — otherwise you have tested nothing.
- Test files (image of a text, scanned PDF, text PDF) are generated at run time by `OCRTestUtils`. Do not commit binary test files.
- `MockOCRProvider` returns a fixed text, records the last `OCROptions` it received and counts its calls (`CALLS`); it is deployed only via `@Deploy` of `test-mock-provider-contrib.xml`.
- Automatic OCR tests wait for the works with `TransactionalFeature.nextTransaction()`, never with a sleep. A test asserting that no OCR happened checks `MockOCRProvider.CALLS`, after a positive control.
- The `automatic` test contributions (`test-automatic-*.xml`) are deployed per class or per method with `@Deploy`; they are not in the test bundle manifest. A property expanded in XML at startup (`nuxeo.labs.ocr.automatic.enabled`) needs a **class-level** `@WithFrameworkProperty`.
- Properties are set per test with `@WithFrameworkProperty`.
- Tests that do not deploy the audit log `nuxeo.labs.ocr.audit references missing [target=org.nuxeo.audit.service.AuditComponent;point=routes]` at startup: expected, the audit is always there on a server.
- The audit tests share `AbstractTestOCRAudit`. `AuditFeature` must be listed **before** `CoreFeature` (it refuses to start otherwise), and they call `nextTransaction()` twice: once for the OCR work, once for the audit of the event that work fires.
- Fulltext search on `ocr:results/*/text` is **not tested**: the test repository (H2) has fulltext search disabled. Never verified on a running server either; the README says so.
- What is not automated: the provider running inside a real Nuxeo container. After a change to the commands, build a Nuxeo image with the Dockerfile snippet of the README and run the same commands in it (Tesseract 4.1.1 there, not the 5.x of the dev machine).

## Build & release

- No CI: presales projects do not use GitHub Actions. Builds run locally — always run `mvn clean install` before committing code changes. Do not add a workflow without asking.
- Marketplace zip: `nuxeo-labs-ocr-package/target/nuxeo-labs-ocr-package-<version>.zip`.
- `production-state="testing"` and `supported="false"` in `package.xml` are intentional; don't flip them.
- `documents-and-tests/` is in `.gitignore` and must stay there: it holds internal notes, not project files.
- Release: run the `nuxeo-release-plugin` command (do not hand-edit versions in the three POMs).
