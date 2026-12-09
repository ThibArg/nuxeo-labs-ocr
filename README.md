# Nuxeo Labs OCR

A Nuxeo LTS 2025 plugin that adds OCR to Nuxeo: extract the text of scanned PDFs and images, build searchable PDFs, and (optionally) OCR documents automatically when their file changes, or make scans searchable in the fulltext index.

OCR is exposed as a **service with pluggable providers**. The plugin ships one provider, [Tesseract](https://github.com/tesseract-ocr/tesseract), which is the default. Other OCR engines can be added later, by this plugin or by yours, without changing the operations or the code calling the service.

> [!IMPORTANT]
> Installing the Marketplace package is not enough: **Tesseract must be installed in your Nuxeo Docker image**. A Marketplace package is installed by the `nuxeo` user and cannot install system packages. See [Install Tesseract](#install-tesseract-in-the-nuxeo-docker-image): it is three lines in your Dockerfile.

- [How it Works](#how-it-works)
- [Install Tesseract in the Nuxeo Docker Image](#install-tesseract-in-the-nuxeo-docker-image)
- [Languages](#languages)
- [Configuration](#configuration)
- [Automation Operations](#automation-operations)
- [Automatic OCR](#automatic-ocr)
- [Fulltext Indexing of Scans](#fulltext-indexing-of-scans)
- [Java API](#java-api)
- [Adding an OCR Provider](#adding-an-ocr-provider)
- [Good to Know](#good-to-know)
- [How to Build and Deploy](#how-to-build-and-deploy)

## How it Works

With the Tesseract provider:

- An **image** (PNG, JPEG, TIFF, BMP) is sent to the `tesseract` command line.
- A **PDF** is first converted to one image per page with `pdftoppm` (poppler-utils, already in the Nuxeo Docker image). Tesseract then reads all the pages in one run and returns a single text and, on request, a single searchable PDF.

Everything runs locally, inside the Nuxeo container: no document leaves the server. Commands are run through the Nuxeo `CommandLineExecutor` service, with a time limit.

## Install Tesseract in the Nuxeo Docker Image

Add this to the Dockerfile that builds your Nuxeo image (the installation must be done as root):

```dockerfile
# Languages to install, in addition to English (always installed with Tesseract)
ARG OCR_LANGS="fra"

USER 0
RUN dnf -y install tesseract $(for lang in ${OCR_LANGS}; do echo "tesseract-langpack-${lang}"; done) \
  && dnf clean all
USER 900
```

Then install the plugin as any other Marketplace package (see [How to Build and Deploy](#how-to-build-and-deploy)).

To check the installation, call the `OCR.GetInfo` operation: it tells if Tesseract is available and lists the installed languages.

> [!NOTE]
> The Nuxeo LTS 2025 image is based on Oracle Linux 9, whose repositories provide **Tesseract 4.1.1** (the LSTM engine, same engine family as Tesseract 5). The commands the plugin runs were checked with 4.1.1 in a Nuxeo 2025.28 image, and the unit tests run with 5.5 on macOS. If you need Tesseract 5 in the image, build it from source in your Dockerfile: the plugin only needs a `tesseract` command in the `PATH`.

## Languages

Tesseract needs one data file (`<code>.traineddata`) per language. Codes have three letters (`eng`, `fra`, `deu`, `ara`, ...) and are combined with `+`: `eng+fra`.

There are two ways to deploy the languages you need. You can use both.

### 1. Language packages, in the Dockerfile

This is the simplest way. Set the `OCR_LANGS` build argument of the Dockerfile snippet above, with one code per language, separated by spaces:

```bash
docker build --build-arg OCR_LANGS="fra deu ara" -t my-nuxeo .
```

Each code installs the `tesseract-langpack-<code>` package (more than 120 are available) in `/usr/share/tesseract/tessdata`.

### 2. Your own data folder

Use this to add a language without rebuilding the image, or to use other models: the more accurate (and slower) ["best" models](https://github.com/tesseract-ocr/tessdata_best), or models you trained.

1. Put the `.traineddata` files in a folder available in the container: a mounted volume, or a `COPY` in the Dockerfile.
2. Set the folder in `nuxeo.conf`:

```properties
nuxeo.labs.ocr.tesseractdata.dir=/opt/nuxeo/tessdata
```

When this property is set, Tesseract uses **only** this folder: it must hold all the languages you use, including the default ones.

### Default languages

The languages used when a caller does not give any are set in `nuxeo.conf` (default: `eng+fra`):

```properties
nuxeo.labs.ocr.tesseract.languages=eng+fra
```

All the default languages must be installed. Asking for a language that is not installed is an error, and the message lists the installed ones.

> [!TIP]
> List only the languages your documents actually use: each additional language makes the OCR slower and can lower its accuracy.

## Configuration

All the properties are optional and are set in `nuxeo.conf`.

| Property | Default | Description |
| --- | --- | --- |
| `nuxeo.labs.ocr.default.provider` | `tesseract` | The OCR provider used when the caller does not name one. |
| `nuxeo.labs.ocr.tesseract.languages` | `eng+fra` | Default language(s) of the Tesseract provider. |
| `nuxeo.labs.ocr.tesseractdata.dir` | _(empty)_ | Folder holding the `.traineddata` files. When empty, Tesseract uses its own folder. |
| `nuxeo.labs.ocr.tesseract.dpi` | `300` | Resolution used to convert the PDF pages to images (72 to 600). |
| `nuxeo.labs.ocr.tesseract.psm` | `3` | Tesseract page segmentation mode (0 to 13). 3 is the automatic mode. |
| `nuxeo.labs.ocr.tesseract.max.pages` | `0` | Maximum number of PDF pages to OCR, from the first one. 0 means all the pages. |
| `nuxeo.labs.ocr.tesseract.timeout` | `1800s` | Time limit of one command (`30m` also works). Read at startup. |
| `nuxeo.labs.ocr.tesseract.threads` | `1` | Threads used by one Tesseract process. Read at startup. |
| `nuxeo.labs.ocr.automatic.enabled` | `false` | OCR documents automatically when their file is created or replaced. Read at startup. See [Automatic OCR](#automatic-ocr). |
| `nuxeo.labs.ocr.automatic.threads` | `2` | Number of automatic OCRs running at the same time, per Nuxeo node. Read at startup. |
| `nuxeo.labs.ocr.fulltext.enabled` | `false` | OCR scanned PDFs and images for the fulltext index. See [Fulltext Indexing of Scans](#fulltext-indexing-of-scans). |
| `nuxeo.labs.ocr.pdf.min.chars` | `50` | A PDF whose text is shorter than this is considered a scan and is OCRed. Used by the automatic OCR and by the fulltext option. |

## Automation Operations

The operations are in the _Conversion_ category.

### `OCR.ExtractText`

Input: a blob, or a document. Output: a blob holding the result.

| Parameter | Description |
| --- | --- |
| `provider` | Name of the OCR provider. Optional, the default provider if empty. |
| `languages` | Language(s) of the content. Optional, the default languages of the provider if empty. |
| `parameters` | Provider-specific values. Optional. For Tesseract: `dpi` and `psm`. |
| `xpath` | When the input is a document, the field holding the blob. Optional, `file:content` by default. |
| `format` | `json` (default) or `text`. |

With `format=json`, the blob holds:

```json
{
  "provider": "tesseract",
  "languages": "eng+fra",
  "pageCount": 2,
  "durationMs": 1850,
  "text": "The text found in the document..."
}
```

Example, in Automation Scripting:

```javascript
function run(input, params) {
  var resultBlob = OCR.ExtractText(input, {
    'languages': 'eng+fra'
  });
  var result = JSON.parse(resultBlob.getString());
  // Store result.text where you need it
  input['dc:description'] = result.text.substring(0, 500);
  return Document.Save(input, {});
}
```

### `OCR.ToSearchablePDF`

Input: a blob, or a document. Output: a PDF blob with the page images and an invisible text layer, so the text can be searched, selected and copied. The input is not modified.

Same parameters as `OCR.ExtractText`, without `format`.

```javascript
function run(input, params) {
  var pdf = OCR.ToSearchablePDF(input, {});
  input['file:content'] = pdf;
  return Document.Save(input, {});
}
```

### `OCR.GetInfo`

No input, no parameter. Returns a JSON blob describing the setup: the default provider and, for each provider, whether it is available, its default languages, the installed languages and the supported mime types.

### `OCR.ProcessDocuments`

OCRs existing documents in the background and stores the result on each of them. Reserved to administrators. See [Automatic OCR](#ocr-existing-documents).

## Automatic OCR

When this feature is enabled, Nuxeo OCRs a document in the background each time a file is added to it or replaced, and stores the text on the document. It is disabled by default.

To enable it for the main file (`file:content`) of all the documents, PDF only, set this in `nuxeo.conf`:

```properties
nuxeo.labs.ocr.automatic.enabled=true
```

### What it Does

- When a document is created or modified, the plugin looks at the configured fields. A field whose file was **added or replaced**, with an accepted mime type, is OCRed. Modifying anything else in the document (its title, ...) does not run an OCR.
- The OCR runs **in the background**, after the document is saved, on a dedicated work queue (`ocr`). `nuxeo.labs.ocr.automatic.threads` sets how many run at the same time.
- A **PDF that already has text** is not OCRed (see `nuxeo.labs.ocr.pdf.min.chars`).
- It uses the default provider and its default languages.
- The result is stored in the `ocr:results` field, which comes with the `OCR` facet added to the document.
- Storing the result is not a user change: no new version, `dc:modified` and `dc:lastContributor` are not changed, no audit entry.
- When a file is replaced or removed, its previous result is removed in the same save (and the facet with the last result): a stored text never describes an older file.
- Proxies and versions are ignored.
- An OCR failure is logged as a warning and the document is left as it is.

### The `ocr` Schema

`ocr:results` is a list, with one entry per OCRed file of the document:

| Field | Type | Description |
| --- | --- | --- |
| `xpath` | string | The field holding the file that was OCRed, for example `file:content`. |
| `provider` | string | The OCR provider that was used. |
| `languages` | string | The language(s) that were used. |
| `pageCount` | integer | Number of pages that were OCRed. |
| `durationMs` | integer | Duration of the OCR, in milliseconds. |
| `date` | date | When the OCR was done. |
| `digest` | string | Digest of the file that was OCRed. |
| `text` | string | The text. |

For example, when `file:content` is the only configured field, the text of the main file is at the XPath `ocr:results/0/text`.

### Configuration

To handle other mime types, other fields, or only some document types, contribute to the `automatic` extension point (in a Studio XML extension, for example):

```xml
<require>nuxeo.labs.ocr.automatic</require>
<extension target="nuxeo.labs.ocr.service" point="automatic">
  <automatic enabled="true">
    <mime-type>application/pdf</mime-type>
    <mime-type>image/tiff</mime-type>
    <xpath>file:content</xpath>
    <xpath>product:scannedUsageDoc</xpath>
    <doc-type>File</doc-type>
    <doc-type>Product</doc-type>
  </automatic>
</extension>
```

- `enabled`: `false` when not set. When `false`, the plugin does nothing when a document is created or modified.
- `mime-type`: the accepted mime types. `application/pdf` when there is none. They must be supported by the provider.
- `xpath`: the fields to look at. `file:content` when there is none. A document that does not have a field just ignores it. An element of a list can be given with its index (`files:files/0/file`), but wildcards (`files:files/*/file`) are not supported.
- `doc-type`: the document types to handle. All the types when there is none. The name must be the exact type of the document: a type extending `File` is not handled by `<doc-type>File</doc-type>`.

Your contribution **replaces** the default one as a whole (lists are not merged), which is why it needs the `<require>`. It also means `nuxeo.labs.ocr.automatic.enabled` is no longer read, unless you write `enabled="${nuxeo.labs.ocr.automatic.enabled:=false}"`.

### The `ocrDone` Event

Once the results are stored, the plugin fires the `ocrDone` event on the document. The `ocrXPaths` property of the event context holds the list of the fields that were just OCRed. Use it to chain your own logic (fill a field from the text, start a workflow, ...) in an event handler.

The event is not fired when nothing was stored (PDF with text, OCR failure, ...).

### OCR Existing Documents

The `OCR.ProcessDocuments` operation OCRs the documents found by a query, using the same configuration (mime types, fields, document types). It works whether or not `enabled` is `true`, and is reserved to administrators.

| Parameter | Description |
| --- | --- |
| `query` | The NXQL query selecting the documents. Required. |
| `force` | Optional, `false` by default: a file whose result is already stored is skipped. Set it to `true` to OCR again, after changing the languages for example. |

```bash
curl -u Administrator:{PASSWORD} -H "Content-Type: application/json" \
  -X POST "http://localhost:8080/nuxeo/api/v1/automation/OCR.ProcessDocuments" \
  -d '{"params": {"query": "SELECT * FROM File WHERE ecm:isVersion = 0 AND ecm:isTrashed = 0"}}'
```

It returns `{"commandId": "..."}`, the id of a Bulk Action Framework command. This command only schedules the OCRs, on the same `ocr` work queue: when it is completed, the documents are queued, not yet OCRed. Use the `ocrDone` event to know when a document is done.

### Skipping the Automatic OCR for One Save

Java code can save a document without triggering the automatic OCR, by setting a flag before the save:

```java
doc.putContextData(OCRConstants.DISABLE_OCR_LISTENER, Boolean.TRUE);
session.saveDocument(doc);
```

### Limits

- The default provider and its default languages are always used: there is no language per document.
- The whole text is stored on the document, without size limit. `nuxeo.labs.ocr.tesseract.max.pages` is the way to bound it.
- The mime type is the one stored with the file: a PDF uploaded with a wrong mime type is not handled.
- `ocr:results/*/text` is a regular string field, so Nuxeo should find the document in a fulltext search without the [fulltext option](#fulltext-indexing-of-scans). This was **not verified** on a running server: check it on yours before relying on it.
## Fulltext Indexing of Scans

By default, Nuxeo cannot index a scanned PDF or an image: they hold no text. Set this in `nuxeo.conf` to make them searchable:

```properties
nuxeo.labs.ocr.fulltext.enabled=true
```

When enabled, the fulltext extraction of Nuxeo:

- OCRs the **images** (PNG, JPEG, TIFF, BMP).
- Still extracts the text of a **PDF** as usual, and OCRs it only when it finds almost no text (fewer than `nuxeo.labs.ocr.pdf.min.chars` characters), which is the case of a scan.

It uses the default provider and its default languages. An OCR failure is logged and never blocks the indexing.

> [!WARNING]
> OCR is CPU-intensive: a page takes about a second or more. With this option, every image and every scanned PDF created or modified is OCRed by the Nuxeo workers. Check the load on your server before enabling it in production, and consider `nuxeo.labs.ocr.tesseract.max.pages`.

A PDF mixing text pages and scanned pages has enough text to be considered a regular PDF: its scanned pages are not OCRed by this option.

This option only feeds the fulltext index: the text is not stored on the document. To store it, use the [Automatic OCR](#automatic-ocr) instead. Enabling both makes Nuxeo OCR each scan twice.

## Java API

```java
OCRService ocrService = Framework.getService(OCRService.class);

// Default provider, default languages, text only
OCRResult result = ocrService.ocr(blob, OCROptions.DEFAULT);
String text = result.text();

// A named provider, given languages, with a searchable PDF
OCRResult result2 = ocrService.ocr("tesseract", blob, OCROptions.searchablePdf("deu"));
Blob pdf = result2.searchablePdf();
```

## Adding an OCR Provider

A provider is a class implementing `nuxeo.labs.ocr.OCRProvider`, registered with the `provider` extension point:

```xml
<extension target="nuxeo.labs.ocr.service" point="provider">
  <provider name="myEngine" class="my.plugin.MyOCRProvider">
    <parameter name="endpoint">https://ocr.example.com</parameter>
  </provider>
</extension>
```

- The class needs a public no-argument constructor and must be thread-safe: a single instance serves all the calls.
- `init(OCRProviderDescriptor)` receives the `<parameter>` values of the contribution.
- Callers select it with the `provider` parameter, or it becomes the default with `nuxeo.labs.ocr.default.provider=myEngine`.
- `<provider name="tesseract" enabled="false" />` removes a provider.

## Good to Know

- **Mime types.** The Tesseract provider accepts `application/pdf`, `image/png`, `image/jpeg`, `image/tiff` and `image/bmp`. Convert other formats first (for example with `Blob.ToPDF`).
- **Synchronous.** `OCR.ExtractText` and `OCR.ToSearchablePDF` run the OCR in the calling thread. For large documents or large volumes, call them from an asynchronous event handler, or use the [Automatic OCR](#automatic-ocr), which runs in the background.
- **Searchable PDF size.** Pages are embedded as JPEG images at the configured resolution: the result can be bigger than the original PDF.
- **Permissions.** Any user allowed to call Automation can call the operations, which use CPU. Restrict them if needed, as for any operation.
- **Overriding the commands.** The command lines (`ocr-tesseract`, `ocr-tesseract-list-langs`, `ocr-pdftoppm`) are regular `CommandLineExecutor` contributions and can be overridden, for example to set an absolute path.

## How to Build and Deploy

```bash
git clone https://github.com/nuxeo-sandbox/nuxeo-labs-ocr
cd nuxeo-labs-ocr
mvn clean install
```

To skip unit testing, add `-DskipTests`.

The tests that run the real Tesseract are skipped when `tesseract`, `pdftoppm` or the English language are not installed on the machine. The others use a mock provider and always run.

The Marketplace package is generated at:

```
nuxeo-labs-ocr-package/target/nuxeo-labs-ocr-package-{VERSION}.zip
```

Install it via `nuxeoctl`, or with `install-packages.sh` in your Dockerfile:

```bash
nuxeoctl mp-install nuxeo-labs-ocr-package-{VERSION}.zip
```

## Support

**These features are not part of the Nuxeo Production platform.**

These solutions are provided for inspiration and we encourage customers to use them as code samples and learning resources.

This is a moving project (no API maintenance, no deprecation process, etc.) If any of these solutions are found to be useful for the Nuxeo Platform in general, they will be integrated directly into the platform, not maintained here.

This plugin was written with the help of AI coding tools (Claude Code).

## License

[Apache License, Version 2.0](http://www.apache.org/licenses/LICENSE-2.0.html)

## About Nuxeo

Nuxeo Platform is an open source highly scalable, cloud-native, enterprise content management product with rich multimedia support, written in Java. Data can be stored in both SQL & NoSQL databases.

The development of the Nuxeo Platform is mostly done by Nuxeo employees with an open development model.

The source code, documentation, roadmap, issue tracker, testing, benchmarks are all public.

More information is available at [Hyland/Nuxeo](https://www.hyland.com/en/solutions/products/nuxeo-platform).
