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

import java.time.Duration;
import java.util.Map;

/**
 * Options of an OCR call. They are provider-agnostic: anything specific to one OCR engine goes to {@code parameters}.
 *
 * @param languages the language(s) of the content, in the syntax of the provider (for Tesseract: {@code eng+fra}).
 *            When {@code null} or blank, the provider uses its configured default
 * @param searchablePdf when {@code true}, the provider also returns a searchable PDF (image + invisible text layer).
 *            Such a PDF never misses pages: when the page or time limit would stop the provider before the end of the
 *            document, it fails instead, as early as it can tell
 * @param parameters provider-specific parameters (for Tesseract: {@code dpi}, {@code psm}). Never {@code null}
 * @param maxPages maximum number of pages to OCR, from the first one. 0 (or less) leaves the provider's own limit; the
 *            provider applies the lower of the two
 * @param timeLimit duration after which the provider starts no new page, {@code null} for none. Best effort: the
 *            pages under way are finished, and the first page is always processed. Zero or less is read as zero
 * @since 2025.1
 */
public record OCROptions(String languages, boolean searchablePdf, Map<String, String> parameters, int maxPages,
        Duration timeLimit) {

    /** Text only, with the default languages of the provider. */
    public static final OCROptions DEFAULT = new OCROptions(null, false, Map.of());

    public OCROptions {
        parameters = parameters == null ? Map.of() : Map.copyOf(parameters);
        maxPages = Math.max(0, maxPages);
        timeLimit = timeLimit != null && timeLimit.isNegative() ? Duration.ZERO : timeLimit;
    }

    /**
     * Options without page or time limit other than the provider's own.
     */
    public OCROptions(String languages, boolean searchablePdf, Map<String, String> parameters) {
        this(languages, searchablePdf, parameters, 0, null);
    }

    /**
     * @return options for a text-only OCR in the given languages
     */
    public static OCROptions text(String languages) {
        return new OCROptions(languages, false, Map.of());
    }

    /**
     * @return options for an OCR that also produces a searchable PDF, in the given languages
     */
    public static OCROptions searchablePdf(String languages) {
        return new OCROptions(languages, true, Map.of());
    }

    /**
     * @return a copy of these options with the given maximum number of pages
     */
    public OCROptions withMaxPages(int maxPages) {
        return new OCROptions(languages, searchablePdf, parameters, maxPages, timeLimit);
    }

    /**
     * @return a copy of these options with the given time limit
     */
    public OCROptions withTimeLimit(Duration timeLimit) {
        return new OCROptions(languages, searchablePdf, parameters, maxPages, timeLimit);
    }
}
