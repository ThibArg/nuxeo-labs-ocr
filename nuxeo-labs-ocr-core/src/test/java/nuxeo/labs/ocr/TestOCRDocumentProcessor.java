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
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.Serializable;
import java.nio.channels.ClosedByInterruptException;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.CoreSession;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.ecm.core.test.CoreFeature;
import org.nuxeo.runtime.test.runner.Deploy;
import org.nuxeo.runtime.test.runner.Features;
import org.nuxeo.runtime.test.runner.FeaturesRunner;
import org.nuxeo.runtime.test.runner.TransactionalFeature;
import org.nuxeo.runtime.test.runner.WithFrameworkProperty;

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
        OCRDoneTestListener.EVENTS.clear();
    }

    @After
    public void tearDown() {
        MockOCRProvider.onOCR = null;
        MockOCRProvider.fixedText = null;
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
}
