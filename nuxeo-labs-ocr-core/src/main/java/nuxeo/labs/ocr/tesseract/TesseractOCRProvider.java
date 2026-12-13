/*
 * (C) Copyright 2026 Nuxeo (http://nuxeo.com/) and others.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Contributors:
 *     Thibaud Arguillere
 *     (Code initially generated with the help of Claude Code)
 */
package nuxeo.labs.ocr.tesseract;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.nuxeo.common.Environment;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.Blobs;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.ecm.platform.commandline.executor.api.CmdParameters;
import org.nuxeo.ecm.platform.commandline.executor.api.CommandLineExecutorService;
import org.nuxeo.ecm.platform.commandline.executor.api.CommandNotAvailable;
import org.nuxeo.ecm.platform.commandline.executor.api.ExecResult;
import org.nuxeo.ecm.platform.mimetype.interfaces.MimetypeRegistry;
import org.nuxeo.runtime.api.Framework;

import nuxeo.labs.ocr.OCROptions;
import nuxeo.labs.ocr.OCRProvider;
import nuxeo.labs.ocr.OCRResult;

/**
 * {@link OCRProvider} running the {@code tesseract} command line, which must be installed on the Nuxeo server.
 * <p>
 * The content of an image must match its type. A PDF is first rasterized, one image per page, with {@code pdftoppm}
 * (poppler-utils, part of the Nuxeo Docker image), and a TIFF is split, one image per page, with ImageMagick (also part
 * of the image). Tesseract always reads a list of images written by this provider, never the caller's file itself.
 * <p>
 * No page image sent to Tesseract exceeds {@link #PROP_MAX_PIXELS}: a larger PDF page is rasterized at a lower dpi,
 * a larger image or TIFF page is downscaled with ImageMagick first.
 * <p>
 * The pages are processed by chunks of {@link #PROP_CHUNK_PAGES} pages, up to {@link #PROP_MAX_PAGES} and to the
 * limits of the call: the texts of the chunks are appended, and their searchable PDFs, on request, are merged with
 * {@code pdfunite} (poppler-utils). With a time limit, no chunk is started that is not expected to end in time.
 * <p>
 * The commands are declared in {@code OSGI-INF/ocr-tesseract-contrib.xml} and can be overridden there. The
 * configuration is read from nuxeo.conf at each call, see the {@code PROP_} constants.
 *
 * @since 2025.1
 */
public class TesseractOCRProvider implements OCRProvider {

    private static final Logger log = LogManager.getLogger(TesseractOCRProvider.class);

    public static final String NAME = "tesseract";

    /** Default language(s), in the Tesseract syntax: codes joined with "+". */
    public static final String PROP_LANGUAGES = "nuxeo.labs.ocr.tesseract.languages";

    public static final String DEFAULT_LANGUAGES = "eng+fra";

    /** Folder holding the .traineddata files. When not set, Tesseract uses its own default folder. */
    public static final String PROP_DATA_DIR = "nuxeo.labs.ocr.tesseractdata.dir";

    /** Resolution used to rasterize the PDF pages. */
    public static final String PROP_DPI = "nuxeo.labs.ocr.tesseract.dpi";

    public static final int DEFAULT_DPI = 300;

    protected static final int MIN_DPI = 72;

    protected static final int MAX_DPI = 600;

    /**
     * Highest {@code dpi} accepted from the {@link OCROptions#parameters()} of a caller (an operation, for example):
     * the pixels, the disk space and the time of an OCR grow with its square. {@link #PROP_DPI} is not bound by it.
     */
    public static final String PROP_MAX_DPI = "nuxeo.labs.ocr.tesseract.max.dpi";

    public static final int DEFAULT_MAX_DPI = 400;

    /** Tesseract page segmentation mode. */
    public static final String PROP_PSM = "nuxeo.labs.ocr.tesseract.psm";

    public static final int DEFAULT_PSM = 3;

    /** Maximum number of PDF or TIFF pages to OCR, 0 for no limit. */
    public static final String PROP_MAX_PAGES = "nuxeo.labs.ocr.tesseract.max.pages";

    public static final int DEFAULT_MAX_PAGES = 200;

    /** Number of pages rasterized and OCRed at a time: the disk space used is bounded by this number of pages. */
    public static final String PROP_CHUNK_PAGES = "nuxeo.labs.ocr.tesseract.chunk.pages";

    public static final int DEFAULT_CHUNK_PAGES = 10;

    /**
     * Maximum number of pixels of a page image sent to Tesseract, 0 for no limit. A larger PDF page is rasterized at a
     * lower dpi, a larger image is downscaled first.
     */
    public static final String PROP_MAX_PIXELS = "nuxeo.labs.ocr.tesseract.max.pixels";

    public static final long DEFAULT_MAX_PIXELS = 50_000_000L;

    /** Names of the provider-specific parameters accepted in {@link OCROptions#parameters()}. */
    public static final String PARAM_DPI = "dpi";

    public static final String PARAM_PSM = "psm";

    public static final String CMD_TESSERACT = "ocr-tesseract";

    public static final String CMD_LIST_LANGS = "ocr-tesseract-list-langs";

    public static final String CMD_PDFTOPPM = "ocr-pdftoppm";

    public static final String CMD_TIFF_SPLIT = "ocr-tiff-split";

    public static final String CMD_PDFINFO = "ocr-pdfinfo";

    public static final String CMD_TIFF_PAGES = "ocr-tiff-pages";

    public static final String CMD_PDFUNITE = "ocr-pdfunite";

    public static final String CMD_PDF_BOXES = "ocr-pdfinfo-boxes";

    public static final String CMD_IMAGE_SIZE = "ocr-image-size";

    public static final String CMD_IMAGE_RESIZE = "ocr-image-resize";

    protected static final String TIFF_MIMETYPE = "image/tiff";

    // Line of the pdfinfo output giving the number of pages
    protected static final Pattern PDFINFO_PAGES = Pattern.compile("Pages:\\s+(\\d{1,9})\\s*");

    // Line of the pdfinfo -box output giving the MediaBox of a page: the box pdftoppm renders. The "size" line gives
    // the CropBox, which can be much smaller
    protected static final Pattern PDFINFO_MEDIABOX = Pattern.compile(
            "Page\\s+(\\d{1,9})\\s+MediaBox:\\s+(-?[\\d.]+)\\s+(-?[\\d.]+)\\s+(-?[\\d.]+)\\s+(-?[\\d.]+)\\s*");

    // ImageMagick prints the number of pages once per page
    protected static final Pattern TIFF_PAGES = Pattern.compile("\\s*(\\d{1,9})\\s*");

    // Line of the ocr-image-size output: width, height, horizontal and vertical density, density units
    protected static final Pattern IMAGE_SIZE = Pattern.compile(
            "\\s*(\\d{1,9}) (\\d{1,9}) ([\\d.eE+-]+) ([\\d.eE+-]+) (\\w+)\\s*");

    // Image type -> ImageMagick coder, put before the path so that ImageMagick reads nothing but this type
    protected static final Map<String, String> CODERS = Map.of("image/png", "png", "image/jpeg", "jpeg", TIFF_MIMETYPE,
            "tiff", "image/bmp", "bmp");

    // Mime type -> file extension given to the source file
    protected static final Map<String, String> SUPPORTED = Map.of(MimetypeRegistry.PDF_MIMETYPE, "pdf", "image/png",
            "png", "image/jpeg", "jpg", TIFF_MIMETYPE, "tif", "image/bmp", "bmp");

    // Image type -> accepted signatures (first bytes, in hex). Tesseract reads a file it does not recognize as an image
    // as a list of image paths to OCR: the content of an image is checked before anything runs.
    protected static final Map<String, List<String>> SIGNATURES = Map.of("image/png", List.of("89504e470d0a1a0a"),
            "image/jpeg", List.of("ffd8ff"), TIFF_MIMETYPE, List.of("49492a00", "4d4d002a"), "image/bmp",
            List.of("424d"));

    // Length of the longest signature, in bytes
    protected static final int SIGNATURE_LENGTH = 8;

    protected static final Map<String, String> EXTENSIONS = Map.of("pdf", MimetypeRegistry.PDF_MIMETYPE, "png",
            "image/png", "jpg", "image/jpeg", "jpeg", "image/jpeg", "tif", "image/tiff", "tiff", "image/tiff", "bmp",
            "image/bmp");

    // A Tesseract language is a traineddata file name, possibly in a sub-folder (script/Latin).
    // Anything else is rejected: the value ends up on a command line and in a file path.
    protected static final Pattern LANGUAGE_PATTERN = Pattern.compile("[A-Za-z0-9_]+(/[A-Za-z0-9_]+)?");

    protected static final int SC_BAD_REQUEST = 400;

    protected static final int SC_PAYLOAD_TOO_LARGE = 413;

    @Override
    public boolean isAvailable() {
        return Framework.getService(CommandLineExecutorService.class)
                        .getCommandAvailability(CMD_TESSERACT)
                        .isAvailable();
    }

    @Override
    public String getDefaultLanguages() {
        return StringUtils.defaultIfBlank(Framework.getProperty(PROP_LANGUAGES), DEFAULT_LANGUAGES).strip();
    }

    @Override
    public List<String> getSupportedMimeTypes() {
        return SUPPORTED.keySet().stream().sorted().toList();
    }

    @Override
    public List<String> getAvailableLanguages() {
        var params = new CmdParameters();
        params.addNamedParameter("options", dataDirOptions());
        ExecResult result;
        try {
            result = Framework.getService(CommandLineExecutorService.class).execCommand(CMD_LIST_LANGS, params);
        } catch (CommandNotAvailable e) {
            log.debug("Tesseract is not available", e);
            return List.of();
        }
        if (!result.isSuccessful()) {
            log.warn("Cannot list the Tesseract languages: {}", () -> result.getError().getMessage());
            return List.of();
        }
        // The first line is a title ("List of available languages (3):"), the others are one language each
        return result.getOutput()
                     .stream()
                     .map(String::strip)
                     .filter(line -> LANGUAGE_PATTERN.matcher(line).matches())
                     .sorted()
                     .toList();
    }

    /**
     * What an OCR call works on, shared by all its chunks.
     *
     * @param input the source file
     * @param workDir the work folder of the call, deleted at the end
     * @param maxPixels the maximum number of pixels of a page image, 0 for no limit
     */
    protected record Job(Path input, String mimeType, String languages, int dpi, int psm, boolean searchablePdf,
            Path workDir, long maxPixels) {
    }

    /**
     * Size of an image, as read by {@link #CMD_IMAGE_SIZE}, and its density in its own units.
     */
    protected record ImageSize(long width, long height, double xDensity, double yDensity, String units) {

        long pixels() {
            return width * height;
        }
    }

    @Override
    public OCRResult ocr(Blob blob, OCROptions options) {
        long start = System.currentTimeMillis();
        String mimeType = resolveMimeType(blob);
        checkContent(blob, mimeType);
        String languages = resolveLanguages(options.languages());
        int dpi = intSetting(options, PARAM_DPI, PROP_DPI, DEFAULT_DPI, MIN_DPI, MAX_DPI);
        int maxDpi = maxDpi();
        if (dpi > maxDpi && StringUtils.isNotBlank(options.parameters().get(PARAM_DPI))) {
            throw new NuxeoException("The OCR parameter " + PARAM_DPI + " must not exceed " + maxDpi + " ("
                    + PROP_MAX_DPI + "): " + dpi, SC_BAD_REQUEST);
        }
        int psm = intSetting(options, PARAM_PSM, PROP_PSM, DEFAULT_PSM, 0, 13);
        int chunkPages = chunkPages();

        Path workDir = null;
        try (var source = blob.getCloseableFile("." + SUPPORTED.get(mimeType))) {
            workDir = Files.createTempDirectory(Environment.getDefault().getTemp().toPath(), "nxocr-");
            var job = new Job(source.getFile().toPath(), mimeType, languages, dpi, psm, options.searchablePdf(),
                    workDir, maxPixels());
            int total = countPages(job);
            int maxPages = maxPages(options);
            int toProcess = maxPages > 0 ? Math.min(total, maxPages) : total;
            if (job.searchablePdf() && toProcess < total) {
                throw new NuxeoException("Cannot make a searchable PDF of the blob " + blob.getFilename() + ": "
                        + total + " pages, more than the limit of " + toProcess, SC_PAYLOAD_TOO_LARGE);
            }
            long deadline = deadline(start, options.timeLimit());

            /*
             * The pages are rasterized and OCRed by chunks: the work folder never holds more than one chunk of page
             * images. The text of each chunk is appended, the searchable PDF of each chunk is kept aside and the
             * parts are merged at the end.
             */
            var text = new StringBuilder();
            var parts = new ArrayList<Path>();
            int done = 0;
            boolean failed = false;
            long chunksStart = System.currentTimeMillis();
            while (done < toProcess) {
                // Fails as soon as the first page tells the PDF cannot be complete in time, not at the timeout
                if (job.searchablePdf() && deadline != Long.MAX_VALUE && done > 0
                        && pagesInTime(done, chunksStart, deadline) < toProcess - done) {
                    throw new NuxeoException("Cannot make a searchable PDF of the blob " + blob.getFilename()
                            + " in time: " + total + " pages", SC_PAYLOAD_TOO_LARGE);
                }
                int size = nextChunkSize(chunkPages, toProcess - done, done, chunksStart, deadline);
                if (size == 0) {
                    log.debug("OCR stopped by the time limit after page {} of {} for the blob: {}", done, total,
                            blob.getFilename());
                    break;
                }
                int last = done + size;
                try {
                    text.append(ocrChunk(job, done + 1, last, parts));
                } catch (NuxeoException | IOException e) {
                    // The text of the pages already OCRed is kept, flagged as failed: a caller may try again. A
                    // searchable PDF must not miss pages in the middle of the document: it fails
                    if (done == 0 || job.searchablePdf()) {
                        throw e;
                    }
                    log.warn("OCR stopped after page {} of {} for the blob: {}", done, total, blob.getFilename(), e);
                    failed = true;
                    break;
                }
                done = last;
            }
            // Tesseract ends each page with a form feed, which is not a valid XML character
            String result = text.toString().replace('\f', '\n').strip();
            Blob pdf = job.searchablePdf() ? mergeParts(parts, job, blob) : null;
            return new OCRResult(NAME, languages, result, pdf, done, System.currentTimeMillis() - start,
                    done < total, failed);
        } catch (IOException e) {
            throw new NuxeoException("OCR failed for blob: " + blob.getFilename(), e);
        } finally {
            if (workDir != null) {
                FileUtils.deleteQuietly(workDir.toFile());
            }
        }
    }

    /**
     * @return the number of pages of the next chunk, 0 to stop. With a time limit, the first chunk is a single page,
     *         and the next ones hold only the pages expected to end in time, from the average time of the pages done
     */
    protected int nextChunkSize(int chunkPages, int left, int done, long chunksStart, long deadline) {
        int size = Math.min(chunkPages, left);
        if (deadline == Long.MAX_VALUE) {
            return size;
        }
        if (done == 0) {
            return 1;
        }
        return (int) Math.min(size, pagesInTime(done, chunksStart, deadline));
    }

    /**
     * @return the number of pages expected to end before the deadline, from the average time of the pages done
     */
    protected long pagesInTime(int done, long chunksStart, long deadline) {
        long now = System.currentTimeMillis();
        long perPage = Math.max(1, (now - chunksStart) / done);
        return Math.max(0, (deadline - now) / perPage);
    }

    /**
     * @return the time, in milliseconds, after which no new page is started, {@link Long#MAX_VALUE} for no limit
     */
    protected static long deadline(long start, Duration timeLimit) {
        if (timeLimit == null) {
            return Long.MAX_VALUE;
        }
        try {
            return Math.addExact(start, timeLimit.toMillis());
        } catch (ArithmeticException e) {
            return Long.MAX_VALUE;
        }
    }

    /**
     * @return the number of pages of the source: from pdfinfo for a PDF, from ImageMagick for a TIFF, 1 otherwise
     */
    protected int countPages(Job job) {
        String command;
        Pattern pattern;
        switch (job.mimeType()) {
            case MimetypeRegistry.PDF_MIMETYPE -> {
                command = CMD_PDFINFO;
                pattern = PDFINFO_PAGES;
            }
            case TIFF_MIMETYPE -> {
                command = CMD_TIFF_PAGES;
                pattern = TIFF_PAGES;
            }
            default -> {
                return 1;
            }
        }
        var params = new CmdParameters();
        params.addNamedParameter("inputFilePath", job.input().toString());
        List<String> output = exec(command, params).getOutput();
        int pages = output.stream()
                          .map(pattern::matcher)
                          .filter(Matcher::matches)
                          .findFirst()
                          .map(m -> Integer.parseInt(m.group(1)))
                          .orElse(0);
        if (pages <= 0) {
            log.debug("Output of {}: {}", command, output);
            throw new NuxeoException("Cannot read the number of pages of the file, command: " + command);
        }
        return pages;
    }

    /**
     * OCRs the pages {@code first} to {@code last} (1-based, inclusive) in a folder of their own, deleted at the end.
     * When a searchable PDF is requested, the PDF of these pages is moved to the work folder and added to
     * {@code parts}.
     *
     * @return the text of Tesseract, each page followed by a form feed
     */
    protected String ocrChunk(Job job, int first, int last, List<Path> parts) throws IOException {
        Path chunkDir = Files.createDirectory(job.workDir().resolve("chunk-" + first));
        try {
            List<Path> pages = switch (job.mimeType()) {
                case MimetypeRegistry.PDF_MIMETYPE -> rasterize(job, chunkDir, first, last);
                default -> prepareImages(job, chunkDir, first, last);
            };
            // Tesseract reads the listed images as a single multi-page document. It always gets a list written here:
            // the caller's bytes are never read as a list
            Path list = writeImageList(pages, chunkDir);
            runTesseract(list, chunkDir.resolve("result"), job.languages(), job.psm(), job.searchablePdf());
            if (job.searchablePdf()) {
                Path pdf = chunkDir.resolve("result.pdf");
                if (!Files.exists(pdf)) {
                    throw new NuxeoException("Tesseract did not produce the searchable PDF");
                }
                parts.add(Files.move(pdf, job.workDir().resolve("part-%06d.pdf".formatted(first))));
            }
            Path textFile = chunkDir.resolve("result.txt");
            String text = Files.exists(textFile) ? Files.readString(textFile, StandardCharsets.UTF_8) : "";
            // Keeps the last page of this chunk apart from the first page of the next one
            return text.endsWith("\f") ? text : text + "\f";
        } finally {
            FileUtils.deleteQuietly(chunkDir.toFile());
        }
    }

    /**
     * Converts the pages {@code first} to {@code last} of the PDF to one image per page. A page whose image would
     * exceed {@link Job#maxPixels()} at the dpi of the job is rasterized at a lower dpi. The pages with the same dpi in
     * a row are rasterized together.
     *
     * @return the images, in page order
     */
    protected List<Path> rasterize(Job job, Path dir, int first, int last) throws IOException {
        int[] dpis = pageDpis(job, first, last);
        int runStart = first;
        for (int page = first; page <= last; page++) {
            int dpi = dpis[page - first];
            if (page == last || dpis[page + 1 - first] != dpi) {
                rasterize(job, dir, runStart, page, dpi);
                runStart = page + 1;
            }
        }
        return listPages(dir, "PDF");
    }

    protected void rasterize(Job job, Path dir, int first, int last, int dpi) {
        var params = new CmdParameters();
        params.addNamedParameter("dpi", String.valueOf(dpi));
        params.addNamedParameter("firstPage", String.valueOf(first));
        params.addNamedParameter("lastPage", String.valueOf(last));
        // Tesseract embeds JPEG as is in its PDF output, where PNG pages would make a huge file
        params.addNamedParameter("imageFormat", job.searchablePdf() ? "jpeg" : "png");
        params.addNamedParameter("inputFilePath", job.input().toString());
        // pdftoppm appends the page number, zero-padded to a common width, to the prefix of the run: the name order is
        // the page order
        params.addNamedParameter("outputPrefix", dir.resolve(pagePrefix(first)).toString());
        exec(CMD_PDFTOPPM, params);
    }

    /**
     * @return the dpi of each page from {@code first} to {@code last}: the dpi of the job, or the highest lower dpi
     *         that keeps the page image within {@link Job#maxPixels()}
     */
    protected int[] pageDpis(Job job, int first, int last) {
        int[] dpis = new int[last - first + 1];
        Arrays.fill(dpis, job.dpi());
        if (job.maxPixels() <= 0) {
            return dpis;
        }
        var params = new CmdParameters();
        params.addNamedParameter("firstPage", String.valueOf(first));
        params.addNamedParameter("lastPage", String.valueOf(last));
        params.addNamedParameter("inputFilePath", job.input().toString());
        List<String> output = exec(CMD_PDF_BOXES, params).getOutput();
        var found = new boolean[dpis.length];
        for (String line : output) {
            Matcher m = PDFINFO_MEDIABOX.matcher(line);
            if (!m.matches()) {
                continue;
            }
            int page = Integer.parseInt(m.group(1));
            if (page < first || page > last) {
                continue;
            }
            double width = Math.abs(Double.parseDouble(m.group(4)) - Double.parseDouble(m.group(2)));
            double height = Math.abs(Double.parseDouble(m.group(5)) - Double.parseDouble(m.group(3)));
            int dpi = fitDpi(width, height, job.dpi(), job.maxPixels());
            if (dpi < 1) {
                throw new NuxeoException("The page " + page + " of the PDF is too large to OCR: " + width + " x "
                        + height + " pts, " + PROP_MAX_PIXELS + ": " + job.maxPixels(), SC_PAYLOAD_TOO_LARGE);
            }
            if (dpi < job.dpi()) {
                log.info("Page {} of the PDF ({} x {} pts) rasterized at {} dpi instead of {}, {}: {}", page, width,
                        height, dpi, job.dpi(), PROP_MAX_PIXELS, job.maxPixels());
            }
            dpis[page - first] = dpi;
            found[page - first] = true;
        }
        for (int i = 0; i < found.length; i++) {
            if (!found[i]) {
                log.debug("Output of {}: {}", CMD_PDF_BOXES, output);
                throw new NuxeoException("Cannot read the size of the page " + (first + i) + " of the PDF, command: "
                        + CMD_PDF_BOXES);
            }
        }
        return dpis;
    }

    /**
     * @return {@code dpi} when the page fits in {@code maxPixels} at this dpi, else the highest dpi that fits, 0 when
     *         none does
     */
    protected static int fitDpi(double width, double height, int dpi, long maxPixels) {
        if (pdfPixels(width, height, dpi) <= maxPixels) {
            return dpi;
        }
        int fit = (int) Math.min(dpi - 1, Math.floor(72 * Math.sqrt(maxPixels / (width * height))));
        while (fit >= 1 && pdfPixels(width, height, fit) > maxPixels) {
            fit--;
        }
        return Math.max(0, fit);
    }

    /**
     * @return the number of pixels of the image of a page rasterized by pdftoppm, which rounds each side up
     */
    protected static double pdfPixels(double width, double height, int dpi) {
        return Math.ceil(width * dpi / 72) * Math.ceil(height * dpi / 72);
    }

    /**
     * Returns the images of the pages {@code first} to {@code last} of a source image. A TIFF is split, one image per
     * page: Tesseract reads only the first page of a TIFF named in a list. Another image is used as is. A page larger
     * than {@link Job#maxPixels()} is downscaled to an image of its own.
     *
     * @return the images, in page order
     */
    protected List<Path> prepareImages(Job job, Path dir, int first, int last) throws IOException {
        boolean tiff = TIFF_MIMETYPE.equals(job.mimeType());
        if (job.maxPixels() <= 0) {
            return tiff ? splitTiff(job, dir, first, last) : List.of(job.input());
        }
        List<ImageSize> sizes = imageSizes(job, first, last);
        if (!tiff) {
            ImageSize size = sizes.get(0);
            return size.pixels() <= job.maxPixels() ? List.of(job.input()) : List.of(resize(job, dir, 1, size));
        }
        // The pages that fit in a row are split together
        int runStart = first;
        for (int page = first; page <= last; page++) {
            ImageSize size = sizes.get(page - first);
            if (size.pixels() > job.maxPixels()) {
                if (runStart < page) {
                    runTiffSplit(job, dir, runStart, page - 1);
                }
                resize(job, dir, page, size);
                runStart = page + 1;
            }
        }
        if (runStart <= last) {
            runTiffSplit(job, dir, runStart, last);
        }
        return listPages(dir, "TIFF");
    }

    /**
     * @return the size of each page from {@code first} to {@code last}, read without decoding the pixels
     */
    protected List<ImageSize> imageSizes(Job job, int first, int last) {
        var params = new CmdParameters();
        params.addNamedParameter("imageType", CODERS.get(job.mimeType()));
        params.addNamedParameter("inputFilePath", job.input().toString());
        // ImageMagick fails to ping a TIFF from a frame other than the first one: the frames before the chunk are
        // pinged too, only their header is read
        params.addNamedParameter("frames", frames(1, last));
        List<String> output = exec(CMD_IMAGE_SIZE, params).getOutput();
        var sizes = new ArrayList<ImageSize>();
        for (String line : output) {
            Matcher m = IMAGE_SIZE.matcher(line);
            if (m.matches()) {
                sizes.add(new ImageSize(Long.parseLong(m.group(1)), Long.parseLong(m.group(2)),
                        parseDensity(m.group(3)), parseDensity(m.group(4)), m.group(5)));
            }
        }
        if (sizes.size() != last) {
            log.debug("Output of {}: {}", CMD_IMAGE_SIZE, output);
            throw new NuxeoException("Cannot read the size of the image, command: " + CMD_IMAGE_SIZE);
        }
        return sizes.subList(first - 1, last);
    }

    protected static double parseDensity(String value) {
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Downscales the page {@code page} (1-based) of the source image to fit in {@link Job#maxPixels()}. The density
     * is scaled too, so that the page keeps its physical size in a searchable PDF.
     *
     * @return the downscaled image, written to {@code dir}
     */
    protected Path resize(Job job, Path dir, int page, ImageSize size) {
        long[] fit = fitSize(size.width(), size.height(), job.maxPixels());
        var options = new ArrayList<>(List.of("-resize", fit[0] + "x" + fit[1] + "!"));
        double scale = (double) fit[0] / size.width();
        if (!"Undefined".equals(size.units()) && size.xDensity() > 0 && size.yDensity() > 0) {
            options.addAll(List.of("-density", "%.4fx%.4f".formatted(Locale.ROOT, size.xDensity() * scale,
                    size.yDensity() * scale)));
        }
        log.info("Page {} of the image ({} x {} pixels) downscaled to {} x {}, {}: {}", page, size.width(),
                size.height(), fit[0], fit[1], PROP_MAX_PIXELS, job.maxPixels());
        // Same formats as for a PDF, see rasterize
        Path output = dir.resolve(pagePrefix(page) + (job.searchablePdf() ? ".jpg" : ".png"));
        var params = new CmdParameters();
        params.addNamedParameter("tempDir", dir.toString());
        params.addNamedParameter("imageType", CODERS.get(job.mimeType()));
        params.addNamedParameter("inputFilePath", job.input().toString());
        params.addNamedParameter("frames", frames(page, page));
        params.addNamedParameter("options", options);
        params.addNamedParameter("outputFilePath", output.toString());
        exec(CMD_IMAGE_RESIZE, params);
        return output;
    }

    /**
     * @return the largest width and height with the ratio of the image (rounded down) whose product does not exceed
     *         {@code maxPixels}
     */
    protected static long[] fitSize(long width, long height, long maxPixels) {
        double scale = Math.sqrt((double) maxPixels / ((double) width * height));
        long fitWidth = Math.max(1, (long) Math.floor(width * scale));
        long fitHeight = Math.max(1, (long) Math.floor(height * scale));
        while (fitWidth * fitHeight > maxPixels) {
            if (fitWidth >= fitHeight) {
                fitWidth--;
            } else {
                fitHeight--;
            }
        }
        return new long[] { fitWidth, fitHeight };
    }

    /**
     * @return the ImageMagick frame range (0-based) of the pages {@code first} to {@code last} (1-based)
     */
    protected static String frames(int first, int last) {
        return "[" + (first - 1) + "-" + (last - 1) + "]";
    }

    /**
     * @return the prefix of the image file(s) of the pages starting at {@code page}: their name order is the page order
     */
    protected static String pagePrefix(int page) {
        return "page-%06d".formatted(page);
    }

    /**
     * Splits the pages {@code first} to {@code last} of the TIFF into one image per page, with ImageMagick.
     *
     * @return the images, in page order
     */
    protected List<Path> splitTiff(Job job, Path dir, int first, int last) throws IOException {
        runTiffSplit(job, dir, first, last);
        return listPages(dir, "TIFF");
    }

    protected void runTiffSplit(Job job, Path dir, int first, int last) {
        // Same formats as for a PDF, see rasterize
        String extension = job.searchablePdf() ? "jpg" : "png";
        var params = new CmdParameters();
        params.addNamedParameter("tempDir", dir.toString());
        params.addNamedParameter("inputFilePath", job.input().toString());
        params.addNamedParameter("pages", frames(first, last));
        params.addNamedParameter("outputPattern", dir.resolve(pagePrefix(first) + "-%06d." + extension).toString());
        exec(CMD_TIFF_SPLIT, params);
    }

    /**
     * @return the searchable PDF: the single part as is, or all the parts merged with pdfunite
     */
    protected Blob mergeParts(List<Path> parts, Job job, Blob source) throws IOException {
        Path pdf;
        if (parts.size() == 1) {
            pdf = parts.get(0);
        } else {
            pdf = job.workDir().resolve("result.pdf");
            var params = new CmdParameters();
            params.addNamedParameter("inputFiles", parts.stream().map(Path::toString).toList());
            params.addNamedParameter("outputFilePath", pdf.toString());
            exec(CMD_PDFUNITE, params);
        }
        return toPdfBlob(pdf, source);
    }

    /**
     * @return the page images written to the folder, sorted by name
     */
    protected List<Path> listPages(Path dir, String type) throws IOException {
        List<Path> pages;
        try (Stream<Path> files = Files.list(dir)) {
            pages = files.filter(p -> p.getFileName().toString().startsWith("page-"))
                         .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                         .toList();
        }
        if (pages.isEmpty()) {
            throw new NuxeoException("The " + type + " has no page to OCR");
        }
        return pages;
    }

    /**
     * Writes the text file, one path per line, that Tesseract reads as a single multi-page document.
     */
    protected Path writeImageList(List<Path> images, Path dir) throws IOException {
        List<String> lines = images.stream().map(Path::toString).toList();
        if (lines.stream().anyMatch(line -> line.indexOf('\n') >= 0 || line.indexOf('\r') >= 0)) {
            throw new NuxeoException("Cannot OCR a file whose path holds a line break: " + lines);
        }
        Path list = dir.resolve("pages.txt");
        Files.write(list, lines, StandardCharsets.UTF_8);
        return list;
    }

    protected void runTesseract(Path input, Path outputBase, String languages, int psm, boolean searchablePdf) {
        var options = new ArrayList<>(dataDirOptions());
        options.addAll(List.of("-l", languages, "--psm", String.valueOf(psm)));
        // The output formats ("config files") come last
        options.add("txt");
        if (searchablePdf) {
            options.add("pdf");
        }
        var params = new CmdParameters();
        params.addNamedParameter("inputFilePath", input.toString());
        params.addNamedParameter("outputBasePath", outputBase.toString());
        params.addNamedParameter("options", options);
        exec(CMD_TESSERACT, params);
    }

    protected ExecResult exec(String command, CmdParameters params) {
        ExecResult result;
        try {
            result = Framework.getService(CommandLineExecutorService.class).execCommand(command, params);
        } catch (CommandNotAvailable e) {
            throw new NuxeoException("The command " + command + " is not available: " + e.getInstallMessage(), e);
        }
        if (!result.isSuccessful()) {
            String reason = result.isCommandInTimeout() ? "timed out" : "failed";
            throw new NuxeoException("The command " + command + " " + reason, result.getError());
        }
        return result;
    }

    protected Blob toPdfBlob(Path pdfFile, Blob source) throws IOException {
        if (!Files.exists(pdfFile)) {
            throw new NuxeoException("Tesseract did not produce the searchable PDF");
        }
        // The work folder is deleted at the end of the OCR: move the PDF to a temporary file tracked by Nuxeo
        Blob pdf = Blobs.createBlobWithExtension(".pdf");
        Files.move(pdfFile, pdf.getFile().toPath(), StandardCopyOption.REPLACE_EXISTING);
        pdf.setMimeType(MimetypeRegistry.PDF_MIMETYPE);
        String baseName = StringUtils.defaultIfBlank(FilenameUtils.getBaseName(source.getFilename()), "document");
        pdf.setFilename(baseName + "-ocr.pdf");
        return pdf;
    }

    /**
     * @return the {@code --tessdata-dir} option when a data folder is configured, an empty list otherwise
     */
    protected List<String> dataDirOptions() {
        String dataDir = StringUtils.trimToNull(Framework.getProperty(PROP_DATA_DIR));
        if (dataDir == null) {
            return List.of();
        }
        if (!new File(dataDir).isDirectory()) {
            throw new NuxeoException(PROP_DATA_DIR + " is not a folder: " + dataDir);
        }
        return List.of("--tessdata-dir", dataDir);
    }

    /**
     * @return the supported mime type of the blob, from its mime type or else from its file extension
     */
    protected String resolveMimeType(Blob blob) {
        String mimeType = blob.getMimeType();
        if (mimeType != null && SUPPORTED.containsKey(mimeType)) {
            return mimeType;
        }
        String extension = StringUtils.lowerCase(FilenameUtils.getExtension(blob.getFilename()), Locale.ROOT);
        mimeType = extension == null ? null : EXTENSIONS.get(extension);
        if (mimeType == null) {
            throw new NuxeoException("Tesseract OCR does not support the blob " + blob.getFilename() + " ("
                    + blob.getMimeType() + "). Supported types: " + getSupportedMimeTypes(), SC_BAD_REQUEST);
        }
        return mimeType;
    }

    /**
     * Checks the first bytes of an image match its type. A PDF is not checked: only pdftoppm reads it.
     */
    protected void checkContent(Blob blob, String mimeType) {
        List<String> signatures = SIGNATURES.get(mimeType);
        if (signatures == null) {
            return;
        }
        String head;
        try (InputStream in = blob.getStream()) {
            head = HexFormat.of().formatHex(in.readNBytes(SIGNATURE_LENGTH));
        } catch (IOException e) {
            throw new NuxeoException("Cannot read the blob: " + blob.getFilename(), e);
        }
        if (signatures.stream().noneMatch(head::startsWith)) {
            throw new NuxeoException("The content of the blob " + blob.getFilename() + " is not a valid " + mimeType
                    + " image", SC_BAD_REQUEST);
        }
    }

    /**
     * Checks the languages are well-formed and installed.
     *
     * @param requested the languages asked by the caller, {@code null} or blank for the configured default
     * @return the languages to pass to Tesseract
     */
    protected String resolveLanguages(String requested) {
        String languages = StringUtils.isBlank(requested) ? getDefaultLanguages() : requested.strip();
        String[] codes = languages.split("\\+", -1);
        for (String code : codes) {
            if (!LANGUAGE_PATTERN.matcher(code).matches()) {
                throw new NuxeoException("Invalid OCR language(s): " + languages, SC_BAD_REQUEST);
            }
        }
        List<String> available = getAvailableLanguages();
        // An empty list means Tesseract could not tell: let it report the problem itself
        if (!available.isEmpty()) {
            List<String> missing = Stream.of(codes).filter(code -> !available.contains(code)).toList();
            if (!missing.isEmpty()) {
                throw new NuxeoException("OCR language(s) not installed: " + missing + ". Installed: " + available,
                        SC_BAD_REQUEST);
            }
        }
        return languages;
    }

    /**
     * Reads an integer setting from the call options, else from nuxeo.conf, else the default.
     */
    protected int intSetting(OCROptions options, String parameter, String property, int defaultValue, int min,
            int max) {
        String raw = options.parameters().get(parameter);
        int value;
        if (StringUtils.isBlank(raw)) {
            value = intProperty(property, defaultValue);
        } else {
            try {
                value = Integer.parseInt(raw.strip());
            } catch (NumberFormatException e) {
                throw new NuxeoException("Invalid value for the OCR parameter " + parameter + ": " + raw,
                        SC_BAD_REQUEST);
            }
        }
        if (value < min || value > max) {
            throw new NuxeoException(
                    "The OCR parameter " + parameter + " must be between " + min + " and " + max + ": " + value,
                    SC_BAD_REQUEST);
        }
        return value;
    }

    protected int maxPages() {
        return Math.max(0, intProperty(PROP_MAX_PAGES, DEFAULT_MAX_PAGES));
    }

    protected int maxDpi() {
        return Math.clamp(intProperty(PROP_MAX_DPI, DEFAULT_MAX_DPI), MIN_DPI, MAX_DPI);
    }

    /**
     * @return the lower of the limit of the call and the limit of nuxeo.conf, 0 when neither is set
     */
    protected int maxPages(OCROptions options) {
        int configured = maxPages();
        int requested = options.maxPages();
        return configured == 0 || requested == 0 ? Math.max(configured, requested) : Math.min(configured, requested);
    }

    protected int chunkPages() {
        return Math.max(1, intProperty(PROP_CHUNK_PAGES, DEFAULT_CHUNK_PAGES));
    }

    protected long maxPixels() {
        String raw = Framework.getProperty(PROP_MAX_PIXELS);
        if (StringUtils.isBlank(raw)) {
            return DEFAULT_MAX_PIXELS;
        }
        try {
            return Math.max(0, Long.parseLong(raw.strip()));
        } catch (NumberFormatException e) {
            log.warn("Invalid value for {}: {}, using {}", PROP_MAX_PIXELS, raw, DEFAULT_MAX_PIXELS);
            return DEFAULT_MAX_PIXELS;
        }
    }

    protected int intProperty(String property, int defaultValue) {
        String raw = Framework.getProperty(property);
        if (StringUtils.isBlank(raw)) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(raw.strip());
        } catch (NumberFormatException e) {
            log.warn("Invalid value for {}: {}, using {}", property, raw, defaultValue);
            return defaultValue;
        }
    }
}
