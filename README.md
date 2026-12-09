# Nuxeo Labs OCR

A Nuxeo LTS 2025 plugin that adds OCR to Nuxeo: extract the text of scanned PDFs and images, build searchable PDFs, and (optionally) make scans searchable in the fulltext index.

OCR is exposed as a **service with pluggable providers**. The plugin ships one provider, [Tesseract](https://github.com/tesseract-ocr/tesseract), which is the default. Other OCR engines can be added later, by this plugin or by yours, without changing the operations or the code calling the service.

> [!IMPORTANT]
> Installing the Marketplace package is not enough: **Tesseract must be installed in your Nuxeo Docker image**. A Marketplace package is installed by the `nuxeo` user and cannot install system packages. See [Install Tesseract](#install-tesseract-in-the-nuxeo-docker-image): it is three lines in your Dockerfile.

- [How it Works](#how-it-works)
- [Install Tesseract in the Nuxeo Docker Image](#install-tesseract-in-the-nuxeo-docker-image)
- [Languages](#languages)
- [Configuration](#configuration)
- [Automation Operations](#automation-operations)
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
| `nuxeo.labs.ocr.fulltext.enabled` | `false` | OCR scanned PDFs and images for the fulltext index. See [below](#fulltext-indexing-of-scans). |
| `nuxeo.labs.ocr.fulltext.pdf.min.chars` | `50` | With the fulltext option: a PDF whose text is shorter than this is considered a scan and is OCRed. |

## Automation Operations

The three operations are in the _Conversion_ category.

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

## Fulltext Indexing of Scans

By default, Nuxeo cannot index a scanned PDF or an image: they hold no text. Set this in `nuxeo.conf` to make them searchable:

```properties
nuxeo.labs.ocr.fulltext.enabled=true
```

When enabled, the fulltext extraction of Nuxeo:

- OCRs the **images** (PNG, JPEG, TIFF, BMP).
- Still extracts the text of a **PDF** as usual, and OCRs it only when it finds almost no text (fewer than `nuxeo.labs.ocr.fulltext.pdf.min.chars` characters), which is the case of a scan.

It uses the default provider and its default languages. An OCR failure is logged and never blocks the indexing.

> [!WARNING]
> OCR is CPU-intensive: a page takes about a second or more. With this option, every image and every scanned PDF created or modified is OCRed by the Nuxeo workers. Check the load on your server before enabling it in production, and consider `nuxeo.labs.ocr.tesseract.max.pages`.

A PDF mixing text pages and scanned pages has enough text to be considered a regular PDF: its scanned pages are not OCRed by this option.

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
- **Synchronous.** The operations run the OCR in the calling thread. For large documents or large volumes, call them from an asynchronous event handler or from a bulk action.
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
