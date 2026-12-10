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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
 * Images go straight to Tesseract. A PDF is first rasterized, one image per page, with {@code pdftoppm}
 * (poppler-utils, part of the Nuxeo Docker image); Tesseract then reads the list of page images and produces a single
 * text (and, on request, a single searchable PDF).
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

    /** Tesseract page segmentation mode. */
    public static final String PROP_PSM = "nuxeo.labs.ocr.tesseract.psm";

    public static final int DEFAULT_PSM = 3;

    /** Maximum number of PDF pages to OCR, 0 for no limit. */
    public static final String PROP_MAX_PAGES = "nuxeo.labs.ocr.tesseract.max.pages";

    /** Names of the provider-specific parameters accepted in {@link OCROptions#parameters()}. */
    public static final String PARAM_DPI = "dpi";

    public static final String PARAM_PSM = "psm";

    public static final String CMD_TESSERACT = "ocr-tesseract";

    public static final String CMD_LIST_LANGS = "ocr-tesseract-list-langs";

    public static final String CMD_PDFTOPPM = "ocr-pdftoppm";

    // Mime type -> file extension given to the source file
    protected static final Map<String, String> SUPPORTED = Map.of(MimetypeRegistry.PDF_MIMETYPE, "pdf", "image/png",
            "png", "image/jpeg", "jpg", "image/tiff", "tif", "image/bmp", "bmp");

    protected static final Map<String, String> EXTENSIONS = Map.of("pdf", MimetypeRegistry.PDF_MIMETYPE, "png",
            "image/png", "jpg", "image/jpeg", "jpeg", "image/jpeg", "tif", "image/tiff", "tiff", "image/tiff", "bmp",
            "image/bmp");

    // A Tesseract language is a traineddata file name, possibly in a sub-folder (script/Latin).
    // Anything else is rejected: the value ends up on a command line and in a file path.
    protected static final Pattern LANGUAGE_PATTERN = Pattern.compile("[A-Za-z0-9_]+(/[A-Za-z0-9_]+)?");

    protected static final int SC_BAD_REQUEST = 400;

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

    @Override
    public OCRResult ocr(Blob blob, OCROptions options) {
        long start = System.currentTimeMillis();
        String mimeType = resolveMimeType(blob);
        String languages = resolveLanguages(options.languages());
        int dpi = intSetting(options, PARAM_DPI, PROP_DPI, DEFAULT_DPI, 72, 600);
        int psm = intSetting(options, PARAM_PSM, PROP_PSM, DEFAULT_PSM, 0, 13);

        Path workDir = null;
        try (var source = blob.getCloseableFile("." + SUPPORTED.get(mimeType))) {
            workDir = Files.createTempDirectory(Environment.getDefault().getTemp().toPath(), "nxocr-");
            Path input = source.getFile().toPath();
            int pageCount = 1;
            if (MimetypeRegistry.PDF_MIMETYPE.equals(mimeType)) {
                List<Path> pages = rasterize(input, workDir, dpi, options.searchablePdf());
                pageCount = pages.size();
                // Tesseract reads a text file listing the images as a single multi-page document
                input = workDir.resolve("pages.txt");
                Files.write(input, pages.stream().map(Path::toString).toList(), StandardCharsets.UTF_8);
            }
            Path outputBase = workDir.resolve("result");
            runTesseract(input, outputBase, languages, psm, options.searchablePdf());

            Path textFile = workDir.resolve("result.txt");
            // Tesseract separates the pages with a form feed, which is not a valid XML character
            String text = Files.exists(textFile)
                    ? Files.readString(textFile, StandardCharsets.UTF_8).replace('\f', '\n').strip()
                    : "";
            Blob pdf = options.searchablePdf() ? toPdfBlob(workDir.resolve("result.pdf"), blob) : null;
            return new OCRResult(NAME, languages, text, pdf, pageCount, System.currentTimeMillis() - start);
        } catch (IOException e) {
            throw new NuxeoException("OCR failed for blob: " + blob.getFilename(), e);
        } finally {
            if (workDir != null) {
                FileUtils.deleteQuietly(workDir.toFile());
            }
        }
    }

    /**
     * Converts the PDF to one image per page.
     *
     * @return the images, in page order
     */
    protected List<Path> rasterize(Path pdf, Path workDir, int dpi, boolean forPdfOutput) throws IOException {
        int maxPages = Math.max(0, intProperty(PROP_MAX_PAGES, 0));
        // Tesseract embeds JPEG as is in its PDF output, where PNG pages would make a huge file
        String format = forPdfOutput ? "jpeg" : "png";
        var params = new CmdParameters();
        params.addNamedParameter("dpi", String.valueOf(dpi));
        // For pdftoppm, a last page of 0 means "up to the end"
        params.addNamedParameter("lastPage", String.valueOf(maxPages));
        params.addNamedParameter("imageFormat", format);
        params.addNamedParameter("inputFilePath", pdf.toString());
        params.addNamedParameter("outputPrefix", workDir.resolve("page").toString());
        exec(CMD_PDFTOPPM, params);

        // pdftoppm zero-pads the page numbers to a common width: the name order is the page order
        List<Path> pages;
        try (Stream<Path> files = Files.list(workDir)) {
            pages = files.filter(p -> p.getFileName().toString().startsWith("page-"))
                         .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                         .toList();
        }
        if (pages.isEmpty()) {
            throw new NuxeoException("The PDF has no page to OCR");
        }
        return pages;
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
