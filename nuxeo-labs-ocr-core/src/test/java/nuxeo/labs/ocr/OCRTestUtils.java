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

import java.awt.Color;
import java.awt.Font;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.text.PDFTextStripper;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.Blobs;

/**
 * Builds the test files at run time (an image of a text, a multi-page TIFF, a scanned PDF, a PDF with a text layer), so
 * that the repository holds no binary.
 */
public class OCRTestUtils {

    static {
        // No window, no Dock icon when AWT renders the test images
        System.setProperty("java.awt.headless", "true");
        // The ImageIO cache file would go to the java.io.tmpdir of the JVM start, not to the Nuxeo temp folder
        ImageIO.setUseCache(false);
    }

    private OCRTestUtils() {
        // Utility class
    }

    /**
     * @return a white image with the text in large black letters, as a scanner would produce
     */
    public static BufferedImage renderText(String text) {
        return renderText(text, 1);
    }

    /**
     * @return the image of {@link #renderText(String)}, {@code scale} times larger on each side
     */
    public static BufferedImage renderText(String text, float scale) {
        var image = new BufferedImage(Math.round(1600 * scale), Math.round(400 * scale), BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, image.getWidth(), image.getHeight());
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(Color.BLACK);
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, Math.round(72 * scale)));
            g.drawString(text, Math.round(80 * scale), Math.round(220 * scale));
        } finally {
            g.dispose();
        }
        return image;
    }

    public static Blob imageBlob(String text) throws IOException {
        var out = new ByteArrayOutputStream();
        ImageIO.write(renderText(text), "png", out);
        return blob(out.toByteArray(), "image/png", "scan.png");
    }

    public static Blob jpegBlob(String text) throws IOException {
        var out = new ByteArrayOutputStream();
        ImageIO.write(renderText(text), "jpeg", out);
        return blob(out.toByteArray(), "image/jpeg", "photo.jpg");
    }

    /**
     * @return a JPEG as a phone stores a photo taken sideways: the image of the text turned a quarter counterclockwise,
     *         with the EXIF orientation 6 (RightTop), which tells to turn it a quarter clockwise to display it
     */
    public static Blob sidewaysPhotoBlob(String text) throws IOException {
        BufferedImage upright = renderText(text);
        var stored = new BufferedImage(upright.getHeight(), upright.getWidth(), BufferedImage.TYPE_INT_RGB);
        var g = stored.createGraphics();
        try {
            g.translate(0, upright.getWidth());
            g.rotate(-Math.PI / 2);
            g.drawImage(upright, 0, 0, null);
        } finally {
            g.dispose();
        }
        var out = new ByteArrayOutputStream();
        ImageIO.write(stored, "jpeg", out);
        return blob(withExifOrientation(out.toByteArray(), 6), "image/jpeg", "photo.jpg");
    }

    /**
     * @return the JPEG with an EXIF segment holding only the orientation, right after its start marker
     */
    protected static byte[] withExifOrientation(byte[] jpeg, int orientation) {
        // TIFF header (little endian), then a single entry: tag 0x0112 (orientation), type SHORT, count 1
        var tiff = ByteBuffer.allocate(26).order(ByteOrder.LITTLE_ENDIAN);
        tiff.put((byte) 'I').put((byte) 'I').putShort((short) 42).putInt(8);
        tiff.putShort((short) 1);
        tiff.putShort((short) 0x0112).putShort((short) 3).putInt(1).putShort((short) orientation).putShort((short) 0);
        tiff.putInt(0);
        var payload = new ByteArrayOutputStream();
        payload.writeBytes("Exif\0\0".getBytes(StandardCharsets.US_ASCII));
        payload.writeBytes(tiff.array());
        int length = payload.size() + 2;
        var out = new ByteArrayOutputStream();
        out.write(jpeg, 0, 2);
        out.writeBytes(new byte[] { (byte) 0xFF, (byte) 0xE1, (byte) (length >> 8), (byte) length });
        out.writeBytes(payload.toByteArray());
        out.write(jpeg, 2, jpeg.length - 2);
        return out.toByteArray();
    }

    /**
     * @return a TIFF with one page per text
     */
    public static Blob tiffBlob(String... pageTexts) throws IOException {
        var scales = new float[pageTexts.length];
        Arrays.fill(scales, 1);
        return tiffBlob(scales, pageTexts);
    }

    /**
     * @return a TIFF with one page per text, each page {@code scales[i]} times larger than {@link #renderText(String)}
     */
    public static Blob tiffBlob(float[] scales, String... pageTexts) throws IOException {
        var writer = ImageIO.getImageWritersByFormatName("tiff").next();
        var out = new ByteArrayOutputStream();
        try (var stream = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(stream);
            writer.prepareWriteSequence(null);
            for (int i = 0; i < pageTexts.length; i++) {
                writer.writeToSequence(new IIOImage(renderText(pageTexts[i], scales[i]), null, null), null);
            }
            writer.endWriteSequence();
        } finally {
            writer.dispose();
        }
        return blob(out.toByteArray(), "image/tiff", "scan.tif");
    }

    /**
     * @return a PDF with one page per text, each page being an image only (no text layer)
     */
    public static Blob scannedPdfBlob(String... pageTexts) throws IOException {
        try (var doc = new PDDocument()) {
            for (String text : pageTexts) {
                var image = renderText(text);
                // 144 dpi: the page is half the pixel size of the image, in points
                var page = new PDPage(new PDRectangle(image.getWidth() / 2f, image.getHeight() / 2f));
                doc.addPage(page);
                var pdImage = LosslessFactory.createFromImage(doc, image);
                try (var content = new PDPageContentStream(doc, page)) {
                    content.drawImage(pdImage, 0, 0, page.getMediaBox().getWidth(), page.getMediaBox().getHeight());
                }
            }
            return toBlob(doc, "scan.pdf");
        }
    }

    /**
     * @return a scanned PDF of two pages: the first one as in {@link #scannedPdfBlob(String...)}, the second one
     *         {@code scale} times larger on each side. The CropBox of the second page has the size of the first one:
     *         only its MediaBox, the area pdftoppm renders, is large
     */
    public static Blob largePagePdfBlob(String firstText, String secondText, float scale) throws IOException {
        try (var doc = new PDDocument()) {
            String[] texts = { firstText, secondText };
            for (int i = 0; i < texts.length; i++) {
                var image = renderText(texts[i]);
                var size = new PDRectangle(image.getWidth() / 2f, image.getHeight() / 2f);
                var page = new PDPage(size);
                if (i == 1) {
                    page.setMediaBox(new PDRectangle(size.getWidth() * scale, size.getHeight() * scale));
                    page.setCropBox(size);
                }
                doc.addPage(page);
                var pdImage = LosslessFactory.createFromImage(doc, image);
                try (var content = new PDPageContentStream(doc, page)) {
                    content.drawImage(pdImage, 0, 0, page.getMediaBox().getWidth(), page.getMediaBox().getHeight());
                }
            }
            return toBlob(doc, "scan.pdf");
        }
    }

    /**
     * @return a one-page PDF with a real text layer
     */
    public static Blob textPdfBlob(String text) throws IOException {
        try (var doc = new PDDocument()) {
            var page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            try (var content = new PDPageContentStream(doc, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                content.newLineAtOffset(50, 750);
                content.showText(text);
                content.endText();
            }
            return toBlob(doc, "text.pdf");
        }
    }

    /**
     * @return the text layer of the PDF
     */
    public static String pdfText(Blob pdf) throws IOException {
        try (var doc = Loader.loadPDF(pdf.getByteArray())) {
            return new PDFTextStripper().getText(doc);
        }
    }

    public static int pdfPageCount(Blob pdf) throws IOException {
        try (var doc = Loader.loadPDF(pdf.getByteArray())) {
            return doc.getNumberOfPages();
        }
    }

    protected static Blob toBlob(PDDocument doc, String filename) throws IOException {
        var out = new ByteArrayOutputStream();
        doc.save(out);
        return blob(out.toByteArray(), "application/pdf", filename);
    }

    protected static Blob blob(byte[] bytes, String mimeType, String filename) throws IOException {
        Blob blob = Blobs.createBlob(bytes, mimeType);
        blob.setFilename(filename);
        return blob;
    }
}
