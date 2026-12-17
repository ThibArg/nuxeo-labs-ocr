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
package nuxeo.labs.ocr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.awt.Dimension;
import java.io.File;
import java.io.IOException;
import java.io.Serializable;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import javax.imageio.ImageIO;

import jakarta.inject.Inject;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.nuxeo.common.Environment;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.Blobs;
import org.nuxeo.ecm.core.api.CoreSession;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.ecm.core.test.CoreFeature;
import org.nuxeo.ecm.platform.commandline.executor.api.CmdParameters;
import org.nuxeo.ecm.platform.commandline.executor.api.CommandLineExecutorService;
import org.nuxeo.ecm.platform.commandline.executor.api.ExecResult;
import org.nuxeo.runtime.test.runner.Deploy;
import org.nuxeo.runtime.test.runner.Features;
import org.nuxeo.runtime.test.runner.FeaturesRunner;
import org.nuxeo.runtime.test.runner.TransactionalFeature;
import org.nuxeo.runtime.test.runner.WithFrameworkProperty;

import nuxeo.labs.ocr.tesseract.TesseractOCRProvider;

/**
 * Runs the real Tesseract. The tests that need it are skipped when {@code tesseract}, poppler-utils, ImageMagick or
 * the English language are not installed on the machine.
 */
@RunWith(FeaturesRunner.class)
@Features(CoreFeature.class)
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core")
public class TestTesseractOCRProvider {

    protected static final String TEXT_1 = "Nuxeo scanned invoice";

    protected static final String TEXT_2 = "Second page content";

    protected static final String TEXT_3 = "Third page closing";

    @Inject
    protected OCRService ocrService;

    @Inject
    protected CommandLineExecutorService commandLineService;

    @Inject
    protected CoreSession session;

    @Inject
    protected TransactionalFeature txFeature;

    protected OCRProvider provider;

    @Before
    public void setUp() {
        provider = ocrService.getProvider(TesseractOCRProvider.NAME);
    }

    protected void assumeTesseract() {
        assumeTrue("tesseract is not installed", provider.isAvailable());
        for (String command : new String[] { TesseractOCRProvider.CMD_PDFTOPPM, TesseractOCRProvider.CMD_PDFINFO,
                TesseractOCRProvider.CMD_PDFUNITE, TesseractOCRProvider.CMD_PDF_BOXES,
                TesseractOCRProvider.CMD_IMAGE_SIZE }) {
            assumeTrue(command + " is not installed",
                    commandLineService.getCommandAvailability(command).isAvailable());
        }
        assumeTrue("The eng language is not installed", provider.getAvailableLanguages().contains("eng"));
    }

    protected void assumeTiffSplit() {
        assumeTesseract();
        assumeTrue("ImageMagick (magick) is not installed",
                commandLineService.getCommandAvailability(TesseractOCRProvider.CMD_TIFF_SPLIT).isAvailable()
                        && commandLineService.getCommandAvailability(TesseractOCRProvider.CMD_TIFF_PAGES)
                                             .isAvailable());
    }

    /**
     * @return a text file declared as a PNG image, holding the path of a real image of {@link #TEXT_1} written to
     *         {@code target}: Tesseract would OCR that image if it read the file as is
     */
    protected Blob textDeclaredAsImage(Path target) throws IOException {
        Files.write(target, OCRTestUtils.imageBlob(TEXT_1).getByteArray());
        return Blobs.createBlob(target + "\n", "image/png", StandardCharsets.UTF_8.name(), "scan.png");
    }

    protected Path createTempImagePath() throws IOException {
        return Files.createTempFile(Environment.getDefault().getTemp().toPath(), "ocr-target-", ".png");
    }

    @Test
    public void testImage() throws Exception {
        assumeTesseract();
        OCRResult result = provider.ocr(OCRTestUtils.imageBlob(TEXT_1), OCROptions.text("eng"));
        assertTrue(result.text(), result.text().contains(TEXT_1));
        assertEquals(TesseractOCRProvider.NAME, result.provider());
        assertEquals("eng", result.languages());
        assertEquals(1, result.pageCount());
        assertNull(result.searchablePdf());
    }

    @Test
    public void testImageWithoutMimeType() throws Exception {
        assumeTesseract();
        Blob blob = OCRTestUtils.imageBlob(TEXT_1);
        // The type is then found from the file extension
        blob.setMimeType("application/octet-stream");
        assertTrue(provider.ocr(blob, OCROptions.text("eng")).text().contains(TEXT_1));
    }

    @Test
    public void testMimeTypeAliases() throws Exception {
        assumeTesseract();
        // Normalized with the mimetype registry, not found from the file extension: there is none
        Blob jpeg = OCRTestUtils.jpegBlob(TEXT_1);
        jpeg.setMimeType("image/pjpeg");
        jpeg.setFilename("photo");
        assertTrue(provider.ocr(jpeg, OCROptions.text("eng")).text().contains(TEXT_1));
        Blob png = OCRTestUtils.imageBlob(TEXT_1);
        png.setMimeType("Image/PNG; charset=binary");
        png.setFilename("scan");
        assertTrue(provider.ocr(png, OCROptions.text("eng")).text().contains(TEXT_1));
    }

    protected void assumeOrient() {
        assumeTesseract();
        assumeTrue("ImageMagick (magick) is not installed",
                commandLineService.getCommandAvailability(TesseractOCRProvider.CMD_IMAGE_ORIENT).isAvailable());
    }

    protected List<String> commands(List<Exec> execs) {
        return execs.stream().map(Exec::command).toList();
    }

    @Test
    public void testSidewaysPhotoIsTurnedUpright() throws Exception {
        assumeOrient();
        var execs = new ArrayList<Exec>();
        var images = new ArrayList<Dimension>();
        Blob photo = OCRTestUtils.sidewaysPhotoBlob(TEXT_1);
        OCRResult result = recordingProvider(execs, images).ocr(photo, OCROptions.text("eng"));
        assertTrue(result.text(), result.text().contains(TEXT_1));
        // Stored 400 x 1600, sent upright
        assertEquals(List.of(new Dimension(1600, 400)), images);
        assertEquals(List.of(TesseractOCRProvider.CMD_IMAGE_SIZE, TesseractOCRProvider.CMD_IMAGE_ORIENT,
                TesseractOCRProvider.CMD_TESSERACT), commands(execs));

        // Also in a searchable PDF
        result = provider.ocr(photo, OCROptions.searchablePdf("eng"));
        assertTrue(result.text(), result.text().contains(TEXT_1));
        assertEquals(1, OCRTestUtils.pdfPageCount(result.searchablePdf()));
    }

    @Test
    @WithFrameworkProperty(name = TesseractOCRProvider.PROP_MAX_PIXELS, value = "0")
    public void testSidewaysPhotoWithoutMaxPixels() throws Exception {
        assumeOrient();
        var execs = new ArrayList<Exec>();
        var images = new ArrayList<Dimension>();
        // Without a pixel limit, the orientation of a JPEG is still read
        OCRResult result = recordingProvider(execs, images).ocr(OCRTestUtils.sidewaysPhotoBlob(TEXT_1),
                OCROptions.text("eng"));
        assertTrue(result.text(), result.text().contains(TEXT_1));
        assertEquals(List.of(new Dimension(1600, 400)), images);
    }

    @Test
    public void testUprightJpegIsSentAsIs() throws Exception {
        assumeTesseract();
        var execs = new ArrayList<Exec>();
        var images = new ArrayList<Dimension>();
        OCRResult result = recordingProvider(execs, images).ocr(OCRTestUtils.jpegBlob(TEXT_1), OCROptions.text("eng"));
        assertTrue(result.text(), result.text().contains(TEXT_1));
        assertEquals(List.of(TesseractOCRProvider.CMD_IMAGE_SIZE, TesseractOCRProvider.CMD_TESSERACT),
                commands(execs));
    }

    @Test
    public void testScannedPdf() throws Exception {
        assumeTesseract();
        OCRResult result = provider.ocr(OCRTestUtils.scannedPdfBlob(TEXT_1, TEXT_2), OCROptions.text("eng"));
        assertEquals(2, result.pageCount());
        assertFalse(result.truncated());
        assertTrue(result.text(), result.text().contains(TEXT_1));
        assertTrue(result.text(), result.text().contains(TEXT_2));
        // Pages are in order, and separated by line breaks rather than form feeds
        assertTrue(result.text().indexOf(TEXT_1) < result.text().indexOf(TEXT_2));
        assertEquals(-1, result.text().indexOf('\f'));
        // At most one empty line in a row, no space at the end of a line
        assertFalse(result.text(), result.text().contains("\n\n\n"));
        assertFalse(result.text(), Pattern.compile("\\h$", Pattern.MULTILINE).matcher(result.text()).find());
    }

    @Test
    @WithFrameworkProperty(name = TesseractOCRProvider.PROP_MAX_PAGES, value = "1")
    public void testMaxPages() throws Exception {
        assumeTesseract();
        OCRResult result = provider.ocr(OCRTestUtils.scannedPdfBlob(TEXT_1, TEXT_2), OCROptions.text("eng"));
        assertEquals(1, result.pageCount());
        assertTrue(result.truncated());
        assertTrue(result.text(), result.text().contains(TEXT_1));
        assertEquals(-1, result.text().indexOf(TEXT_2));
    }

    @Test
    public void testSearchablePdf() throws Exception {
        assumeTesseract();
        OCRResult result = provider.ocr(OCRTestUtils.scannedPdfBlob(TEXT_1, TEXT_2),
                OCROptions.searchablePdf("eng"));
        assertTrue(result.text(), result.text().contains(TEXT_1));
        Blob pdf = result.searchablePdf();
        assertNotNull(pdf);
        assertEquals("application/pdf", pdf.getMimeType());
        assertEquals("scan-ocr.pdf", pdf.getFilename());
        // The PDF made by Tesseract now has a text layer
        String text = OCRTestUtils.pdfText(pdf);
        assertTrue(text, text.contains(TEXT_1));
        assertTrue(text, text.contains(TEXT_2));
    }

    @Test
    public void testProviderParameters() throws Exception {
        assumeTesseract();
        // psm 6 = a single block of text, at a lower resolution
        var options = new OCROptions("eng", false, Map.of("psm", "6", "dpi", "200"));
        OCRResult result = provider.ocr(OCRTestUtils.scannedPdfBlob(TEXT_1), options);
        assertTrue(result.text(), result.text().contains(TEXT_1));
    }

    @Test
    public void testMultiPageTiff() throws Exception {
        assumeTiffSplit();
        OCRResult result = provider.ocr(OCRTestUtils.tiffBlob(TEXT_1, TEXT_2), OCROptions.searchablePdf("eng"));
        // Every page is OCRed, in order: Tesseract would read only the first page of a TIFF named in its list
        assertEquals(2, result.pageCount());
        assertTrue(result.text(), result.text().contains(TEXT_1));
        assertTrue(result.text(), result.text().contains(TEXT_2));
        assertTrue(result.text().indexOf(TEXT_1) < result.text().indexOf(TEXT_2));
        String pdfText = OCRTestUtils.pdfText(result.searchablePdf());
        assertTrue(pdfText, pdfText.contains(TEXT_2));
    }

    @Test
    @WithFrameworkProperty(name = TesseractOCRProvider.PROP_MAX_PAGES, value = "1")
    public void testMaxPagesTiff() throws Exception {
        assumeTiffSplit();
        OCRResult result = provider.ocr(OCRTestUtils.tiffBlob(TEXT_1, TEXT_2), OCROptions.text("eng"));
        assertEquals(1, result.pageCount());
        assertTrue(result.truncated());
        assertTrue(result.text(), result.text().contains(TEXT_1));
        assertEquals(-1, result.text().indexOf(TEXT_2));
    }

    @Test
    public void testMaxPagesOption() throws Exception {
        assumeTesseract();
        // Lower than the limit of nuxeo.conf (200 by default): the limit of the call wins
        OCRResult result = provider.ocr(OCRTestUtils.scannedPdfBlob(TEXT_1, TEXT_2),
                OCROptions.text("eng").withMaxPages(1));
        assertEquals(1, result.pageCount());
        assertTrue(result.truncated());
        assertEquals(-1, result.text().indexOf(TEXT_2));
    }

    @Test
    @WithFrameworkProperty(name = TesseractOCRProvider.PROP_CHUNK_PAGES, value = "1")
    public void testTimeLimit() throws Exception {
        assumeTesseract();
        Blob blob = OCRTestUtils.scannedPdfBlob(TEXT_1, TEXT_2, TEXT_3);
        // Enough time: all the pages
        OCRResult result = provider.ocr(blob, OCROptions.text("eng").withTimeLimit(Duration.ofMinutes(5)));
        assertEquals(3, result.pageCount());
        assertFalse(result.truncated());
        assertTrue(result.text(), result.text().contains(TEXT_3));

        // The first chunk (one page here) always runs, no other is started after the limit
        result = provider.ocr(blob, OCROptions.text("eng").withTimeLimit(Duration.ofMillis(1)));
        assertEquals(1, result.pageCount());
        assertTrue(result.truncated());
        assertTrue(result.text(), result.text().contains(TEXT_1));
        assertEquals(-1, result.text().indexOf(TEXT_2));
    }

    @Test
    @WithFrameworkProperty(name = TesseractOCRProvider.PROP_CHUNK_PAGES, value = "1")
    public void testChunks() throws Exception {
        assumeTesseract();
        // One page per chunk: three texts appended, three searchable PDFs merged
        OCRResult result = provider.ocr(OCRTestUtils.scannedPdfBlob(TEXT_1, TEXT_2, TEXT_3),
                OCROptions.searchablePdf("eng"));
        assertEquals(3, result.pageCount());
        assertFalse(result.truncated());
        String text = result.text();
        assertTrue(text, text.indexOf(TEXT_1) >= 0 && text.indexOf(TEXT_1) < text.indexOf(TEXT_2)
                && text.indexOf(TEXT_2) < text.indexOf(TEXT_3));
        assertEquals(-1, text.indexOf('\f'));
        assertEquals(3, OCRTestUtils.pdfPageCount(result.searchablePdf()));
        String pdfText = OCRTestUtils.pdfText(result.searchablePdf());
        assertTrue(pdfText, pdfText.indexOf(TEXT_1) >= 0 && pdfText.indexOf(TEXT_1) < pdfText.indexOf(TEXT_2)
                && pdfText.indexOf(TEXT_2) < pdfText.indexOf(TEXT_3));
    }

    @Test
    @WithFrameworkProperty(name = TesseractOCRProvider.PROP_CHUNK_PAGES, value = "2")
    public void testChunksTiff() throws Exception {
        assumeTiffSplit();
        // Two chunks: pages 1-2, then page 3
        OCRResult result = provider.ocr(OCRTestUtils.tiffBlob(TEXT_1, TEXT_2, TEXT_3), OCROptions.text("eng"));
        assertEquals(3, result.pageCount());
        assertFalse(result.truncated());
        String text = result.text();
        assertTrue(text, text.indexOf(TEXT_1) >= 0 && text.indexOf(TEXT_1) < text.indexOf(TEXT_2)
                && text.indexOf(TEXT_2) < text.indexOf(TEXT_3));
    }

    @Test
    @WithFrameworkProperty(name = TesseractOCRProvider.PROP_CHUNK_PAGES, value = "1")
    public void testFailedChunkFailsTheOCR() throws Exception {
        assumeTesseract();
        var runs = new AtomicInteger();
        var failing = new TesseractOCRProvider() {
            @Override
            protected void runTesseract(Path input, Path outputBase, String languages, int psm,
                    boolean searchablePdf) {
                if (runs.incrementAndGet() == 2) {
                    throw new NuxeoException("Second chunk failed");
                }
                super.runTesseract(input, outputBase, languages, psm, searchablePdf);
            }
        };
        Blob blob = OCRTestUtils.scannedPdfBlob(TEXT_1, TEXT_2);
        // No partial text: the failure of a chunk is the failure of the OCR
        var e = assertThrows(NuxeoException.class, () -> failing.ocr(blob, OCROptions.text("eng")));
        assertEquals("Second chunk failed", e.getMessage());
        // Same for a searchable PDF
        runs.set(0);
        e = assertThrows(NuxeoException.class, () -> failing.ocr(blob, OCROptions.searchablePdf("eng")));
        assertEquals("Second chunk failed", e.getMessage());
    }

    @Test
    @WithFrameworkProperty(name = TesseractOCRProvider.PROP_MAX_PAGES, value = "1")
    public void testSearchablePdfOverMaxPagesFails() throws Exception {
        assumeTesseract();
        var runs = new AtomicInteger();
        var counting = countingProvider(runs);
        var e = assertThrows(NuxeoException.class,
                () -> counting.ocr(OCRTestUtils.scannedPdfBlob(TEXT_1, TEXT_2), OCROptions.searchablePdf("eng")));
        assertEquals(413, e.getStatusCode());
        // Known from the page count: no page is OCRed
        assertEquals(0, runs.get());
    }

    @Test
    @WithFrameworkProperty(name = TesseractOCRProvider.PROP_CHUNK_PAGES, value = "1")
    public void testSearchablePdfFailsOnTimeLimit() throws Exception {
        assumeTesseract();
        var runs = new AtomicInteger();
        var counting = countingProvider(runs);
        Blob blob = OCRTestUtils.scannedPdfBlob(TEXT_1, TEXT_2, TEXT_3);
        var e = assertThrows(NuxeoException.class,
                () -> counting.ocr(blob, OCROptions.searchablePdf("eng").withTimeLimit(Duration.ofMillis(1))));
        assertEquals(413, e.getStatusCode());
        // The limit is reached after the first chunk (one page here): no other is started
        assertEquals(1, runs.get());

        // Enough time: complete
        OCRResult result = provider.ocr(blob, OCROptions.searchablePdf("eng").withTimeLimit(Duration.ofMinutes(5)));
        assertEquals(3, result.pageCount());
        assertFalse(result.truncated());
        assertEquals(3, OCRTestUtils.pdfPageCount(result.searchablePdf()));
    }

    protected TesseractOCRProvider countingProvider(AtomicInteger runs) {
        return new TesseractOCRProvider() {
            @Override
            protected void runTesseract(Path input, Path outputBase, String languages, int psm,
                    boolean searchablePdf) {
                runs.incrementAndGet();
                super.runTesseract(input, outputBase, languages, psm, searchablePdf);
            }
        };
    }

    /**
     * A command run by the provider, with its parameters (a list joined with spaces).
     */
    protected record Exec(String command, Map<String, String> params) {
    }

    /**
     * @return a provider recording the commands it runs and the size of each image it sends to Tesseract
     */
    protected TesseractOCRProvider recordingProvider(List<Exec> execs, List<Dimension> images) {
        return new TesseractOCRProvider() {
            @Override
            protected ExecResult exec(String command, CmdParameters params) {
                var values = new HashMap<String, String>();
                params.getParameters()
                      .forEach((name, value) -> values.put(name,
                              value.isMulti() ? String.join(" ", value.getValues()) : value.getValue()));
                execs.add(new Exec(command, values));
                return super.exec(command, params);
            }

            @Override
            protected void runTesseract(Path input, Path outputBase, String languages, int psm,
                    boolean searchablePdf) {
                try {
                    for (String line : Files.readAllLines(input, StandardCharsets.UTF_8)) {
                        var image = ImageIO.read(new File(line));
                        images.add(new Dimension(image.getWidth(), image.getHeight()));
                    }
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                super.runTesseract(input, outputBase, languages, psm, searchablePdf);
            }
        };
    }

    @Test
    @WithFrameworkProperty(name = TesseractOCRProvider.PROP_MAX_PIXELS, value = "3000000")
    public void testOversizedPdfPage() throws Exception {
        assumeTesseract();
        var execs = new ArrayList<Exec>();
        var images = new ArrayList<Dimension>();
        // Page 1: 800 x 200 pts, 3334 x 834 pixels at 300 dpi, within the limit. Page 2: 2400 x 600 pts, 25 million
        // pixels at 300 dpi, though its CropBox (the size printed by pdfinfo) is the one of page 1
        Blob blob = OCRTestUtils.largePagePdfBlob(TEXT_1, TEXT_2, 3);
        var e = assertThrows(NuxeoException.class,
                () -> recordingProvider(execs, images).ocr(blob, OCROptions.text("eng")));
        assertEquals(413, e.getStatusCode());
        // Refused before any page is converted or OCRed, also the page within the limit
        assertTrue(execs.toString(),
                execs.stream()
                     .map(Exec::command)
                     .noneMatch(c -> c.equals(TesseractOCRProvider.CMD_PDFTOPPM)
                             || c.equals(TesseractOCRProvider.CMD_TESSERACT)));

        // At 100 dpi, page 2 is 3334 x 834 pixels: within the limit, the PDF is OCRed
        OCRResult result = provider.ocr(blob,
                new OCROptions("eng", false, Map.of(TesseractOCRProvider.PARAM_DPI, "100")));
        assertEquals(2, result.pageCount());
    }

    @Test
    @WithFrameworkProperty(name = TesseractOCRProvider.PROP_MAX_PIXELS, value = "300000")
    public void testOversizedImage() throws Exception {
        assumeTesseract();
        var execs = new ArrayList<Exec>();
        var images = new ArrayList<Dimension>();
        // 1600 x 400: 640,000 pixels
        Blob blob = OCRTestUtils.imageBlob(TEXT_1);
        var e = assertThrows(NuxeoException.class,
                () -> recordingProvider(execs, images).ocr(blob, OCROptions.text("eng")));
        assertEquals(413, e.getStatusCode());
        // The size is read, nothing is sent to Tesseract
        assertEquals(List.of(TesseractOCRProvider.CMD_IMAGE_SIZE), execs.stream().map(Exec::command).toList());
    }

    @Test
    @WithFrameworkProperty(name = TesseractOCRProvider.PROP_MAX_PIXELS, value = "1000000")
    public void testOversizedTiffPage() throws Exception {
        assumeTiffSplit();
        var execs = new ArrayList<Exec>();
        var images = new ArrayList<Dimension>();
        // Page 2: 2400 x 600, 1.44 million pixels
        Blob blob = OCRTestUtils.tiffBlob(new float[] { 1, 1.5f, 1 }, TEXT_1, TEXT_2, TEXT_3);
        var e = assertThrows(NuxeoException.class,
                () -> recordingProvider(execs, images).ocr(blob, OCROptions.text("eng")));
        assertEquals(413, e.getStatusCode());
        // Refused before any page is split or OCRed, also the pages within the limit
        assertTrue(execs.toString(),
                execs.stream()
                     .map(Exec::command)
                     .noneMatch(c -> c.equals(TesseractOCRProvider.CMD_TIFF_SPLIT)
                             || c.equals(TesseractOCRProvider.CMD_TESSERACT)));

        // Without the oversized page, the TIFF is OCRed
        OCRResult result = provider.ocr(OCRTestUtils.tiffBlob(TEXT_1, TEXT_3), OCROptions.text("eng"));
        assertEquals(2, result.pageCount());
    }

    @Test
    @WithFrameworkProperty(name = TesseractOCRProvider.PROP_MAX_PIXELS, value = "0")
    public void testNoMaxPixels() throws Exception {
        assumeTesseract();
        var execs = new ArrayList<Exec>();
        var images = new ArrayList<Dimension>();
        recordingProvider(execs, images).ocr(OCRTestUtils.imageBlob(TEXT_1), OCROptions.text("eng"));
        assertEquals(List.of(new Dimension(1600, 400)), images);
        // No size read
        assertEquals(List.of(TesseractOCRProvider.CMD_TESSERACT), execs.stream().map(Exec::command).toList());
    }

    @Test
    @WithFrameworkProperty(name = TesseractOCRProvider.PROP_MAX_PIXELS, value = "0")
    public void testCallerFileIsNeverReadAsAList() throws Exception {
        assumeTesseract();
        // Second protection alone: without the content check, Tesseract gets a list naming the caller's file, and
        // fails to read it as an image instead of reading the path it holds. No max.pixels: ImageMagick would fail
        // first, reading the size of the image
        var unchecked = new TesseractOCRProvider() {
            @Override
            protected void checkContent(Blob blob, String mimeType) {
                // Disabled
            }
        };
        Path target = createTempImagePath();
        try {
            Blob blob = textDeclaredAsImage(target);
            var e = assertThrows(NuxeoException.class, () -> unchecked.ocr(blob, OCROptions.text("eng")));
            assertTrue(e.getMessage(), e.getMessage().contains(TesseractOCRProvider.CMD_TESSERACT));
        } finally {
            Files.deleteIfExists(target);
        }
    }

    @Test
    public void testNoWorkFolderIsLeftBehind() throws Exception {
        assumeTesseract();
        provider.ocr(OCRTestUtils.scannedPdfBlob(TEXT_1), OCROptions.searchablePdf("eng"));
        File[] left = Environment.getDefault().getTemp().listFiles((dir, name) -> name.startsWith("nxocr-"));
        assertEquals(0, left == null ? 0 : left.length);
    }

    @Test
    public void testLanguageNotInstalled() throws Exception {
        assumeTesseract();
        Blob blob = OCRTestUtils.imageBlob(TEXT_1);
        var e = assertThrows(NuxeoException.class, () -> provider.ocr(blob, OCROptions.text("eng+zzz")));
        assertTrue(e.getMessage(), e.getMessage().contains("not installed: [zzz]"));
        assertEquals(400, e.getStatusCode());
    }

    @Test
    @WithFrameworkProperty(name = TesseractOCRProvider.PROP_DATA_DIR, value = "/no/such/folder")
    public void testDataDirMustExist() throws Exception {
        Blob blob = OCRTestUtils.imageBlob(TEXT_1);
        var e = assertThrows(NuxeoException.class, () -> provider.ocr(blob, OCROptions.text("eng")));
        assertTrue(e.getMessage(), e.getMessage().contains(TesseractOCRProvider.PROP_DATA_DIR));
    }

    @Test
    @Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-automatic-enabled-contrib.xml")
    @WithFrameworkProperty(name = TesseractOCRProvider.PROP_LANGUAGES, value = "eng")
    public void testAutomaticOCR() throws Exception {
        assumeTesseract();
        // End to end: a scanned PDF is created, the real Tesseract fills the OCR facet in the background
        DocumentModel doc = session.createDocumentModel("/", "scan", "File");
        doc.setPropertyValue("file:content", (Serializable) OCRTestUtils.scannedPdfBlob(TEXT_1, TEXT_2));
        doc = session.createDocument(doc);
        txFeature.nextTransaction();
        doc = session.getDocument(doc.getRef());

        assertTrue(doc.hasFacet(OCRConstants.FACET_OCR));
        assertEquals("file:content", doc.getPropertyValue("ocr:results/0/xpath"));
        assertEquals(TesseractOCRProvider.NAME, doc.getPropertyValue("ocr:results/0/provider"));
        assertEquals("eng", doc.getPropertyValue("ocr:results/0/languages"));
        assertEquals(2L, doc.getPropertyValue("ocr:results/0/pageCount"));
        String text = (String) doc.getPropertyValue("ocr:results/0/text");
        assertTrue(text, text.contains(TEXT_1));
        assertTrue(text, text.contains(TEXT_2));
    }

    // ==================== No Tesseract needed below ====================

    @Test
    public void testMalformedLanguagesAreRejected() throws Exception {
        Blob blob = OCRTestUtils.imageBlob(TEXT_1);
        for (String languages : new String[] { "eng fra", "eng;rm -rf", "../../etc/passwd", "eng+", "+eng", "-l",
                "eng,fra" }) {
            var e = assertThrows(languages, NuxeoException.class,
                    () -> provider.ocr(blob, OCROptions.text(languages)));
            assertTrue(e.getMessage(), e.getMessage().contains("Invalid OCR language(s)"));
        }
    }

    @Test
    public void testUnsupportedBlob() {
        Blob blob = Blobs.createBlob("some text", "text/plain", null, "note.txt");
        var e = assertThrows(NuxeoException.class, () -> provider.ocr(blob, OCROptions.DEFAULT));
        assertTrue(e.getMessage(), e.getMessage().contains("does not support"));
        assertEquals(400, e.getStatusCode());
    }

    @Test
    public void testTextDeclaredAsImageIsRejected() throws Exception {
        Path target = createTempImagePath();
        try {
            Blob blob = textDeclaredAsImage(target);
            // Rejected before any command runs, whether Tesseract is installed or not
            var e = assertThrows(NuxeoException.class, () -> provider.ocr(blob, OCROptions.text("eng")));
            assertTrue(e.getMessage(), e.getMessage().contains("is not a valid image/png image"));
            assertEquals(400, e.getStatusCode());
        } finally {
            Files.deleteIfExists(target);
        }
    }

    @Test
    public void testContentOfAnAliasIsChecked() throws Exception {
        Path target = createTempImagePath();
        try {
            Blob blob = textDeclaredAsImage(target);
            blob.setMimeType("image/pjpeg");
            blob.setFilename("photo");
            // Normalized to image/jpeg, then rejected before any command runs
            var e = assertThrows(NuxeoException.class, () -> provider.ocr(blob, OCROptions.text("eng")));
            assertTrue(e.getMessage(), e.getMessage().contains("is not a valid image/jpeg image"));
            assertEquals(400, e.getStatusCode());
        } finally {
            Files.deleteIfExists(target);
        }
    }

    @Test
    public void testInvalidProviderParameters() throws Exception {
        Blob blob = OCRTestUtils.imageBlob(TEXT_1);
        // Rejected before any command runs: a malformed value, then an out of range one
        assertThrows(NuxeoException.class,
                () -> provider.ocr(blob, new OCROptions("eng", false, Map.of("psm", "six"))));
        assertThrows(NuxeoException.class,
                () -> provider.ocr(blob, new OCROptions("eng", false, Map.of("dpi", "5000"))));
    }

    @Test
    public void testVersion() {
        assumeTesseract();
        String version = provider.getVersion();
        assertTrue(version, version != null && version.matches("\\d+\\.\\d+\\.\\d+.*"));
    }

    /**
     * @return a provider whose commands print {@code output}, or fail when it is {@code null}
     */
    protected TesseractOCRProvider printingProvider(List<String> output) {
        return new TesseractOCRProvider() {
            @Override
            protected ExecResult exec(String command, CmdParameters params) {
                if (output == null) {
                    throw new NuxeoException("The command " + command + " failed");
                }
                return new ExecResult(command, output, 0, 0);
            }
        };
    }

    @Test
    public void testVersionParsing() {
        // Whether Tesseract is installed or not: the outputs of tesseract --version are given
        assertEquals("4.1.1", printingProvider(List.of("tesseract 4.1.1", " leptonica-1.80.0")).getVersion());
        assertEquals("5.5.5",
                printingProvider(List.of("tesseract 5.5.5", " leptonica-1.87.0", "  libgif 5.2.2")).getVersion());
        assertEquals("5.3.0.20221214", printingProvider(List.of("tesseract v5.3.0.20221214")).getVersion());
        assertNull(printingProvider(List.of("command not found")).getVersion());
        assertNull(printingProvider(List.of()).getVersion());
        assertNull(printingProvider(null).getVersion());
    }

    @Test
    public void testTextCleanup() {
        // Whether Tesseract is installed or not: the text is given. As Tesseract outputs it for a bank statement
        assertEquals("EVERGREEN NATIONAL\n\nAccount statement\nStatement period",
                TesseractOCRProvider.cleanText(
                        "EVERGREEN NATIONAL\n\n \n\n \n\n \n\nAccount statement\nStatement period\n\f"));
        // Line breaks of any platform, spaces, tabs and no-break spaces at the end of a line
        assertEquals("one\ntwo\nthree\nfour", TesseractOCRProvider.cleanText("one \r\ntwo\t\rthree\u00a0\nfour"));
        // Pages: one empty line between them, as between paragraphs, and none at the start or at the end
        assertEquals("page 1\n\npage 2", TesseractOCRProvider.cleanText("\n \npage 1\n\fpage 2\n\f\n"));
        // A single empty line, the spaces at the start of a line and inside a line are kept
        assertEquals("a\n\n  b  c", TesseractOCRProvider.cleanText("a\n\n  b  c"));
        assertEquals("", TesseractOCRProvider.cleanText(" \n\f\n \t\n"));
    }

    @Test
    public void testDpiAboveMaxDpiIsRejected() throws Exception {
        Blob blob = OCRTestUtils.imageBlob(TEXT_1);
        var e = assertThrows(NuxeoException.class,
                () -> provider.ocr(blob, new OCROptions("eng", false, Map.of("dpi", "500"))));
        assertEquals(400, e.getStatusCode());
        assertTrue(e.getMessage(), e.getMessage().contains(TesseractOCRProvider.PROP_MAX_DPI));
    }

    @Test
    @WithFrameworkProperty(name = TesseractOCRProvider.PROP_MAX_DPI, value = "600")
    public void testMaxDpiIsConfigurable() throws Exception {
        assumeTesseract();
        OCRResult result = provider.ocr(OCRTestUtils.imageBlob(TEXT_1),
                new OCROptions("eng", false, Map.of("dpi", "500")));
        assertTrue(result.text(), result.text().contains(TEXT_1));
    }
}
