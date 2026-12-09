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

import java.io.IOException;
import java.io.Serializable;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.blobholder.BlobHolder;
import org.nuxeo.ecm.core.convert.api.ConversionException;
import org.nuxeo.ecm.core.convert.api.ConversionService;
import org.nuxeo.runtime.api.Framework;

/**
 * Tells whether a PDF already has a text layer, in which case it does not need an OCR.
 * <p>
 * The text is extracted with the {@code pdf2text} converter of the platform. A PDF is considered a scan when that
 * text is shorter than {@value #PROP_PDF_MIN_CHARS} characters ({@value #DEFAULT_PDF_MIN_CHARS} by default): a
 * scanned PDF often has a few characters of its own (a page number, a stamp added by the scanner).
 *
 * @since 2025.1
 */
public final class OCRPdfTextHelper {

    private static final Logger log = LogManager.getLogger(OCRPdfTextHelper.class);

    public static final String PROP_PDF_MIN_CHARS = "nuxeo.labs.ocr.pdf.min.chars";

    public static final int DEFAULT_PDF_MIN_CHARS = 50;

    public static final String MIME_PDF = "application/pdf";

    protected static final String PDF2TEXT_CONVERTER = "pdf2text";

    private OCRPdfTextHelper() {
        // Utility class
    }

    /**
     * Extracts the text layer of a PDF with the {@code pdf2text} converter.
     *
     * @return the result of the converter
     * @throws ConversionException if the conversion failed
     */
    public static BlobHolder extract(BlobHolder pdf, Map<String, Serializable> parameters) {
        return Framework.getService(ConversionService.class).convert(PDF2TEXT_CONVERTER, pdf, parameters);
    }

    /**
     * @return the text of the holder returned by {@link #extract}, never {@code null}
     */
    public static String getText(BlobHolder holder) {
        try {
            Blob blob = holder == null ? null : holder.getBlob();
            return blob == null ? "" : StringUtils.defaultString(blob.getString());
        } catch (IOException e) {
            throw new ConversionException("Cannot read the extracted text", e);
        }
    }

    /**
     * @return {@code true} if the text is long enough to consider that its PDF is not a scan
     */
    public static boolean isTextLayer(String text) {
        return text != null && text.strip().length() >= minChars();
    }

    protected static int minChars() {
        String raw = Framework.getProperty(PROP_PDF_MIN_CHARS);
        if (StringUtils.isBlank(raw)) {
            return DEFAULT_PDF_MIN_CHARS;
        }
        try {
            return Integer.parseInt(raw.strip());
        } catch (NumberFormatException e) {
            log.warn("Invalid value for {}: {}, using {}", PROP_PDF_MIN_CHARS, raw, DEFAULT_PDF_MIN_CHARS);
            return DEFAULT_PDF_MIN_CHARS;
        }
    }
}
