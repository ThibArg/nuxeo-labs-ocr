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

import org.nuxeo.ecm.core.api.Blob;

/**
 * Result of an OCR call.
 *
 * @param provider the name of the provider that ran the OCR
 * @param languages the language(s) actually used
 * @param text the extracted text. Never {@code null}, may be empty
 * @param searchablePdf the searchable PDF, or {@code null} when it was not requested
 * @param pageCount the number of pages processed
 * @param durationMs the duration of the OCR, in milliseconds
 * @param truncated {@code true} when the provider stopped before the end of the document (a page or time limit, or a
 *            failure after the first pages): the text and the searchable PDF hold only the pages processed
 * @param failed {@code true} when the provider stopped on an error after the first pages, not on a limit: another
 *            attempt may give the whole text. Implies {@code truncated}
 * @since 2025.1
 */
public record OCRResult(String provider, String languages, String text, Blob searchablePdf, int pageCount,
        long durationMs, boolean truncated, boolean failed) {

    public OCRResult {
        text = text == null ? "" : text;
        truncated = truncated || failed;
    }

    /**
     * Result of a call that did not fail: the whole document, or the pages before a limit when {@code truncated}.
     */
    public OCRResult(String provider, String languages, String text, Blob searchablePdf, int pageCount,
            long durationMs, boolean truncated) {
        this(provider, languages, text, searchablePdf, pageCount, durationMs, truncated, false);
    }

    /**
     * Result of a whole document.
     */
    public OCRResult(String provider, String languages, String text, Blob searchablePdf, int pageCount,
            long durationMs) {
        this(provider, languages, text, searchablePdf, pageCount, durationMs, false, false);
    }
}
