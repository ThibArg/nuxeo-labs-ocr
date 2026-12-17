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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.Blobs;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.runtime.transaction.TransactionHelper;

/**
 * Provider that runs no OCR: it returns the text of its contribution, followed by the languages it was called with.
 * It lets the tests of the service, the operations and the converter run without Tesseract.
 */
public class MockOCRProvider implements OCRProvider {

    public static final String NAME = "mock";

    public static final String DEFAULT_LANGUAGES = "mocklang";

    public static final String PDF_CONTENT = "mock searchable pdf";

    public static final String VERSION = "1.0-mock";

    // The version returned by getVersion(), null for an unknown one. Reset it after use
    public static volatile String version = VERSION;

    // The last options received, for the tests to check what the callers passed
    public static volatile OCROptions lastOptions;

    // The last blob received, for the tests to check which blob was OCRed
    public static volatile Blob lastBlob;

    // Whether a transaction was active during the last OCR
    public static volatile Boolean lastInTransaction;

    // Number of OCRs run, for the tests to check that an OCR happened or was skipped
    public static final AtomicInteger CALLS = new AtomicInteger();

    // Makes the results truncated, as when a provider stops before the end of a document. Reset it after use
    public static volatile boolean truncated;

    // When set, the text of the results. Reset it after use
    public static volatile String fixedText;

    // When set, ocr() counts down started, then waits for release (30 s at most). Reset them after use
    public static volatile CountDownLatch started;

    public static volatile CountDownLatch release;

    // When set, called by ocr() with the blob, before the result is built: it can throw or change the document. Reset
    // it after use
    public static volatile Consumer<Blob> onOCR;

    // When true, close() throws, after setting closed. Reset it after use
    public static volatile boolean closeFails;

    // Set by close()
    public volatile boolean closed;

    protected String text;

    @Override
    public void init(OCRProviderDescriptor descriptor) {
        text = descriptor.getParameters().get("text");
    }

    @Override
    public void close() {
        closed = true;
        if (closeFails) {
            throw new NuxeoException("Mock close failure");
        }
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public String getVersion() {
        return version;
    }

    @Override
    public String getDefaultLanguages() {
        return DEFAULT_LANGUAGES;
    }

    @Override
    public List<String> getAvailableLanguages() {
        return List.of(DEFAULT_LANGUAGES, "otherlang");
    }

    @Override
    public List<String> getSupportedMimeTypes() {
        return List.of("application/pdf", "image/png", "image/jpeg");
    }

    @Override
    public OCRResult ocr(Blob blob, OCROptions options) {
        lastOptions = options;
        lastBlob = blob;
        lastInTransaction = TransactionHelper.isTransactionActive();
        CALLS.incrementAndGet();
        if (started != null && release != null) {
            started.countDown();
            try {
                release.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new NuxeoException(e);
            }
        }
        var hook = onOCR;
        if (hook != null) {
            hook.accept(blob);
        }
        String languages = options.languages() == null ? DEFAULT_LANGUAGES : options.languages();
        Blob pdf = options.searchablePdf() ? Blobs.createBlob(PDF_CONTENT, "application/pdf") : null;
        String result = fixedText == null ? text + " " + languages : fixedText;
        return new OCRResult(NAME, languages, result, pdf, 1, 0, truncated);
    }
}
