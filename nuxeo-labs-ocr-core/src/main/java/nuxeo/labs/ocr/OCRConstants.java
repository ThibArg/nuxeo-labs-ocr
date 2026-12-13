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

/**
 * Names shared by the automatic OCR: the facet and schema holding the results, the event, the context flag.
 *
 * @since 2025.1
 */
public class OCRConstants {

    /** Facet added to a document when an OCR result is stored on it. */
    public static final String FACET_OCR = "OCR";

    public static final String SCHEMA_OCR = "ocr";

    /** List of the OCR results of the document, one per OCRed blob. */
    public static final String PROP_RESULTS = "ocr:results";

    public static final String RESULT_XPATH = "xpath";

    /** For a Picture document: the title of the view that was OCRed instead of the original file. */
    public static final String RESULT_VIEW = "view";

    public static final String RESULT_PROVIDER = "provider";

    public static final String RESULT_LANGUAGES = "languages";

    public static final String RESULT_PAGE_COUNT = "pageCount";

    public static final String RESULT_DURATION_MS = "durationMs";

    public static final String RESULT_DATE = "date";

    /**
     * Digest of the OCRed blob: its text needs no new OCR. Empty when the OCR {@link #RESULT_FAILED failed}: the blob
     * is OCRed again, also without {@code force}.
     */
    public static final String RESULT_DIGEST = "digest";

    public static final String RESULT_TEXT = "text";

    /**
     * {@code true} when {@link #RESULT_TEXT} is not the text of the whole blob: the provider stopped before the end
     * (page limit, or a {@link #RESULT_FAILED failure}), or the text was cut to {@link #TEXT_MAX_CHARS_PROPERTY}.
     */
    public static final String RESULT_TRUNCATED = "truncated";

    /**
     * {@code true} when the provider stopped on an error after the first pages: {@link #RESULT_TEXT} holds the pages
     * OCRed before it, {@link #RESULT_TRUNCATED} is {@code true} and {@link #RESULT_DIGEST} is empty.
     */
    public static final String RESULT_FAILED = "failed";

    /**
     * nuxeo.conf property: maximum number of characters of the text stored in {@link #PROP_RESULTS}, 0 for no limit.
     * Read at each store.
     */
    public static final String TEXT_MAX_CHARS_PROPERTY = "nuxeo.labs.ocr.text.max.chars";

    public static final int DEFAULT_TEXT_MAX_CHARS = 1_000_000;

    /** Event fired after the OCR results were saved on a document. */
    public static final String EVENT_OCR_DONE = "ocrDone";

    /** Property of the {@link #EVENT_OCR_DONE} event: the XPaths of the blobs just OCRed, as a list of strings. */
    public static final String EVENT_PROP_XPATHS = "ocrXPaths";

    /**
     * nuxeo.conf property: when {@code true}, the {@link #EVENT_OCR_DONE} event adds an entry to the audit. Read at
     * startup.
     */
    public static final String AUDIT_ENABLED_PROPERTY = "nuxeo.labs.ocr.audit.enabled";

    /**
     * Context data to set to {@code Boolean.TRUE} on a document before saving it, to skip the automatic OCR for
     * that save.
     */
    public static final String DISABLE_OCR_LISTENER = "disableOCRListener";

    /** Category of the OCR works, and id of their work queue. */
    public static final String WORK_CATEGORY = "ocr";

    private OCRConstants() {
        // Constants only
    }
}
