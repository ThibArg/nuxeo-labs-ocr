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
        var image = new BufferedImage(1600, 400, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, image.getWidth(), image.getHeight());
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(Color.BLACK);
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 72));
            g.drawString(text, 80, 220);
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

    /**
     * @return a TIFF with one page per text
     */
    public static Blob tiffBlob(String... pageTexts) throws IOException {
        var writer = ImageIO.getImageWritersByFormatName("tiff").next();
        var out = new ByteArrayOutputStream();
        try (var stream = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(stream);
            writer.prepareWriteSequence(null);
            for (String text : pageTexts) {
                writer.writeToSequence(new IIOImage(renderText(text), null, null), null);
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
