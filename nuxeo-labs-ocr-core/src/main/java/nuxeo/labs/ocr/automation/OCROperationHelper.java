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
package nuxeo.labs.ocr.automation;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.nuxeo.ecm.automation.core.util.Properties;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.Blobs;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.runtime.api.Framework;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import nuxeo.labs.ocr.OCROptions;
import nuxeo.labs.ocr.OCRResult;
import nuxeo.labs.ocr.OCRService;
import nuxeo.labs.ocr.OCRTimeLimits;

/**
 * Code shared by the OCR operations.
 *
 * @since 2025.1
 */
public class OCROperationHelper {

    private static final Logger log = LogManager.getLogger(OCROperationHelper.class);

    public static final String DEFAULT_XPATH = "file:content";

    /**
     * nuxeo.conf property: maximum number of OCRs run at the same time by the synchronous operations
     * ({@code OCR.ExtractText}, {@code OCR.ToSearchablePDF}) on this node, 0 for no limit. Read at each call.
     */
    public static final String PROP_SYNC_MAX_CONCURRENT = "nuxeo.labs.ocr.sync.max.concurrent";

    public static final int DEFAULT_SYNC_MAX_CONCURRENT = 2;

    protected static final ObjectMapper MAPPER = new ObjectMapper();

    protected static final int SC_BAD_REQUEST = 400;

    protected static final int SC_SERVICE_UNAVAILABLE = 503;

    protected record Limit(int permits, Semaphore semaphore) {
    }

    // Replaced when the configured number changes: a call in progress releases the semaphore it acquired
    protected static final AtomicReference<Limit> LIMIT = new AtomicReference<>();

    private OCROperationHelper() {
        // Utility class
    }

    /**
     * @return the blob of the document at the given xpath ({@code file:content} when blank)
     * @throws NuxeoException if the document has no blob there
     */
    public static Blob getBlob(DocumentModel doc, String xpath) {
        String path = StringUtils.defaultIfBlank(xpath, DEFAULT_XPATH);
        if (doc.getPropertyValue(path) instanceof Blob blob) {
            return blob;
        }
        throw new NuxeoException("No blob at " + path + " in the document " + doc.getId(), SC_BAD_REQUEST);
    }

    public static OCROptions options(String languages, boolean searchablePdf, Properties parameters) {
        return new OCROptions(languages, searchablePdf, parameters == null ? Map.of() : parameters);
    }

    /**
     * Runs the OCR of a synchronous operation, at most {@link #PROP_SYNC_MAX_CONCURRENT} at the same time on this
     * node. The time limit of the options is lowered to the time left before the current transaction times out
     * ({@link OCRTimeLimits#beforeTransactionTimeout()}).
     *
     * @throws NuxeoException with a 503 status when the limit is reached: the call does not wait
     */
    public static OCRResult ocr(OCRService ocrService, String provider, Blob blob, OCROptions options) {
        int permits = maxConcurrent();
        if (permits <= 0) {
            return ocrService.ocr(provider, blob, beforeTransactionTimeout(options));
        }
        Semaphore semaphore = LIMIT.updateAndGet(limit -> limit != null && limit.permits() == permits ? limit
                : new Limit(permits, new Semaphore(permits))).semaphore();
        if (!semaphore.tryAcquire()) {
            log.debug("{} OCRs in progress, request rejected", permits);
            throw new NuxeoException("Too many OCR requests in progress, retry later", SC_SERVICE_UNAVAILABLE);
        }
        try {
            return ocrService.ocr(provider, blob, beforeTransactionTimeout(options));
        } finally {
            semaphore.release();
        }
    }

    protected static int maxConcurrent() {
        String raw = Framework.getProperty(PROP_SYNC_MAX_CONCURRENT);
        if (StringUtils.isBlank(raw)) {
            return DEFAULT_SYNC_MAX_CONCURRENT;
        }
        try {
            return Integer.parseInt(raw.strip());
        } catch (NumberFormatException e) {
            log.warn("Invalid value for {}: {}, using {}", PROP_SYNC_MAX_CONCURRENT, raw,
                    DEFAULT_SYNC_MAX_CONCURRENT);
            return DEFAULT_SYNC_MAX_CONCURRENT;
        }
    }

    /**
     * @return the options with a time limit no later than {@link OCRTimeLimits#beforeTransactionTimeout()}, read now
     */
    protected static OCROptions beforeTransactionTimeout(OCROptions options) {
        Duration limit = OCRTimeLimits.beforeTransactionTimeout();
        if (limit == null || options.timeLimit() != null && options.timeLimit().compareTo(limit) <= 0) {
            return options;
        }
        return options.withTimeLimit(limit);
    }

    public static Blob jsonBlob(Map<String, Object> values) {
        try {
            return Blobs.createJSONBlob(MAPPER.writeValueAsString(values));
        } catch (JsonProcessingException e) {
            throw new NuxeoException(e);
        }
    }
}
