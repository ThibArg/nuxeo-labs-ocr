# Nuxeo Labs OCR

> [!WARNING]
> This is **work in progress**. It will be forked to [Nuxeo Presales Sandboxes](https://github.com/nuxeo-sandbox) once ready.
>
> Do not use as is for now.

A Nuxeo LTS 2025 plugin (2025.16 or later) that adds OCR to Nuxeo, using an external tool ([Tesseract](https://tesseractocr.org) by default): extract the text from scanned PDFs or images, on demand or automatically.

> [!IMPORTANT]
> This is a **Nuxeo Presales Sandbox plugin**: it is not part of the Nuxeo Platform and it is **not
> supported**. If you need the feature, **we strongly recommend that a Nuxeo Partner forks the code
> and takes ownership** (tuning, maintenance, support).x

## TL;DR

* **On demand**: use the [operations](#automation-operations) to run the OCR whenever your business logic requires it, then handle the result.
* **Automatic extraction** is done using one of two optional features, both disabled by default:
  * **Automatic OCR**: OCR a document when its file changes and store the text on the document, in a dedicated facet/schema.
    * Contribute to the [`automatic`](#configuration) extension point to process only the content you need (xpath, document type, facet, mime-type)
  * **Fulltext option**: make scans findable by the search of Nuxeo, without storing anything on the document.
  * They are two different things: see [Automatic OCR vs Fulltext](#automatic-ocr-vs-fulltext).
* **Examples**
  * Automatic extraction to the Nuxeo fulltext index. Can also handle images.
  ```bash
  # No storage
  nuxeo.labs.ocr.automatic.enabled=false      # Default value
  # Contributed to Nuxeo fulltext index
  nuxeo.labs.ocr.fulltext.enabled=true
  ```

  * Save extraction to the `OCR` facet (`ocr` schema). As a string field, it is also part of the fulltext index
  ```bash
  # Storage
  nuxeo.labs.ocr.automatic.enabled=true
  # To also OCR images (plugin handles a rendition, based on the XML contribution. It does not OCR file:content):
  nuxeo.labs.ocr.automatic.pictures.enabled=true     # Default is false
  # No Nuxeo fulltext index
  nuxeo.labs.ocr.fulltext.enabled=false      # Default value
  ```

  To process only a specific xpath (and only documents with this xpath):

  ```xml
  <extension target="nuxeo.labs.ocr.service" point="automatic">
    <automatic enabled="true">
      <xpath>product:scannedUsageDoc</xpath>
      <!-- Only application/pdf will be handled when no explicit <mime-type> is declared.
           You can add more. For example: -->
      <mime-type>application/pdf</mime-type>
      <mime-type>image/tiff</mime-type>
    </automatic>
  </extension>
  ```

> [!TIP]
> There are limits set to avoid overloading the server, or getting a transaction timeout error
> etc. if a file takes too much time to process (hundreds of pages, big resolution, etc.). Limits can be tuned, see
> the configuration parameters.

OCR is exposed as a **service with pluggable providers**:

* The plugin ships one provider, [Tesseract](https://github.com/tesseract-ocr/tesseract), which is the default.
  * **Important**: Installing the Marketplace package is not enough: **Tesseract must be installed in your Nuxeo Docker image**. See [Install Tesseract](#1-install-tesseract-in-the-nuxeo-docker-image): it is a couple of lines in your Dockerfile. 
* Other OCR engines can be added later, by this plugin or by yours, without changing the operations or the code calling the service.

## Table of Content

* [How it Works](#how-it-works)
* [Tesseract - Default Provider](#tesseract---default-provider)
  * [Install Tesseract in the Nuxeo Docker Image](#install-tesseract-in-the-nuxeo-docker-image)
  * [Languages](#languages)
* [Configuration](#configuration)
* [Automation Operations](#automation-operations)
* [Automatic OCR vs Fulltext](#automatic-ocr-vs-fulltext)
* [Automatic OCR](#automatic-ocr)
* [Fulltext Indexing of Scans](#fulltext-indexing-of-scans)
* [Java API](#java-api)
* [Adding an OCR Provider](#adding-an-ocr-provider)
* [Good to Know](#good-to-know)
* [How to Build and Deploy](#how-to-build-and-deploy)

## How it Works

The whole flow, with its checks, chunks and limits, is drawn in [docs-how-it-works](docs-how-it-works/README.md). The big picture:

![The ways a file reaches the OCR: the operations (in the request), a file created or replaced, Picture views computed and OCR.ProcessDocuments (in the background, ocr queue), and the fulltext extraction (common queue). All of them go through the same provider; the text goes to the response, to ocr:results on the document, or to the search index only.](docs-how-it-works/png/01-ways-in.png)

**With the Tesseract (default) provider**, and depending on the [configuration](#configuration-1) (which document type(s), which field(s)):

- An **image** (PNG, JPEG, BMP) is sent to the `tesseract` command line. A JPEG with an EXIF orientation (a phone photo taken sideways) is first turned upright with ImageMagick.
- A **TIFF** is first split into one image per page with ImageMagick (`magick`, already in the Nuxeo Docker image), so that every page is OCRed.
- A **PDF** is first converted to one image per page with `pdftoppm` (poppler-utils, already in the Nuxeo Docker image).

> [!NOTE]
> This is specific to Tesseract, which cannot read TIFFs/PDFs directly. Another provider may be able to read them as is.

- The pages are processed by chunks of 10 (`nuxeo.labs.ocr.tesseract.chunk.pages`): the images of a chunk are created, OCRed by one `tesseract` run, then deleted before the next chunk, so a long document never fills the disk with page images. The texts of the chunks make a single text and, on request, their searchable PDFs are merged into one with `pdfunite` (poppler-utils).
- At most 200 pages are OCRed by default (`nuxeo.labs.ocr.tesseract.max.pages`). The text of a longer document says it is truncated; a searchable PDF of it is refused.
- A file with a page whose image would exceed 50 million pixels (`nuxeo.labs.ocr.tesseract.max.pixels`) is refused: the sizes are read first, without decoding the pixels, and nothing is converted. The operations fail with a 413 status; the automatic OCR and the fulltext option log a warning and leave the file without OCR. For a plan or a poster, raise the limit or lower the dpi.
- Before anything runs, the content of an image is checked against its type: a file declared as an image whose content is not one is rejected (HTTP 400).

Everything runs locally, inside the Nuxeo container: no document leaves the server. Commands are run through the Nuxeo `CommandLineExecutor` service, with a time limit.

## Tesseract - Default Provider

### Install Tesseract in the Nuxeo Docker Image

> [!IMPORTANT]
> The installation must be done as root.

Add this to the Dockerfile that builds your Nuxeo image:

```dockerfile
# Languages to install, in addition to English (always installed with Tesseract)
ARG OCR_LANGS="fra"

# Be root
USER 0

. . . other install . . .

# Install Tesseract
RUN dnf -y install tesseract $(for lang in ${OCR_LANGS}; do echo "tesseract-langpack-${lang}"; done) \
  && dnf clean all

. . . other install . . .

# Back to user
USER 900
```

Then install the plugin as any other Marketplace package (typically as a dependency of your Studio project).

To check the installation, call the `OCR.GetInfo` operation: it tells if Tesseract is available, gives its version and lists the installed languages.

### Languages

Tesseract needs one data file (`<code>.traineddata`) per language. Codes have three letters (`eng`, `fra`, `deu`, `ara`, ...) and are combined with `+`: `eng+fra`.

There are two ways to deploy the languages you need. They do not add up: when you use your own data folder, it replaces the languages of the packages.

#### • Language packages, in the Dockerfile

This is the simplest way. Set the `OCR_LANGS` build argument of the Dockerfile snippet above, with one code per language, separated by spaces (no need for `eng`, it is always installed by default):

```bash
docker build --build-arg OCR_LANGS="fra deu ara" -t my-nuxeo .
```

Each code installs the `tesseract-langpack-<code>` package (more than 120 are available) in `/usr/share/tesseract/tessdata`.

With Docker Compose, set it in the build arguments of the Nuxeo service:

```yaml
services:
  nuxeo:
    build:
      args:
        - "OCR_LANGS=fra deu ara"
```

The languages are part of the image: to **add or remove one later**, change `OCR_LANGS`, **rebuild the image and recreate the container**. To add languages without rebuilding, use your own data folder (below).

#### • Your own data folder

Use this to add a language without rebuilding the image, or to use other models: the more accurate (and slower) ["best" models](https://github.com/tesseract-ocr/tessdata_best), or models you trained.

##### Getting the files

The Tesseract project publishes one `<code>.traineddata` file per language, in three GitHub repositories:

- [tessdata_fast](https://github.com/tesseract-ocr/tessdata_fast): the fast models, the same kind as the ones installed by the language packages.
- [tessdata_best](https://github.com/tesseract-ocr/tessdata_best): more accurate, and noticeably slower.
- [tessdata](https://github.com/tesseract-ocr/tessdata): the older set, which also holds the legacy engine.

Download the file of each language you need. For example, German from the fast models:

```bash
curl -L -o deu.traineddata https://github.com/tesseract-ocr/tessdata_fast/raw/main/deu.traineddata
```

These files work with Tesseract 4 and 5.

##### Setting up the folder

1. Put the `.traineddata` files in a folder available in the container: a mounted volume, or a `COPY` in the Dockerfile.
2. Set the folder in `nuxeo.conf`, and restart Nuxeo:

```properties
nuxeo.labs.ocr.tesseractdata.dir=/opt/nuxeo/tessdata
```

> [!IMPORTANT]
> When this property is set, Tesseract uses **only** this folder: the languages installed by the packages are ignored. The folder must hold all the languages you use, including the default ones. To keep the languages of the packages, copy them from `/usr/share/tesseract/tessdata` to your folder.

##### Adding a language later

With the folder on a mounted volume, adding a language is just adding its file to the folder: no image to rebuild, and no restart. The plugin asks Tesseract for the installed languages at each call, so the new language can be used at the next OCR.

- The new language is used when a caller asks for it. To make it a default language, add it to `nuxeo.labs.ocr.tesseract.languages` (see below), which is a `nuxeo.conf` change.
- In a cluster, all the Nuxeo nodes need the same files: use a shared volume.

#### Default languages

The languages used when a caller does not give any are set in `nuxeo.conf` (default: `eng+fra`):

```properties
nuxeo.labs.ocr.tesseract.languages=eng+fra
```

All the default languages must be installed. Asking for a language that is not installed is an error, and the message lists the installed ones. As any `nuxeo.conf` change, changing the default languages needs a restart of Nuxeo.

> [!TIP]
> List only the languages your documents actually use: each additional language makes the OCR slower and can lower its accuracy.

## Configuration

All the properties are optional, have default values and are set in `nuxeo.conf`.

| Property | Default | Description |
| --- | --- | --- |
| `nuxeo.labs.ocr.default.provider` | `tesseract` | The OCR provider used when the caller does not name one. |
| `nuxeo.labs.ocr.tesseract.languages` | `eng+fra` | Default language(s) of the Tesseract provider. |
| `nuxeo.labs.ocr.tesseractdata.dir` | _(empty)_ | Folder holding the `.traineddata` files. When empty, Tesseract uses its own folder. |
| `nuxeo.labs.ocr.tesseract.dpi` | `300` | Resolution used to convert the PDF pages to images (72 to 600). |
| `nuxeo.labs.ocr.tesseract.max.dpi` | `400` | Highest `dpi` a caller can pass in `parameters` (72 to 600). A higher value is rejected. Does not apply to `nuxeo.labs.ocr.tesseract.dpi`. |
| `nuxeo.labs.ocr.tesseract.psm` | `3` | Tesseract page segmentation mode (0 to 13). 3 is the automatic mode. |
| `nuxeo.labs.ocr.tesseract.max.pages` | `200` | Maximum number of PDF or TIFF pages to OCR, from the first one. 0 means all the pages. The text of a longer document is flagged `truncated`; `OCR.ToSearchablePDF` fails (413). |
| `nuxeo.labs.ocr.tesseract.chunk.pages` | `10` | Number of pages converted to images and OCRed at a time. The disk space used by an OCR is that of this number of page images. |
| `nuxeo.labs.ocr.tesseract.max.pixels` | `50000000` | Maximum number of pixels of a page image sent to Tesseract (50 million: an A0 plan at about 180 dpi, an image of 7000 x 7000). A file with a larger page is refused. 0 means no limit. |
| `nuxeo.labs.ocr.tesseract.timeout` | `1800s` | Time limit of one command (`30m` also works). Read at startup. |
| `nuxeo.labs.ocr.tesseract.threads` | `1` | Threads used by one Tesseract process. Read at startup. |
| `nuxeo.labs.ocr.sync.max.concurrent` | `2` | Maximum number of OCRs run at the same time by `OCR.ExtractText` and `OCR.ToSearchablePDF`, per Nuxeo node. 0 means no limit. |
| `nuxeo.labs.ocr.automatic.enabled` | `false` | OCR documents automatically when their file is created or replaced. Read at startup. See [Automatic OCR](#automatic-ocr), and [which one to use](#automatic-ocr-vs-fulltext). |
| `nuxeo.labs.ocr.automatic.pictures.enabled` | `false` | With the automatic OCR, OCR the Picture documents from one of their views. Read at startup. See [Picture Documents](#picture-documents). |
| `nuxeo.labs.ocr.automatic.threads` | `2` | Number of automatic OCRs running at the same time, per Nuxeo node. Read at startup. |
| `nuxeo.labs.ocr.text.max.chars` | `1000000` | Maximum number of characters of the text stored on a document by the automatic OCR and `OCR.ProcessDocuments`, per file. A longer text is cut and flagged `truncated`. 0 means no limit. |
| `nuxeo.labs.ocr.audit.enabled` | `false` | Add an entry to the audit each time OCR results are stored on a document, and offer the event in the audit filter of Web UI. Read at startup. See [Audit Entry](#audit-entry). |
| `nuxeo.labs.ocr.fulltext.enabled` | `false` | OCR scanned PDFs and images for the fulltext index. See [Fulltext Indexing of Scans](#fulltext-indexing-of-scans), and [which one to use](#automatic-ocr-vs-fulltext). |
| `nuxeo.labs.ocr.fulltext.max.pages` | `30` | With the fulltext option, maximum number of pages OCRed per file, from the first one. 0 leaves `nuxeo.labs.ocr.tesseract.max.pages`. |
| `nuxeo.labs.ocr.fulltext.max.duration` | `120s` | With the fulltext option, time after which the OCR of a file starts no new page (`2m` also works). |
| `nuxeo.labs.ocr.pdf.min.chars` | `50` | A PDF whose text is shorter than this (whitespace around it not counted) is considered a scan and is OCRed. Used by the automatic OCR and by the fulltext option. |

## Automation Operations

The operations are in the _Conversion_ category.

### `OCR.ExtractText`

Input: a blob, or a document. Output: a blob holding the result.

| Parameter | Description |
| --- | --- |
| `provider` | Name of the OCR provider. Optional, the default provider if empty. |
| `languages` | Language(s) of the content. Optional, the default languages of the provider if empty. |
| `parameters` | Provider-specific values. Optional. For Tesseract: `dpi` (up to `nuxeo.labs.ocr.tesseract.max.dpi`) and `psm`. |
| `xpath` | When the input is a document, the field holding the blob. Optional, `file:content` by default. |
| `format` | `json` (default) or `text`. |

With `format=json`, the blob holds:

```json
{
  "provider": "tesseract",
  "languages": "eng+fra",
  "pageCount": 2,
  "truncated": false,
  "durationMs": 1850,
  "text": "The text found in the document..."
}
```

`truncated` is `true` when the OCR stopped before the end of the document: page limit reached, or no time left before the request times out (the OCR starts no new page one minute before). A searchable PDF is never returned with missing pages: see `OCR.ToSearchablePDF`.

The OCR runs in the request. At most `nuxeo.labs.ocr.sync.max.concurrent` OCRs (2 by default) run at the same time on a Nuxeo node, for this operation and `OCR.ToSearchablePDF` together: above, the call fails at once with a 503 status (no wait). Retry later, or use `OCR.ProcessDocuments` and the [automatic OCR](#automatic-ocr) for long documents and volumes.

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

Same parameters as `OCR.ExtractText`, without `format`, and the same limit on the OCRs run at the same time. A searchable PDF is never returned with missing pages: when the document has more pages than the limit of the provider (`nuxeo.labs.ocr.tesseract.max.pages`, 200 by default), or cannot be OCRed before the request times out, the call fails with a 413 status. Tesseract knows it from the page count, or when the time limit is reached (one minute before the request times out): the call fails then, it does not wait for the timeout. Use `OCR.ProcessDocuments` and the automatic OCR for long documents.

```javascript
function run(input, params) {
  var pdf = OCR.ToSearchablePDF(input, {});
  input['file:content'] = pdf;
  return Document.Save(input, {});
}
```

### `OCR.GetInfo`

No input, no parameter. Returns a JSON blob describing the setup: the default provider and, for each provider, whether it is available, its version, its default languages, the installed languages and the supported mime types. For example, with Tesseract and the English and French languages:

```json
{
  "defaultProvider": "tesseract",
  "providers": [
    {
      "name": "tesseract",
      "available": true,
      "version": "4.1.1",
      "defaultLanguages": "eng+fra",
      "availableLanguages": ["eng", "fra"],
      "supportedMimeTypes": ["application/pdf", "image/bmp", "image/jpeg", "image/png", "image/tiff"]
    }
  ]
}
```

- `available`: whether the provider can run. For Tesseract, whether the `tesseract` command is installed. When it is `false`, `availableLanguages` is empty.
- `version`: as returned by the provider (`tesseract --version` for Tesseract), or `unknown - check OCRProvider#getVersion` when the provider is not available or cannot tell.

### `OCR.ProcessDocuments`

OCRs existing documents in the background and stores the result on each of them. Reserved to administrators. See [Automatic OCR](#ocr-existing-documents).

## Automatic OCR vs Fulltext

The plugin has two optional features that OCR a file when it is added to a document or replaced. Both are disabled by default. **They differ in where the text goes**, and they are independent: neither knows about the other.

### The Fulltext Option: Scans Become Findable, Nothing Else

`nuxeo.labs.ocr.fulltext.enabled=true`

Nuxeo extracts the text of every file in the background and keeps it in a hidden system field (`ecm:binarytext`), used only by the search. This is how a Word file or a regular PDF is found by its content. A scan gives no text, so it is not found.

The fulltext option adds the OCR to this extraction. Scans are then found by their content, and that is all:

- No facet and no field are added to the document.
- **The text is not in a field of the document**: you cannot display it or use it in your logic.
- It applies to all the file fields of all the document types, PDF and images.

### The Automatic OCR: the Text Is Stored on the Document

`nuxeo.labs.ocr.automatic.enabled=true`

The text is stored in a regular field of the document, `ocr:results/*/text` (facet `OCR`), with the provider, the languages, the date, ...

- **You can read the text** and use it: display it, fill other fields from it, start your own logic on the `ocrDone` event.
- You choose the mime types, the fields and the document types or facets to handle. By default: PDF only, in `file:content`.
- Picture documents can be OCRed from one of their JPEG views instead of their file (optional).

### Side by Side

| | Fulltext option | Automatic OCR |
| --- | --- | --- |
| Enabled by | `nuxeo.labs.ocr.fulltext.enabled` | `nuxeo.labs.ocr.automatic.enabled`, or an `automatic` contribution |
| The text goes to | the hidden `ecm:binarytext` | `ocr:results/*/text`, on the document |
| The text is in a field you can read | **No** | **Yes** |
| Handles | all the file fields, all the document types | the configured mime types, fields and document types or facets |
| Default mime types | PDF and images | PDF |
| Picture documents | the file, when the OCR can read it; the views only in some cases, see [Picture Documents and the Fulltext Option](#picture-documents-and-the-fulltext-option) | optionally, one of the views, see [Picture Documents](#picture-documents) |
| Documents that already exist | the `extractBinaryFulltext` bulk action of Nuxeo (a few short scans only, see [its limit](#fulltext-indexing-of-scans)) | the `OCR.ProcessDocuments` operation |
| `ocrDone` event | No | Yes |
| Details | [Fulltext Indexing of Scans](#fulltext-indexing-of-scans) | [Automatic OCR](#automatic-ocr) |

### Which One to Enable

- **You need the text on the document** (to display it, to use it in your logic): enable the **automatic OCR**, and leave the fulltext option off.
- **You only need scans to be found by the search**, without changing your documents: enable the **fulltext option** alone.
- **Both**: only when the automatic OCR is limited to some fields, document types or facets and all the other scans must still be found by the search.

> [!WARNING]
> **When both are enabled, a scan handled by both is OCRed twice**, once by each feature, and its text is indexed twice. Nothing breaks, but the CPU cost of the OCR is doubled.

There is no loop between the two: storing the result of the automatic OCR changes a text field, not a file, so Nuxeo does not extract the text of the file again.

> [!NOTE]
> With the automatic OCR alone, scans are also found by the search: `ocr:results/*/text` is a regular text field, and Nuxeo indexes the text fields of a document for the fulltext search.

## Automatic OCR

> [!IMPORTANT]
> This is not the [fulltext option](#fulltext-indexing-of-scans), and you normally enable only one of the two. See [Automatic OCR vs Fulltext](#automatic-ocr-vs-fulltext).

When this feature is enabled, Nuxeo OCRs a document in the background each time a file is added to it or replaced, and stores the text on the document, in the `OCR` Facet / `ocr` schema. It is disabled by default.

To enable it for the main file (`file:content`) of all the documents, PDF only, set this in `nuxeo.conf`:

```properties
nuxeo.labs.ocr.automatic.enabled=true
```

### What it Does

- When a document is created or modified, the plugin looks at the configured fields. A field whose file was added or replaced, with an accepted mime type, is OCRed. Modifying anything else in the document (its title, ...) does not run an OCR.
- The OCR runs in the background, after the document is saved, on a dedicated work queue (`ocr`). `nuxeo.labs.ocr.automatic.threads` sets how many run at the same time.
- A PDF that already has text is not OCRed (see `nuxeo.labs.ocr.pdf.min.chars`).
- It uses the default provider and its default languages.
- The result is stored in the `ocr:results` field, which comes with the `OCR` facet added to the document.

> [!IMPORTANT]
> Storing the result is not a user change: no new version, `dc:modified` and `dc:lastContributor` are not changed, no audit entry (unless you ask for one, see [Audit Entry](#audit-entry)).

- When a file is replaced or removed, its previous result is removed in the same save (and the facet with the last result, unless the `OCR` facet is declared on the document type): a stored text never describes an older file. This is done by the automatic OCR only: see the exceptions in [Limits](#limits).
- Proxies and versions are ignored.
- An OCR failure is logged as a warning and the document is left as it is. When the OCR is interrupted because Nuxeo is stopping, the work is not marked as done: it runs again after the restart.

### The `ocr` Schema

`ocr:results` is a list, with one entry per OCRed file of the document:

| Field | Type | Description |
| --- | --- | --- |
| `xpath` | string | The field holding the file that was OCRed, for example `file:content`. |
| `view` | string | For a Picture document: the view that was OCRed instead of the file, for example `OriginalJpeg`. Empty otherwise. See [Picture Documents](#picture-documents). |
| `provider` | string | The OCR provider that was used. |
| `languages` | string | The language(s) that were used. |
| `pageCount` | integer | Number of pages that were OCRed. |
| `durationMs` | integer | Duration of the OCR, in milliseconds. |
| `date` | date | When the OCR was done. |
| `digest` | string | Digest of the file that was OCRed: its text needs no new OCR. |
| `text` | string | The text. |
| `truncated` | boolean | `true` when `text` is not the text of the whole file: pages beyond `nuxeo.labs.ocr.tesseract.max.pages` were not OCRed, or the text was cut to `nuxeo.labs.ocr.text.max.chars`. |

For example, when `file:content` is the only configured field, the text of the main file is at the XPath `ocr:results/0/text`.

### Configuration

To handle other mime types, other fields, or only some document types or facets, contribute to the `automatic` extension point. In a Studio XML extension, for example:

```xml
<!-- Reminder: no need for <component> nor <require> in a Studio XML
<require>nuxeo.labs.ocr.automatic</require>
-->
<extension target="nuxeo.labs.ocr.service" point="automatic">
  <automatic enabled="true">
    <mime-type>application/pdf</mime-type>
    <mime-type>image/tiff</mime-type>
    <xpath>file:content</xpath>
    <xpath>product:scannedUsageDoc</xpath>
    <doc-type>File</doc-type>
    <doc-type>Product</doc-type>
    <facet>Scanned</facet>
    <pictures enabled="true">
      <view>OriginalJpeg</view>
      <view>FullHD</view>
    </pictures>
  </automatic>
</extension>
```

* `enabled`: `false` when not set. When `false`, the plugin does nothing when a document is created or modified.
* `mime-type`: the accepted mime types. `application/pdf` when there is none. They must be supported by the provider.
* `xpath`: the fields to look at. `file:content` when there is none. A document that does not have a field just ignores it. An element of a list can be given with its index (`files:files/0/file`), but wildcards (`files:files/*/file`) are not supported.
* `doc-type`: the document types to handle. The name must be the exact type of the document: a type extending `File` is not handled by `<doc-type>File</doc-type>`.
* `facet`: the facets of the documents to handle.

  A document is handled when its type is one of the `doc-type` or it has at least one of the facets. All the documents when there is no `doc-type` and no `facet`.
  * Adding a facet to an existing document does not OCR it: only a file added or replaced is OCRed. Use [`OCR.ProcessDocuments`](#ocr-existing-documents) for these documents.
  * Removing the facet does not remove the result already stored: the document is just no longer handled, and its result stays even if its file is replaced later.

* `pictures`: OCR the Picture documents from one of their views, the first usable one of the list. See [Picture Documents](#picture-documents). Without this element, they are handled as any other document. `OriginalJpeg`, then `FullHD`, when there is no `view`.

Your contribution **replaces** the default one as a whole (lists are not merged), which is why it needs the `<require>`. It also means `nuxeo.labs.ocr.automatic.enabled` and `nuxeo.labs.ocr.automatic.pictures.enabled` are no longer read, unless you write `enabled="${nuxeo.labs.ocr.automatic.enabled:=false}"` (and the same for `pictures`).

### Picture Documents

The file of a Picture document can be large, in a format the OCR cannot read (Photoshop, RAW, ...). Nuxeo computes JPEG views of it (`Thumbnail`, `Small`, `Medium`, `FullHD`, `OriginalJpeg`): the plugin can OCR one of them instead of the file. Set this in `nuxeo.conf`, with the automatic OCR:

```properties
nuxeo.labs.ocr.automatic.enabled=true
nuxeo.labs.ocr.automatic.pictures.enabled=true
```

- The file is not OCRed when it is added or replaced: its views do not exist yet. Nuxeo computes them in the background, then fires `pictureViewsGenerationDone`. The plugin then OCRs the first usable view of the list: `OriginalJpeg`, then `FullHD`.
- A view cannot be used when it does not exist, when Nuxeo could not compute it (the placeholder image stays), or when the provider cannot read it (when Nuxeo cannot convert a file, its views hold a copy of it). When no view can be used, nothing is OCRed.
- The result belongs to the file: `xpath` is `file:content`, `digest` is the digest of the file, and `view` tells which view was OCRed. The `ocrDone` event is the same as for any other file.
- It applies to the documents with the `Picture` facet, whatever the mime type of their file: `mime-type` does not apply to them, `doc-type` and `facet` do.
- Computing the views again (`Picture.RecomputeViews`, for example) does not OCR again a file already OCRed. `OCR.ProcessDocuments` OCRs existing Pictures from their views too.
- When the property is `false` (default), the file of a Picture is handled as any other file: by default, it is not OCRed, as it is not a PDF.

To change the list of views, contribute `<pictures>` (see [Configuration](#configuration-1) above).

> [!TIP]
> `OriginalJpeg` has the size of the file: the best for small text, but slow to OCR when the image is very large. Put `FullHD` (1920 pixels at most) first to OCR faster, at the cost of accuracy on small text.

### The `ocrDone` Event

Once the results are stored, the plugin fires the `ocrDone` event on the document. The `ocrXPaths` property of the event context holds the list of the fields that were just OCRed. Use it to chain your own logic (fill a field from the text, start a workflow, ...) in an event handler.

The event is not fired when nothing was stored (PDF with text, OCR failure, file already OCRed when `force` is `false`, ...). When two OCRs of the same file run at the same time (an automatic OCR and `OCR.ProcessDocuments`, for example), the second one to end usually does not store its result again when `force` is `false`, and the event is fired once. This check is not a lock: when both end at the same moment, both may store the (same) result and the event may be fired twice. An event handler must therefore accept being called twice for the same file.

> [!NOTE]
> The event is fired each time results are stored, whatever started the OCR: the automatic OCR, or `OCR.ProcessDocuments` even when the automatic OCR is disabled. `OCR.ExtractText` and `OCR.ToSearchablePDF` store nothing on the document and do not fire it.

### Audit Entry

By default, storing the results leaves nothing in the audit. If you need a trace of it (in a regulated environment, for example), set this in `nuxeo.conf`:

```properties
nuxeo.labs.ocr.audit.enabled=true
```

Each `ocrDone` event then adds an entry to the audit of the document:

| Field | Value |
| --- | --- |
| Event | `ocrDone` |
| User | `system`: the OCR runs in the background, not as the user who added the file. Adding the file is audited under that user's name, as usual. |
| Comment | What was OCRed and how, for example `OCR text stored: file:content (tesseract, eng+fra, 3 page(s))`, or `file:content (view OriginalJpeg, tesseract, eng+fra, 1 page(s))` for a [Picture](#picture-documents). It ends with `, truncated)` when the stored text is not the whole text. |

- Nothing else changes: still no new version, `dc:modified` and `dc:lastContributor` are not changed, and there is no `documentModified` entry.
- Only stored results are audited: a failed or skipped OCR fires no event and leaves no entry.
- There is one entry per OCRed document, also with `OCR.ProcessDocuments`: mind the volume on a large repository.
- The property is read at startup.

#### In Web UI

The event is translated in English and French:

| Where | English | French |
| --- | --- | --- |
| _History_ tab of the document, _Administration_ > _Audit_ | OCR Done | OCR effectué |
| _Activity_ panel of the document | system ran OCR on the document | system a effectué l'OCR du document |
| _Performed actions_ filter of these screens | OCR Done | OCR effectué |

- To be offered by the filter, the event must be in the `eventTypes` vocabulary. When the property is `true`, the plugin adds it at startup, with the label `nuxeo.labs.audit.event.ocrDone` (translated by the server). The other values of the vocabulary are kept, and so is this one if you change its label. It stays when you set the property back to `false`, like the entries already in the audit.
- In the other languages, Web UI shows the translation keys (`eventType.ocrDone`, `activity.ocrDone`). To translate them, add these keys to the `messages-<language>.json` file of Web UI, for example from a Nuxeo Studio project.

### OCR Existing Documents

The `OCR.ProcessDocuments` operation asynchronously OCRs the documents found by a query, using the same configuration (mime types, fields, document types and facets). It works whether or not `enabled` is `true`, and is reserved to administrators. When `enabled` is `false`, nothing removes these results when a file is replaced or removed later: see [Limits](#limits).

| Parameter | Description |
| --- | --- |
| `query` | The NXQL query selecting the documents. Required. |
| `force` | Optional, `false` by default: a file whose result is already stored is skipped. Set it to `true` to OCR again, after changing the languages for example. |

```bash
curl -u Administrator:{PASSWORD} -H "Content-Type: application/json" \
  -X POST "http://localhost:8080/nuxeo/api/v1/automation/OCR.ProcessDocuments" \
  -d '{"params": {"query": "SELECT * FROM File WHERE ecm:isVersion = 0 AND ecm:isTrashed = 0"}}'
```

It returns `{"commandId": "..."}`, the id of a Bulk Action Framework command. This command only schedules the OCRs, on the same `ocr` work queue: when it is completed, the documents are queued, not yet OCRed. Use the `ocrDone` event to know when a document is done. A document that is skipped fires no event.

### Skipping the Automatic OCR for One Save

Java code can save a document without triggering the automatic OCR, by setting a flag before the save:

```java
doc.putContextData(OCRConstants.DISABLE_OCR_LISTENER, Boolean.TRUE);
session.saveDocument(doc);
```

For a [Picture](#picture-documents) OCRed from its views, the flag only applies to the save: the OCR started once the views are computed still runs.

The flag also skips the removal of the previous result. When the save replaces or removes an OCRed file, remove its result yourself before the save, or the text of the previous file stays on the document:

```java
OCRDocumentProcessor.removeResult(doc, "file:content");
```

### Limits

* The default provider and its default languages are always used: there is no language per document.
* The text stored on the document is limited to `nuxeo.labs.ocr.text.max.chars` characters per file (one million by default, about 300 pages), and the OCR to `nuxeo.labs.ocr.tesseract.max.pages` pages. On MongoDB a document cannot exceed 16 MB, and a character takes 1 to 3 bytes: keep this limit, times the number of files OCRed per document, well below. Raising it or setting it to 0 makes the save of the result fail on large scans.
* The mime type is the one stored with the file: a PDF uploaded with a wrong mime type is not handled.
* Only the automatic OCR removes the result of a replaced or removed file. The previous text stays in `ocr:results`, and the document can still be found by its words, when:
  * `enabled` is `false`: results stored by `OCR.ProcessDocuments`, or before the automatic OCR was switched off;
  * the save sets `DISABLE_OCR_LISTENER` (see [above](#skipping-the-automatic-ocr-for-one-save));
  * the document no longer matches the configuration (document type, facet), or the field was removed from it.

  Running `OCR.ProcessDocuments` again replaces the text of a file replaced by another one it can OCR. It never removes the result of a removed file, nor of a file it does not OCR (mime type not configured, PDF that has text, document that no longer matches).

## Fulltext Indexing of Scans

> [!IMPORTANT]
> This is not the [automatic OCR](#automatic-ocr): this option stores nothing you can read on the document. You normally enable only one of the two. See [Automatic OCR vs Fulltext](#automatic-ocr-vs-fulltext).

By default, Nuxeo cannot index a scanned PDF or an image: they hold no text. Set this in `nuxeo.conf` to make them searchable:

```properties
nuxeo.labs.ocr.fulltext.enabled=true
```

When enabled, the fulltext extraction of Nuxeo:

- OCRs the **images** (PNG, JPEG, TIFF, BMP), except the placeholder image of the Picture views (see [below](#picture-documents-and-the-fulltext-option)).
- Still extracts the text of a **PDF** as usual, and OCRs it only when it finds almost no text (fewer than `nuxeo.labs.ocr.pdf.min.chars` characters), which is the case of a scan.

The text is only given to the search of Nuxeo: it is not stored in a field of the document, and you cannot read it or use it.

It uses the default provider and its default languages. An OCR failure is logged and never blocks the indexing. When Nuxeo stops during the OCR, the extraction is interrupted instead of indexing an empty text.

The OCR runs inside the transaction of the text extraction, so it is bounded: at most 30 pages (`nuxeo.labs.ocr.fulltext.max.pages`), no new page started after 120 seconds (`nuxeo.labs.ocr.fulltext.max.duration`), and it always ends at least one minute before the transaction times out. Only the pages OCRed are indexed (an INFO line is logged when a file is cut). With less than 10 seconds left in the transaction, the file is not OCRed (WARN). For long scans you need to search entirely, use the [automatic OCR](#automatic-ocr).

The text extraction runs in the `common` work queue of Nuxeo (4 threads by default), shared with other background tasks (notifications, conversions, ...), and a conversion to text requested by a client (REST `@convert`, `Blob.Convert`) runs in the request. Each scan holds its thread for the time of its OCR, within the limits above. For volumes, use the [automatic OCR](#automatic-ocr).

Each time a file of a document is added or replaced, Nuxeo extracts the text of **all** the files of the document again. The text of a successful OCR is kept in the conversion cache of Nuxeo, by file digest (`nuxeo.conversion.cache.*`), on each node, until the cache drops it or Nuxeo restarts: while it is there, the files that did not change are not OCRed again. A file indexed without OCR (not enough time left, OCR failure), or whose OCR was stopped by the time limit, is not cached, and nothing retries it: it is only OCRed again at the next extraction of its document. For scans that must be found, use the [automatic OCR](#automatic-ocr).

> [!WARNING]
> **Existing documents and the `extractBinaryFulltext` bulk action.** This bulk action of Nuxeo processes the documents by batches of 10, and **a batch shares a single transaction** (5 minutes by default). The time limit above applies to the time left in that transaction: the first long scans of a batch use it up, and the next documents of the batch are indexed without OCR (one WARN each, the bulk command still ends as successful). It is fine for a few short scans per batch. To OCR existing scans in volume, use the [automatic OCR](#automatic-ocr) and `OCR.ProcessDocuments`, which run outside any transaction.

> [!WARNING]
> OCR is CPU-intensive: a page takes about a second or more. With this option, every image and every scanned PDF created or modified is OCRed by the Nuxeo workers. Check the load on your server before enabling it in production, and consider lowering `nuxeo.labs.ocr.fulltext.max.pages`.

A PDF mixing text pages and scanned pages has enough text to be considered a regular PDF: its scanned pages are not OCRed by this option.

**Overriding `pdf2text`.** The plugin takes over PDF text extraction by registering its converter after `pdf2text`. If your own contribution registers `pdf2text` again, add `<require>nuxeo.labs.ocr.fulltext</require>` to it. Otherwise PDFs go back to `pdf2text` and are never OCRed.

### Picture Documents and the Fulltext Option

Nuxeo extracts the text of all the files of a document, and the 5 views of a Picture (`Thumbnail`, `Small`, `Medium`, `FullHD`, `OriginalJpeg`) are files too. But Nuxeo extracts the text of a new Picture once, while its views still hold a placeholder image: it computes the views in the background, and does not extract their text when it saves them (on purpose). So, with this option:

- The file of a Picture is OCRed when the OCR can read it (PNG, JPEG, TIFF, BMP).
- The placeholder image is never OCRed: it holds no text. It is recognized by its file name, `empty_picture.png` by default: an image of yours with this name is not OCRed by this option either.
- The views are usually not OCRed. A Picture whose file the OCR cannot read (Photoshop, RAW, ...) gets no text: to make them searchable, use the automatic OCR with [Picture Documents](#picture-documents).
- The views are OCRed when the text of the Picture is extracted again once they exist: by the `extractBinaryFulltext` bulk action, or when the extraction of a new Picture starts after its views are computed (a busy server, an import). Their text is then indexed up to 5 times (`Thumbnail` gives little or nothing), and `OriginalJpeg` is a full-size image.

Checked on a Nuxeo 2025.30 server (December 2026).

To never OCR the views, exclude them from the text extraction of the repository, in an XML extension (for example in Nuxeo Studio). For a MongoDB repository:

```xml
<require>default-repository-config</require>
<extension target="org.nuxeo.ecm.core.storage.mongodb.MongoDBRepositoryService" point="repository">
  <repository name="default">
    <fulltext>
      <index>
        <excludeField>picture:views/*/content</excludeField>
      </index>
    </fulltext>
  </repository>
</extension>
```

- It is added to the configuration of the repository: the other exclusions (`thumb:thumbnail` by default) are kept.
- The path must end with `/*/content`: `picture:views` alone has no effect.
- With it, a Picture whose file the OCR cannot read (Photoshop, RAW, ...) never gets text from this option, even once its views exist.
- Checked on a Nuxeo 2025 server with MongoDB. With PostgreSQL, the extension point is not the same.

## Java API

```java
OCRService ocrService = Framework.getService(OCRService.class);

// Default provider, default languages, text only
OCRResult result = ocrService.ocr(blob, OCROptions.DEFAULT);
String text = result.text();

// A named provider, given languages, with a searchable PDF
OCRResult result2 = ocrService.ocr("tesseract", blob, OCROptions.searchablePdf("deu"));
Blob pdf = result2.searchablePdf();

// At most 10 pages, and no new page started after one minute
OCRResult result3 = ocrService.ocr(blob, OCROptions.DEFAULT.withMaxPages(10).withTimeLimit(Duration.ofMinutes(1)));
boolean partial = result3.truncated();
```

`OCRTimeLimits.beforeTransactionTimeout()` gives the time left before the current transaction times out, minus a margin of one minute: use it as the time limit of an OCR run in a transaction.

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
- `close()` is called when the service stops (shutdown, or hot reload in dev mode): release there what `init` acquired (HTTP client, connection pool, ...). A new instance is created when the service starts again. It does nothing by default.
- It must honor `OCROptions.maxPages()` and, as far as it can, `OCROptions.timeLimit()`, and flag its result `truncated` when it stops before the end of the document.
- `getVersion()` is optional: it returns `null` by default, and `OCR.GetInfo` then shows `unknown - check OCRProvider#getVersion`.
- Callers select it with the `provider` parameter, or it becomes the default with `nuxeo.labs.ocr.default.provider=myEngine`.
- `<provider name="tesseract" enabled="false" />` removes a provider.

## Good to Know

- **Mime types.** The Tesseract provider accepts `application/pdf`, `image/png`, `image/jpeg`, `image/tiff` and `image/bmp`, and their aliases in the mimetype registry of Nuxeo (`image/pjpeg`, for example). The content of an image must match its type: a PNG named `scan.jpg` and declared `image/jpeg` is rejected.
- **Other formats** (WebP, GIF, Photoshop, ...). Convert the file first, for example with `magick photo.webp photo.png` or `Blob.ToPDF`, and OCR the result. To have it indexed, store it in a file field of the document; when you do it as the Picture views are computed, use an asynchronous listener: Nuxeo extracts no text from the files saved with the views.
- **Synchronous.** `OCR.ExtractText` and `OCR.ToSearchablePDF` run the OCR in the calling thread, inside its transaction, and only `nuxeo.labs.ocr.sync.max.concurrent` at a time per node (503 above). An asynchronous event handler does not change that: it also runs in a transaction. For large documents or large volumes, use the [Automatic OCR](#automatic-ocr) or `OCR.ProcessDocuments`, which run in the background, outside any transaction.
- **Searchable PDF size.** Pages are embedded as JPEG images at the configured resolution: the result can be bigger than the original PDF.
- **Permissions.** Any user allowed to call Automation can call the operations, which use CPU. Restrict them if needed, as for any operation.
- **Overriding the commands.** The command lines (`ocr-tesseract`, `ocr-tesseract-list-langs`, `ocr-pdftoppm`, `ocr-pdfinfo`, `ocr-pdfinfo-boxes`, `ocr-pdfunite`, `ocr-tiff-split`, `ocr-tiff-pages`, `ocr-image-size`, `ocr-image-orient`, `ocr-tesseract-version`) are regular `CommandLineExecutor` contributions and can be overridden, for example to set an absolute path.

## How to Build and Deploy

### Deploy from Nuxeo Marketplace

Once the plugin is available as a package on the [Nuxeo Marketplace](https://connect.nuxeo.com/nuxeo/site/marketplace), install it with:

```bash
nuxeoctl mp-install nuxeo-labs-ocr
```

### Local build

```bash
git clone https://github.com/nuxeo-sandbox/nuxeo-labs-ocr
cd nuxeo-labs-ocr
mvn clean install
```

To skip unit testing, add `-DskipTests`.

The tests that run the real Tesseract are skipped when `tesseract`, poppler-utils (`pdftoppm`, `pdfinfo`, `pdfunite`) or the English language is not installed on the machine, and the TIFF ones also when ImageMagick 7 (`magick`) is not. The others use a mock provider and always run.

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

These solutions are provided for inspiration and we encourage customers to use them as code samples and learning
resources.

> [!TIP]
> If you need this feature, **we strongly recommend that a Nuxeo Partner or your dev team forks the code
> and takes ownership** (tuning, maintenance, support).

## License

[Apache License, Version 2.0](http://www.apache.org/licenses/LICENSE-2.0)

## About Nuxeo

[Nuxeo](https://www.hyland.com/en/products/nuxeo-platform), developed by [Hyland](https://www.hyland.com),
is a Content Services platform. It provides an easy-to-use, highly customizable and extensible
architecture for building content-centric applications.
