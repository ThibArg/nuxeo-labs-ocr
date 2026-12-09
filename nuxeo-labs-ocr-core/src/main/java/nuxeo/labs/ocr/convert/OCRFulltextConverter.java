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
package nuxeo.labs.ocr.convert;

import java.io.IOException;
import java.io.Serializable;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.Blobs;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.ecm.core.api.blobholder.BlobHolder;
import org.nuxeo.ecm.core.api.blobholder.SimpleBlobHolder;
import org.nuxeo.ecm.core.convert.api.ConversionException;
import org.nuxeo.ecm.core.convert.api.ConversionService;
import org.nuxeo.ecm.core.convert.extension.Converter;
import org.nuxeo.ecm.core.convert.extension.ConverterDescriptor;
import org.nuxeo.runtime.api.Framework;

import nuxeo.labs.ocr.OCROptions;
import nuxeo.labs.ocr.OCRService;

/**
 * Text extractor plugged into the fulltext indexing of Nuxeo, so that scanned PDFs and images become searchable.
 * <p>
 * Nuxeo indexes a blob with the last converter registered from its mime type to {@code text/plain}. This converter
 * registers for PDFs (taking over from {@code pdf2text}) and for images (which have no text extractor by default).
 * <p>
 * It does nothing new unless {@value #PROP_ENABLED} is {@code true}: a PDF is delegated to {@code pdf2text} and an
 * image gives an empty text, exactly as without the plugin. When enabled:
 * <ul>
 * <li>a PDF still goes to {@code pdf2text} first, and is OCRed only when that text is shorter than
 * {@value #PROP_PDF_MIN_CHARS} characters (a scanned PDF has no text layer);</li>
 * <li>an image is OCRed.</li>
 * </ul>
 * An OCR failure is logged and never breaks the indexing.
 *
 * @since 2025.1
 */
public class OCRFulltextConverter implements Converter {

    private static final Logger log = LogManager.getLogger(OCRFulltextConverter.class);

    public static final String PROP_ENABLED = "nuxeo.labs.ocr.fulltext.enabled";

    public static final String PROP_PDF_MIN_CHARS = "nuxeo.labs.ocr.fulltext.pdf.min.chars";

    public static final int DEFAULT_PDF_MIN_CHARS = 50;

    protected static final String PDF2TEXT_CONVERTER = "pdf2text";

    protected static final String MIME_PDF = "application/pdf";

    @Override
    public void init(ConverterDescriptor descriptor) {
        // Nothing to initialize
    }

    @Override
    public BlobHolder convert(BlobHolder blobHolder, Map<String, Serializable> parameters)
            throws ConversionException {
        Blob blob = blobHolder.getBlob();
        boolean enabled = Framework.isBooleanPropertyTrue(PROP_ENABLED);
        String text = "";
        if (MIME_PDF.equals(blob.getMimeType())) {
            BlobHolder extracted = Framework.getService(ConversionService.class)
                                            .convert(PDF2TEXT_CONVERTER, blobHolder, parameters);
            if (!enabled) {
                return extracted;
            }
            text = getText(extracted);
            if (text.strip().length() >= minChars()) {
                return extracted;
            }
        } else if (!enabled) {
            return new SimpleBlobHolder(Blobs.createBlob(""));
        }

        try {
            var result = Framework.getService(OCRService.class).ocr(blob, OCROptions.DEFAULT);
            if (StringUtils.isNotBlank(result.text())) {
                text = result.text();
            }
        } catch (NuxeoException e) {
            log.warn("OCR failed for the fulltext of blob: {}", blob.getFilename(), e);
        }
        return new SimpleBlobHolder(Blobs.createBlob(text));
    }

    protected String getText(BlobHolder holder) {
        try {
            Blob blob = holder == null ? null : holder.getBlob();
            return blob == null ? "" : StringUtils.defaultString(blob.getString());
        } catch (IOException e) {
            throw new ConversionException("Cannot read the extracted text", e);
        }
    }

    protected int minChars() {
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
