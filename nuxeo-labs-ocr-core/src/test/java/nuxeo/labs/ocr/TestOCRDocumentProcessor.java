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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.Serializable;
import java.nio.channels.ClosedByInterruptException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.Blobs;
import org.nuxeo.ecm.core.api.CoreInstance;
import org.nuxeo.ecm.core.api.CoreSession;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.ecm.core.test.CoreFeature;
import org.nuxeo.runtime.test.runner.Deploy;
import org.nuxeo.runtime.test.runner.Features;
import org.nuxeo.runtime.test.runner.FeaturesRunner;
import org.nuxeo.runtime.test.runner.TransactionalFeature;
import org.nuxeo.runtime.test.runner.WithFrameworkProperty;
import org.nuxeo.runtime.transaction.TransactionHelper;

import nuxeo.labs.ocr.automatic.OCRDocumentProcessor;

/**
 * Tests {@link OCRDocumentProcessor#process}, called directly. The automatic OCR is not enabled: no listener reacts to
 * the saves of the tests, and the default configuration applies (PDF at {@code file:content}). The OCR is done by
 * {@link MockOCRProvider}, whose {@code onOCR} hook runs while the OCR is in progress.
 */
@RunWith(FeaturesRunner.class)
@Features(CoreFeature.class)
@Deploy("org.nuxeo.ecm.platform.dublincore")
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core")
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-mock-provider-contrib.xml")
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-ocrdone-listener-contrib.xml")
@WithFrameworkProperty(name = OCRService.DEFAULT_PROVIDER_PROPERTY, value = MockOCRProvider.NAME)
public class TestOCRDocumentProcessor {

    @Inject
    protected CoreSession session;

    @Inject
    protected TransactionalFeature txFeature;

    @Before
    public void setUp() {
        MockOCRProvider.CALLS.set(0);
        MockOCRProvider.lastInTransaction = null;
        OCRDoneTestListener.EVENTS.clear();
    }

    @After
    public void tearDown() {
        MockOCRProvider.onOCR = null;
        MockOCRProvider.fixedText = null;
        MockOCRProvider.failed = false;
    }

    protected DocumentModel createFile(String name, Blob blob) {
        DocumentModel doc = session.createDocumentModel("/", name, "File");
        doc.setPropertyValue("file:content", (Serializable) blob);
        doc = session.createDocument(doc);
        txFeature.nextTransaction();
        return doc;
    }

    protected List<String> process(DocumentModel doc, List<String> xpaths) {
        return OCRDocumentProcessor.process(session.getRepositoryName(), doc.getId(), xpaths, false);
    }

    protected DocumentModel reload(DocumentModel doc) {
        return session.getDocument(doc.getRef());
    }

    @Test
    public void testInterruptedOCRIsRethrown() throws Exception {
        DocumentModel doc = createFile("scan", OCRTestUtils.scannedPdfBlob("ignored"));
        MockOCRProvider.onOCR = blob -> {
            // What the JDK does when the thread is interrupted while it copies a file, wrapped by the provider
            Thread.currentThread().interrupt();
            throw new NuxeoException("OCR failed", new ClosedByInterruptException());
        };
        try {
            process(doc, null);
            fail("An interrupted OCR must not end as an ordinary failure");
        } catch (NuxeoException e) {
            // Also clears the interrupt status, for the next tests
            assertTrue(Thread.interrupted());
        } finally {
            Thread.interrupted();
        }
        assertFalse(reload(doc).hasFacet(OCRConstants.FACET_OCR));
        assertTrue(OCRDoneTestListener.EVENTS.isEmpty());
    }

    @Test
    public void testResultStoredMeanwhileIsNotStoredAgain() throws Exception {
        DocumentModel doc = createFile("scan", OCRTestUtils.scannedPdfBlob("ignored"));
        // Another work OCRs and stores the same blob while this OCR is in progress
        MockOCRProvider.onOCR = blob -> {
            MockOCRProvider.onOCR = null;
            assertEquals(List.of("file:content"), process(doc, null));
        };
        assertEquals(List.of(), process(doc, null));

        assertEquals(2, MockOCRProvider.CALLS.get());
        assertEquals(1, OCRDoneTestListener.EVENTS.size());
        assertEquals(1, OCRDocumentProcessor.getResults(reload(doc)).size());
    }

    @Test
    public void testForcedResultReplacesTheStoredOne() throws Exception {
        DocumentModel doc = createFile("scan", OCRTestUtils.scannedPdfBlob("ignored"));
        assertEquals(List.of("file:content"), process(doc, null));

        MockOCRProvider.fixedText = "forced text";
        assertEquals(List.of("file:content"),
                OCRDocumentProcessor.process(session.getRepositoryName(), doc.getId(), null, true));
        List<Map<String, Serializable>> results = OCRDocumentProcessor.getResults(reload(doc));
        assertEquals(1, results.size());
        assertEquals("forced text", results.get(0).get(OCRConstants.RESULT_TEXT));
        assertEquals(2, OCRDoneTestListener.EVENTS.size());
    }

    @Test
    public void testResultOfAFailedOCRIsOCRedAgain() throws Exception {
        DocumentModel doc = createFile("scan", OCRTestUtils.scannedPdfBlob("ignored"));
        // A later chunk failed: the pages before it are stored, without the digest
        MockOCRProvider.failed = true;
        MockOCRProvider.fixedText = "first pages";
        assertEquals(List.of("file:content"), process(doc, null));
        Map<String, Serializable> result = OCRDocumentProcessor.getResults(reload(doc)).get(0);
        assertEquals("first pages", result.get(OCRConstants.RESULT_TEXT));
        assertEquals(Boolean.TRUE, result.get(OCRConstants.RESULT_TRUNCATED));
        assertEquals(Boolean.TRUE, result.get(OCRConstants.RESULT_FAILED));
        assertNull(result.get(OCRConstants.RESULT_DIGEST));
        assertEquals(1, OCRDoneTestListener.EVENTS.size());

        // OCRed again without force, and the complete result replaces the partial one
        MockOCRProvider.failed = false;
        MockOCRProvider.fixedText = "whole text";
        assertEquals(List.of("file:content"), process(doc, null));
        assertEquals(2, MockOCRProvider.CALLS.get());
        List<Map<String, Serializable>> results = OCRDocumentProcessor.getResults(reload(doc));
        assertEquals(1, results.size());
        result = results.get(0);
        assertEquals("whole text", result.get(OCRConstants.RESULT_TEXT));
        assertEquals(Boolean.FALSE, result.get(OCRConstants.RESULT_TRUNCATED));
        assertEquals(Boolean.FALSE, result.get(OCRConstants.RESULT_FAILED));
        assertEquals(reload(doc).getPropertyValue("file:content/digest"), result.get(OCRConstants.RESULT_DIGEST));
        assertEquals(2, OCRDoneTestListener.EVENTS.size());

        // Positive control: a complete result is not OCRed again
        assertEquals(List.of(), process(doc, null));
        assertEquals(2, MockOCRProvider.CALLS.get());
    }

    @Test
    public void testFailedOCRDoesNotReplaceACompleteResult() throws Exception {
        DocumentModel doc = createFile("scan", OCRTestUtils.scannedPdfBlob("ignored"));
        MockOCRProvider.fixedText = "whole text";
        assertEquals(List.of("file:content"), process(doc, null));

        MockOCRProvider.failed = true;
        MockOCRProvider.fixedText = "first pages";
        assertEquals(List.of(),
                OCRDocumentProcessor.process(session.getRepositoryName(), doc.getId(), null, true));
        assertEquals(2, MockOCRProvider.CALLS.get());
        Map<String, Serializable> result = OCRDocumentProcessor.getResults(reload(doc)).get(0);
        assertEquals("whole text", result.get(OCRConstants.RESULT_TEXT));
        assertEquals(Boolean.FALSE, result.get(OCRConstants.RESULT_FAILED));
        assertEquals(1, OCRDoneTestListener.EVENTS.size());
    }

    @Test
    public void testOCRRunsOutsideAnyTransaction() throws Exception {
        DocumentModel doc = createFile("scan", OCRTestUtils.scannedPdfBlob("ignored"));
        // A work runs in a transaction too: a long OCR in it would be killed when it times out
        assertTrue(TransactionHelper.isTransactionActive());
        assertEquals(List.of("file:content"), process(doc, null));

        assertEquals(Boolean.FALSE, MockOCRProvider.lastInTransaction);
        assertTrue(TransactionHelper.isTransactionActive());
    }

    @Test
    public void testBlobReplacedDuringTheOCRIsNotStored() throws Exception {
        DocumentModel doc = createFile("scan", OCRTestUtils.scannedPdfBlob("ignored"));
        String repositoryName = session.getRepositoryName();
        MockOCRProvider.onOCR = blob -> TransactionHelper.runInTransaction(
                () -> CoreInstance.doPrivileged(repositoryName, (CoreSession s) -> {
                    DocumentModel current = s.getDocument(doc.getRef());
                    current.setPropertyValue("file:content", (Serializable) Blobs.createBlob("replaced"));
                    s.saveDocument(current);
                }));
        assertEquals(List.of(), process(doc, null));

        assertEquals(1, MockOCRProvider.CALLS.get());
        assertFalse(reload(doc).hasFacet(OCRConstants.FACET_OCR));
        assertTrue(OCRDoneTestListener.EVENTS.isEmpty());
    }

    @Test
    public void testOCRFailureDoesNotStopTheOtherBlobs() throws Exception {
        DocumentModel doc = session.createDocumentModel("/", "two", "File");
        doc.setPropertyValue("file:content", (Serializable) OCRTestUtils.scannedPdfBlob("ignored"));
        Blob failing = OCRTestUtils.scannedPdfBlob("ignored");
        failing.setFilename("failing.pdf");
        var attachment = new HashMap<String, Serializable>();
        attachment.put("file", (Serializable) failing);
        doc.setPropertyValue("files:files", new ArrayList<>(List.of(attachment)));
        doc = session.createDocument(doc);
        txFeature.nextTransaction();
        MockOCRProvider.onOCR = blob -> {
            if ("failing.pdf".equals(blob.getFilename())) {
                throw new NuxeoException("OCR failed");
            }
        };
        assertEquals(List.of("file:content"), process(doc, List.of("files:files/0/file", "file:content")));

        assertEquals(2, MockOCRProvider.CALLS.get());
        List<Map<String, Serializable>> results = OCRDocumentProcessor.getResults(reload(doc));
        assertEquals(1, results.size());
        assertEquals("file:content", results.get(0).get(OCRConstants.RESULT_XPATH));
        assertEquals(1, OCRDoneTestListener.EVENTS.size());
    }
}
