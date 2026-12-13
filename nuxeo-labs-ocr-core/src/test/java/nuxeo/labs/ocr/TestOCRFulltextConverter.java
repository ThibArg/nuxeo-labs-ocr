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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.inject.Inject;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.Blobs;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.ecm.core.api.impl.blob.AbstractBlob;
import org.nuxeo.ecm.core.api.blobholder.SimpleBlobHolder;
import org.nuxeo.ecm.core.convert.api.ConversionService;
import org.nuxeo.ecm.core.test.CoreFeature;
import org.nuxeo.ecm.platform.commandline.executor.api.CommandLineExecutorService;
import org.nuxeo.runtime.test.runner.Deploy;
import org.nuxeo.runtime.test.runner.Features;
import org.nuxeo.runtime.test.runner.FeaturesRunner;
import org.nuxeo.runtime.test.runner.WithFrameworkProperty;
import org.nuxeo.runtime.transaction.TransactionHelper;

import nuxeo.labs.ocr.convert.OCRFulltextConverter;

/**
 * Tests the fulltext integration through {@code any2text}, the converter the fulltext indexing of Nuxeo calls. The
 * OCR itself is done by {@link MockOCRProvider}, set as the default provider.
 * <p>
 * The converters of {@code org.nuxeo.ecm.platform.convert} are deployed as on a server: they register {@code pdf2text}
 * again, which takes PDFs back from {@code ocrFulltext} if it is registered after it. They are deployed as a single
 * contribution on purpose: the harness deploys it after all the bundles (whose order is not the order of the
 * annotations), so this test fails if {@code ocrFulltext} does not wait for it.
 */
@RunWith(FeaturesRunner.class)
@Features(CoreFeature.class)
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core")
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-mock-provider-contrib.xml")
@Deploy("org.nuxeo.ecm.platform.convert:OSGI-INF/convert-service-contrib.xml")
@WithFrameworkProperty(name = OCRService.DEFAULT_PROVIDER_PROPERTY, value = MockOCRProvider.NAME)
public class TestOCRFulltextConverter {

    protected static final String OCR_TEXT = "mock text mocklang";

    protected static final String PDF_TEXT = "This PDF has a real text layer, long enough to be trusted as is by the "
            + "fulltext converter.";

    @Inject
    protected ConversionService conversionService;

    @Inject
    protected CommandLineExecutorService commandLineService;

    protected String fulltext(Blob blob) throws IOException {
        return conversionService.convert("any2text", new SimpleBlobHolder(blob), null).getBlob().getString();
    }

    protected void assumePdfToText() {
        assumeTrue("pdftotext is not installed", commandLineService.getCommandAvailability("pdftotext").isAvailable());
    }

    @Test
    public void testConverterTakesOverPdfAndImages() {
        assertEquals("ocrFulltext", conversionService.getConverterName("application/pdf", "text/plain"));
        assertEquals("ocrFulltext", conversionService.getConverterName("image/png", "text/plain"));
    }

    // ==================== Disabled (default): same as the platform ====================

    @Test
    public void testDisabledImageHasNoText() throws Exception {
        assertEquals("", fulltext(OCRTestUtils.imageBlob("ignored")));
    }

    @Test
    public void testDisabledScannedPdfIsNotOCRed() throws Exception {
        assumePdfToText();
        assertEquals("", fulltext(OCRTestUtils.scannedPdfBlob("ignored")).strip());
    }

    @Test
    public void testDisabledTextPdfIsExtracted() throws Exception {
        assumePdfToText();
        assertTrue(fulltext(OCRTestUtils.textPdfBlob(PDF_TEXT)).contains(PDF_TEXT));
    }

    // ==================== Enabled ====================

    @Test
    @WithFrameworkProperty(name = OCRFulltextConverter.PROP_ENABLED, value = "true")
    public void testEnabledImageIsOCRed() throws Exception {
        assertEquals(OCR_TEXT, fulltext(OCRTestUtils.imageBlob("ignored")));
    }

    @Test
    @WithFrameworkProperty(name = OCRFulltextConverter.PROP_ENABLED, value = "true")
    public void testEnabledScannedPdfIsOCRed() throws Exception {
        assumePdfToText();
        assertEquals(OCR_TEXT, fulltext(OCRTestUtils.scannedPdfBlob("ignored")));
    }

    @Test
    @WithFrameworkProperty(name = OCRFulltextConverter.PROP_ENABLED, value = "true")
    public void testEnabledTextPdfIsNotOCRed() throws Exception {
        assumePdfToText();
        String text = fulltext(OCRTestUtils.textPdfBlob(PDF_TEXT));
        assertTrue(text, text.contains(PDF_TEXT));
        assertTrue(text, !text.contains(OCR_TEXT));
    }

    @Test
    @WithFrameworkProperty(name = OCRFulltextConverter.PROP_ENABLED, value = "true")
    @WithFrameworkProperty(name = OCRPdfTextHelper.PROP_PDF_MIN_CHARS, value = "1000")
    public void testEnabledShortTextPdfIsOCRed() throws Exception {
        assumePdfToText();
        // The text layer is below the threshold: the PDF is treated as a scan
        assertEquals(OCR_TEXT, fulltext(OCRTestUtils.textPdfBlob(PDF_TEXT)));
    }

    protected boolean hasTextLayer(String text) {
        return OCRPdfTextHelper.hasTextLayer(new SimpleBlobHolder(Blobs.createBlob(text)));
    }

    @Test
    public void testTextLayerThreshold() {
        // 50 characters by default, leading and trailing whitespace excluded, whitespace inside included
        assertTrue(hasTextLayer("x".repeat(50)));
        assertFalse(hasTextLayer(" \n\f" + "x".repeat(49) + " \n\f "));
        assertTrue(hasTextLayer("\n\n" + "x".repeat(25) + " ".repeat(5) + "x".repeat(20) + "\f"));
        assertFalse(hasTextLayer(""));
    }

    @Test
    @WithFrameworkProperty(name = OCRPdfTextHelper.PROP_PDF_MIN_CHARS, value = "3")
    public void testTextLayerThresholdIsConfigurable() {
        assertTrue(hasTextLayer(" abc"));
        assertFalse(hasTextLayer(" ab "));
    }

    @Test
    public void testTextLayerReadsOnlyTheStart() {
        // A text that fails when read past its first megabyte, as reading all the text would
        Blob huge = new AbstractBlob() {
            @Override
            public InputStream getStream() {
                return new InputStream() {
                    protected long count;

                    @Override
                    public int read() throws IOException {
                        if (++count > 1_000_000) {
                            throw new IOException("Read too far");
                        }
                        return 'x';
                    }
                };
            }
        };
        assertTrue(OCRPdfTextHelper.hasTextLayer(new SimpleBlobHolder(huge)));
    }

    @Test
    @WithFrameworkProperty(name = OCRFulltextConverter.PROP_ENABLED, value = "true")
    public void testEnabledOCRIsBounded() throws Exception {
        assertEquals(OCR_TEXT, fulltext(OCRTestUtils.imageBlob("ignored")));
        OCROptions options = MockOCRProvider.lastOptions;
        assertEquals(OCRFulltextConverter.DEFAULT_MAX_PAGES, options.maxPages());
        assertNotNull(options.timeLimit());
        assertTrue(options.timeLimit().toString(),
                options.timeLimit().compareTo(OCRFulltextConverter.DEFAULT_MAX_DURATION) <= 0);
        // And it ends before the transaction times out
        assertTrue(options.timeLimit().toSeconds() <= TransactionHelper.getTransactionTimeToLive()
                - OCRTimeLimits.TRANSACTION_MARGIN.toSeconds());
    }

    @Test
    @WithFrameworkProperty(name = OCRFulltextConverter.PROP_ENABLED, value = "true")
    @WithFrameworkProperty(name = OCRFulltextConverter.PROP_MAX_PAGES, value = "5")
    @WithFrameworkProperty(name = OCRFulltextConverter.PROP_MAX_DURATION, value = "30s")
    public void testEnabledOCRLimitsAreConfigurable() throws Exception {
        fulltext(OCRTestUtils.imageBlob("ignored"));
        OCROptions options = MockOCRProvider.lastOptions;
        assertEquals(5, options.maxPages());
        assertTrue(options.timeLimit().toString(), options.timeLimit().compareTo(Duration.ofSeconds(30)) <= 0
                && options.timeLimit().compareTo(Duration.ofSeconds(20)) > 0);
    }

    @Test
    @WithFrameworkProperty(name = OCRFulltextConverter.PROP_ENABLED, value = "true")
    public void testNoOCRNearTransactionTimeout() throws Exception {
        Blob image = OCRTestUtils.imageBlob("ignored");
        int calls = MockOCRProvider.CALLS.get();
        assertEquals(OCR_TEXT, fulltext(image));
        assertEquals(calls + 1, MockOCRProvider.CALLS.get());

        // Less than the margin is left before the transaction timeout: no OCR, the indexing goes on
        TransactionHelper.commitOrRollbackTransaction();
        TransactionHelper.startTransaction(30);
        assertEquals("", fulltext(image));
        assertEquals(calls + 1, MockOCRProvider.CALLS.get());
    }

    @Test
    @WithFrameworkProperty(name = OCRFulltextConverter.PROP_ENABLED, value = "true")
    public void testConcurrentOCRsAreLimited() throws Exception {
        MockOCRProvider.started = new CountDownLatch(1);
        MockOCRProvider.release = new CountDownLatch(1);
        Blob held = OCRTestUtils.imageBlob("held");
        var heldText = new AtomicReference<String>();
        var running = new Thread(() -> {
            try {
                heldText.set(fulltext(held));
            } catch (IOException e) {
                heldText.set(e.toString());
            }
        });
        try {
            running.start();
            assertTrue(MockOCRProvider.started.await(10, TimeUnit.SECONDS));
            int calls = MockOCRProvider.CALLS.get();
            // The only place (default 1) is taken: indexed without OCR, without waiting
            assertEquals("", fulltext(OCRTestUtils.imageBlob("no place")));
            assertEquals(calls, MockOCRProvider.CALLS.get());
        } finally {
            MockOCRProvider.release.countDown();
            running.join(10_000);
            MockOCRProvider.started = null;
            MockOCRProvider.release = null;
        }
        assertEquals(OCR_TEXT, heldText.get());
        // The OCR that ended released its place
        assertEquals(OCR_TEXT, fulltext(OCRTestUtils.imageBlob("released")));
    }

    @Test
    @WithFrameworkProperty(name = OCRFulltextConverter.PROP_ENABLED, value = "true")
    public void testEnabledOcrFailureDoesNotBreakIndexing() throws Exception {
        /*
         * The OCR fails, the fulltext is just empty. Not done by setting another default provider here: overriding a
         * class-level @WithFrameworkProperty in a method removes the property for the next methods (harness bug).
         */
        MockOCRProvider.onOCR = blob -> {
            throw new NuxeoException("OCR failed");
        };
        try {
            assertEquals("", fulltext(OCRTestUtils.imageBlob("failure")));
        } finally {
            MockOCRProvider.onOCR = null;
        }
    }

    @Test
    @WithFrameworkProperty(name = OCRFulltextConverter.PROP_ENABLED, value = "true")
    public void testEnabledInterruptedOCRIsRethrown() throws Exception {
        // The interruption is only in the cause: the interrupt status is set again
        MockOCRProvider.onOCR = blob -> {
            throw new NuxeoException("OCR failed", new InterruptedException());
        };
        try {
            // A blob of its own: the conversion service caches the results by digest
            fulltext(OCRTestUtils.imageBlob("interrupted"));
            fail("An interrupted OCR must not be indexed as an empty text");
        } catch (NuxeoException e) {
            // Also clears the interrupt status, for the next tests
            assertTrue(Thread.interrupted());
        } finally {
            MockOCRProvider.onOCR = null;
            Thread.interrupted();
        }
    }
}
