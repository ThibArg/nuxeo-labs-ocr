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

import java.io.Serializable;
import java.time.Duration;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.nuxeo.common.utils.DurationUtils;
import org.nuxeo.common.utils.ExceptionUtils;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.Blobs;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.ecm.core.api.blobholder.BlobHolder;
import org.nuxeo.ecm.core.api.blobholder.SimpleBlobHolder;
import org.nuxeo.ecm.core.convert.api.ConversionException;
import org.nuxeo.ecm.core.convert.cache.SimpleCachableBlobHolder;
import org.nuxeo.ecm.core.convert.extension.Converter;
import org.nuxeo.ecm.core.convert.extension.ConverterDescriptor;
import org.nuxeo.ecm.platform.mimetype.interfaces.MimetypeRegistry;
import org.nuxeo.ecm.platform.picture.PictureViewsHelper;
import org.nuxeo.runtime.api.Framework;

import nuxeo.labs.ocr.OCRMimeTypes;
import nuxeo.labs.ocr.OCROptions;
import nuxeo.labs.ocr.OCRPdfTextHelper;
import nuxeo.labs.ocr.OCRResult;
import nuxeo.labs.ocr.OCRService;
import nuxeo.labs.ocr.OCRTimeLimits;

/**
 * Text extractor plugged into the fulltext indexing of Nuxeo, so that scanned PDFs and images become searchable.
 * <p>
 * Nuxeo indexes a blob with the last converter registered from its mime type to {@code text/plain}. This converter
 * registers for PDFs (taking over from {@code pdf2text}) and for images (which have no text extractor by default).
 * <p>
 * It does nothing new unless {@value #PROP_ENABLED} is {@code true}: a PDF is delegated to {@code pdf2text} and an
 * image gives an empty text, exactly as without the plugin. When enabled:
 * <ul>
 * <li>a PDF still goes to {@code pdf2text} first, and is OCRed only when it has no text layer (see
 * {@link OCRPdfTextHelper});</li>
 * <li>an image is OCRed, except the placeholder Nuxeo sets in the views of a Picture while it computes them.</li>
 * </ul>
 * The OCR runs in the transaction of the fulltext extraction: it is bounded by {@value #PROP_MAX_PAGES} pages and by
 * {@value #PROP_MAX_DURATION}, and always ends before the transaction times out (see {@link OCRTimeLimits}). Only the
 * pages processed are indexed. An OCR failure is logged and never breaks the indexing.
 * <p>
 * The text of a successful OCR is returned in a holder the conversion service caches by blob digest: the fulltext
 * extraction reads all the blobs of a document each time one changes, and the others are not OCRed again. A skipped
 * or failed OCR, or one stopped by the time limit, is not cached: the next extraction tries again.
 *
 * @since 2025.1
 */
public class OCRFulltextConverter implements Converter {

    private static final Logger log = LogManager.getLogger(OCRFulltextConverter.class);

    public static final String PROP_ENABLED = "nuxeo.labs.ocr.fulltext.enabled";

    /** Maximum number of pages OCRed for the fulltext, from the first one. */
    public static final String PROP_MAX_PAGES = "nuxeo.labs.ocr.fulltext.max.pages";

    public static final int DEFAULT_MAX_PAGES = 30;

    /** Time after which the OCR for the fulltext starts no new page. */
    public static final String PROP_MAX_DURATION = "nuxeo.labs.ocr.fulltext.max.duration";

    public static final Duration DEFAULT_MAX_DURATION = Duration.ofSeconds(120);

    /** No OCR is started with less time than this before the transaction timeout. */
    public static final Duration MIN_DURATION = Duration.ofSeconds(10);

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
        if (MimetypeRegistry.PDF_MIMETYPE.equals(OCRMimeTypes.normalize(blob.getMimeType()))) {
            BlobHolder extracted = OCRPdfTextHelper.extract(blobHolder, parameters);
            if (!enabled) {
                return extracted;
            }
            text = OCRPdfTextHelper.getText(extracted);
            if (OCRPdfTextHelper.isTextLayer(text)) {
                return extracted;
            }
        } else if (!enabled) {
            return new SimpleBlobHolder(Blobs.createBlob(""));
        } else if (isPicturePlaceholder(blob)) {
            log.debug("Placeholder of a picture view, not OCRed: {}", blob::getFilename);
            return new SimpleBlobHolder(Blobs.createBlob(""));
        }

        Duration timeLimit = timeLimit();
        if (timeLimit.compareTo(MIN_DURATION) < 0) {
            log.warn("Not enough time left in the transaction to OCR the blob {} for the fulltext",
                    blob.getFilename());
            return new SimpleBlobHolder(Blobs.createBlob(text));
        }
        int maxPages = maxPages();
        var options = OCROptions.DEFAULT.withMaxPages(maxPages).withTimeLimit(timeLimit);
        long start = System.currentTimeMillis();
        try {
            var result = Framework.getService(OCRService.class).ocr(blob, options);
            if (StringUtils.isNotBlank(result.text())) {
                text = result.text();
            }
            if (result.truncated()) {
                log.info("Fulltext OCR of the blob {} stopped after {} page(s), in {} ms", blob.getFilename(),
                        result.pageCount(), result.durationMs());
            }
            if (isComplete(result, maxPages)) {
                return new SimpleCachableBlobHolder(Blobs.createBlob(text));
            }
        } catch (NuxeoException e) {
            if (Thread.currentThread().isInterrupted() || ExceptionUtils.hasInterruptedCause(e)) {
                // The extraction is interrupted (node stopping): an empty text must not be indexed
                Thread.currentThread().interrupt();
                throw e;
            }
            log.warn("OCR failed for the fulltext of blob: {}, after {} ms", blob.getFilename(),
                    System.currentTimeMillis() - start, e);
        }
        return new SimpleBlobHolder(Blobs.createBlob(text));
    }

    /**
     * @return {@code true} if the blob is the image Nuxeo sets in each view of a Picture until the views are computed:
     *         it holds no text
     */
    protected boolean isPicturePlaceholder(Blob blob) {
        return new PictureViewsHelper().getEmptyPicturePath().lastSegment().equals(blob.getFilename());
    }

    /**
     * Tells whether the result is the one another OCR of the same blob would give, and can be cached: it is not cut
     * by the time limit. A result cut by the page limit is complete in that sense.
     */
    protected boolean isComplete(OCRResult result, int maxPages) {
        return !result.truncated() || (maxPages > 0 && result.pageCount() >= maxPages);
    }

    protected int maxPages() {
        String raw = StringUtils.strip(Framework.getProperty(PROP_MAX_PAGES));
        if (StringUtils.isBlank(raw)) {
            return DEFAULT_MAX_PAGES;
        }
        try {
            return Math.max(0, Integer.parseInt(raw));
        } catch (NumberFormatException e) {
            log.warn("Invalid value for {}: {}, using {}", PROP_MAX_PAGES, raw, DEFAULT_MAX_PAGES);
            return DEFAULT_MAX_PAGES;
        }
    }

    /**
     * @return the lower of {@value #PROP_MAX_DURATION} and the time left before the transaction timeout
     */
    protected Duration timeLimit() {
        Duration max = DurationUtils.parsePositive(StringUtils.strip(Framework.getProperty(PROP_MAX_DURATION)),
                DEFAULT_MAX_DURATION);
        Duration beforeTimeout = OCRTimeLimits.beforeTransactionTimeout();
        return beforeTimeout == null || beforeTimeout.compareTo(max) > 0 ? max : beforeTimeout;
    }
}
