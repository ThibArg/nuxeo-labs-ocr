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

import java.util.List;

import org.nuxeo.ecm.core.api.Blob;

/**
 * An OCR engine, contributed to the {@code provider} extension point of {@link OCRService}.
 * <p>
 * One instance is created per contribution and shared by all callers: implementations must be thread-safe and must
 * have a public no-argument constructor.
 *
 * @since 2025.1
 */
public interface OCRProvider {

    /**
     * Called once, right after instantiation, with the contribution that declared this provider.
     */
    default void init(OCRProviderDescriptor descriptor) {
        // Nothing by default
    }

    /**
     * Called once when the service stops (server shutdown, hot reload): releases what {@link #init} acquired (client,
     * connection pool, threads, ...). The instance is not used for new calls after, but an OCR already running may
     * still use it. A new instance is created when the service starts again. Not called when {@code init} failed.
     */
    default void close() {
        // Nothing by default
    }

    /**
     * @return {@code true} if the provider can run right now (engine installed, remote service configured, etc.)
     */
    boolean isAvailable();

    /**
     * @return the version of the engine, for example {@code 4.1.1}, or {@code null} if the provider cannot tell
     */
    default String getVersion() {
        return null;
    }

    /**
     * @return the language(s) used when the caller does not specify any
     */
    String getDefaultLanguages();

    /**
     * @return the languages the provider can handle, or an empty list if it cannot tell
     */
    List<String> getAvailableLanguages();

    /**
     * @return the mime types of the blobs the provider accepts
     */
    List<String> getSupportedMimeTypes();

    /**
     * Runs the OCR on the blob.
     * <p>
     * A provider must honor {@link OCROptions#maxPages()} and, as far as it can, {@link OCROptions#timeLimit()}: when
     * it stops before the end of the document, it returns the pages processed in a {@link OCRResult#truncated()
     * truncated} result.
     *
     * @throws org.nuxeo.ecm.core.api.NuxeoException if the blob is not supported or the OCR failed
     */
    OCRResult ocr(Blob blob, OCROptions options);
}
