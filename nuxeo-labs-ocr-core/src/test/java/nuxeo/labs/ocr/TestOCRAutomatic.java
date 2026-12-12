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
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.io.Serializable;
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
import org.nuxeo.ecm.core.api.CoreSession;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.api.VersioningOption;
import org.nuxeo.ecm.core.test.CoreFeature;
import org.nuxeo.ecm.platform.commandline.executor.api.CommandLineExecutorService;
import org.nuxeo.runtime.test.runner.Deploy;
import org.nuxeo.runtime.test.runner.Features;
import org.nuxeo.runtime.test.runner.FeaturesRunner;
import org.nuxeo.runtime.test.runner.TransactionalFeature;
import org.nuxeo.runtime.test.runner.WithFrameworkProperty;

import nuxeo.labs.ocr.OCRDoneTestListener.Received;
import nuxeo.labs.ocr.automatic.OCRDocumentProcessor;

/**
 * Tests the automatic OCR, enabled for PDF and PNG blobs at {@code file:content} and {@code files:files/0/file}. The
 * OCR is done by {@link MockOCRProvider}, whose call counter tells whether an OCR ran.
 * <p>
 * "Nothing happened" assertions always come after {@code nextTransaction()}, which waits for the scheduled works:
 * without it they would pass before the work had a chance to run.
 */
@RunWith(FeaturesRunner.class)
@Features(CoreFeature.class)
@Deploy("org.nuxeo.ecm.platform.dublincore")
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core")
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-mock-provider-contrib.xml")
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-automatic-enabled-contrib.xml")
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-ocrdone-listener-contrib.xml")
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-ocr-doctype-contrib.xml")
@WithFrameworkProperty(name = OCRService.DEFAULT_PROVIDER_PROPERTY, value = MockOCRProvider.NAME)
public class TestOCRAutomatic {

    protected static final String OCR_TEXT = "mock text mocklang";

    protected static final String PDF_TEXT = "This PDF has a real text layer, long enough to be left alone by the "
            + "automatic OCR.";

    @Inject
    protected CoreSession session;

    @Inject
    protected TransactionalFeature txFeature;

    @Inject
    protected CommandLineExecutorService commandLineService;

    @Before
    public void setUp() {
        MockOCRProvider.CALLS.set(0);
        OCRDoneTestListener.EVENTS.clear();
    }

    @After
    public void tearDown() {
        MockOCRProvider.truncated = false;
        MockOCRProvider.fixedText = null;
    }

    protected DocumentModel createFile(String name, Blob blob) {
        DocumentModel doc = session.createDocumentModel("/", name, "File");
        doc.setPropertyValue("dc:title", name);
        doc.setPropertyValue("file:content", (Serializable) blob);
        return session.createDocument(doc);
    }

    /** Waits for the OCR works and returns the document as it is now. */
    protected DocumentModel afterWorks(DocumentModel doc) {
        txFeature.nextTransaction();
        return session.getDocument(doc.getRef());
    }

    protected List<Map<String, Serializable>> results(DocumentModel doc) {
        return OCRDocumentProcessor.getResults(doc);
    }

    protected Blob textFile() {
        Blob blob = Blobs.createBlob("just some text", "text/plain");
        blob.setFilename("note.txt");
        return blob;
    }

    @Test
    public void testScannedPdfIsOCRed() throws Exception {
        DocumentModel doc = createFile("scan", OCRTestUtils.scannedPdfBlob("ignored"));
        doc = afterWorks(doc);

        assertTrue(doc.hasFacet(OCRConstants.FACET_OCR));
        assertEquals(1, results(doc).size());
        Map<String, Serializable> result = results(doc).get(0);
        assertEquals("file:content", result.get(OCRConstants.RESULT_XPATH));
        assertEquals(MockOCRProvider.NAME, result.get(OCRConstants.RESULT_PROVIDER));
        assertEquals(MockOCRProvider.DEFAULT_LANGUAGES, result.get(OCRConstants.RESULT_LANGUAGES));
        assertEquals(OCR_TEXT, result.get(OCRConstants.RESULT_TEXT));
        assertEquals(1L, result.get(OCRConstants.RESULT_PAGE_COUNT));
        assertEquals(Boolean.FALSE, result.get(OCRConstants.RESULT_TRUNCATED));
        assertNotNull(result.get(OCRConstants.RESULT_DATE));
        Blob blob = (Blob) doc.getPropertyValue("file:content");
        assertNotNull(blob.getDigest());
        assertEquals(blob.getDigest(), result.get(OCRConstants.RESULT_DIGEST));
        // The usual property path works too
        assertEquals(OCR_TEXT, doc.getPropertyValue("ocr:results/0/text"));
        assertEquals(1, MockOCRProvider.CALLS.get());
    }

    @Test
    public void testTextPdfIsNotOCRed() throws Exception {
        assumeTrue("pdftotext is not installed", commandLineService.getCommandAvailability("pdftotext").isAvailable());
        DocumentModel doc = createFile("text", OCRTestUtils.textPdfBlob(PDF_TEXT));
        doc = afterWorks(doc);

        assertFalse(doc.hasFacet(OCRConstants.FACET_OCR));
        assertEquals(0, MockOCRProvider.CALLS.get());
        assertTrue(OCRDoneTestListener.EVENTS.isEmpty());
    }

    @Test
    public void testMimeTypeNotConfiguredIsIgnored() {
        DocumentModel doc = createFile("note", textFile());
        doc = afterWorks(doc);

        assertFalse(doc.hasFacet(OCRConstants.FACET_OCR));
        assertEquals(0, MockOCRProvider.CALLS.get());
    }

    @Test
    public void testOtherPropertyModifiedDoesNotOCRAgain() throws Exception {
        DocumentModel doc = createFile("scan", OCRTestUtils.scannedPdfBlob("ignored"));
        doc = afterWorks(doc);
        assertEquals(1, MockOCRProvider.CALLS.get());

        doc.setPropertyValue("dc:title", "A new title");
        doc = session.saveDocument(doc);
        doc = afterWorks(doc);

        assertEquals("A new title", doc.getPropertyValue("dc:title"));
        assertEquals(1, MockOCRProvider.CALLS.get());
        assertEquals(1, results(doc).size());
    }

    @Test
    public void testOCRSaveIsSilent() throws Exception {
        DocumentModel doc = createFile("scan", OCRTestUtils.scannedPdfBlob("ignored"));
        // Positive control: the Dublin Core listener is there, so an ordinary save would change these values
        Serializable modified = doc.getPropertyValue("dc:modified");
        assertNotNull(modified);
        assertEquals("Administrator", doc.getPropertyValue("dc:lastContributor"));

        doc = afterWorks(doc);

        assertEquals(1, results(doc).size());
        assertEquals(modified, doc.getPropertyValue("dc:modified"));
        assertEquals("Administrator", doc.getPropertyValue("dc:lastContributor"));
        assertTrue(session.getVersions(doc.getRef()).isEmpty());
    }

    @Test
    public void testCheckedInDocumentStaysCheckedIn() throws Exception {
        DocumentModel doc = createFile("scan", OCRTestUtils.scannedPdfBlob("ignored"));
        session.checkIn(doc.getRef(), VersioningOption.MINOR, null);
        doc = afterWorks(doc);

        // The OCR result is stored on the live document without checking it out nor versioning it again
        assertEquals(1, results(doc).size());
        assertFalse(doc.isCheckedOut());
        assertEquals("0.1", doc.getVersionLabel());
        assertEquals(1, session.getVersions(doc.getRef()).size());
        // The version created by the check in was not OCRed on its own
        assertEquals(1, MockOCRProvider.CALLS.get());
    }

    @Test
    public void testBlobReplaced() throws Exception {
        DocumentModel doc = createFile("scan", OCRTestUtils.scannedPdfBlob("ignored"));
        doc = afterWorks(doc);
        String firstDigest = (String) results(doc).get(0).get(OCRConstants.RESULT_DIGEST);

        doc.setPropertyValue("file:content", (Serializable) OCRTestUtils.imageBlob("other"));
        doc = session.saveDocument(doc);
        // The result of the previous blob is gone with the save, before the new OCR runs
        assertFalse(doc.hasFacet(OCRConstants.FACET_OCR));

        doc = afterWorks(doc);
        assertEquals(1, results(doc).size());
        String secondDigest = (String) results(doc).get(0).get(OCRConstants.RESULT_DIGEST);
        assertNotEquals(firstDigest, secondDigest);
        assertEquals(((Blob) doc.getPropertyValue("file:content")).getDigest(), secondDigest);
        assertEquals(2, MockOCRProvider.CALLS.get());
    }

    @Test
    public void testBlobRemoved() throws Exception {
        DocumentModel doc = createFile("scan", OCRTestUtils.scannedPdfBlob("ignored"));
        doc = afterWorks(doc);
        assertTrue(doc.hasFacet(OCRConstants.FACET_OCR));

        doc.setPropertyValue("file:content", null);
        doc = session.saveDocument(doc);
        doc = afterWorks(doc);

        assertFalse(doc.hasFacet(OCRConstants.FACET_OCR));
        assertEquals(1, MockOCRProvider.CALLS.get());
    }

    @Test
    public void testLastResultRemovedWithFacetOnTheType() throws Exception {
        DocumentModel doc = session.createDocumentModel("/", "scan", "OCRFile");
        doc.setPropertyValue("file:content", (Serializable) OCRTestUtils.scannedPdfBlob("ignored"));
        doc = afterWorks(session.createDocument(doc));
        assertEquals(1, results(doc).size());

        doc.setPropertyValue("file:content", null);
        doc = session.saveDocument(doc);
        // The facet of the type stays, its last result is gone with the save
        assertTrue(doc.hasFacet(OCRConstants.FACET_OCR));
        assertTrue(results(doc).isEmpty());
        assertTrue(results(afterWorks(doc)).isEmpty());
    }

    @Test
    public void testBlobReplacedByOneThatNeedsNoOCR() throws Exception {
        DocumentModel doc = createFile("scan", OCRTestUtils.scannedPdfBlob("ignored"));
        doc = afterWorks(doc);
        assertTrue(doc.hasFacet(OCRConstants.FACET_OCR));

        doc.setPropertyValue("file:content", (Serializable) textFile());
        doc = session.saveDocument(doc);
        doc = afterWorks(doc);

        // No stale text from the previous blob
        assertFalse(doc.hasFacet(OCRConstants.FACET_OCR));
        assertEquals(1, MockOCRProvider.CALLS.get());
    }

    @Test
    public void testTwoXPaths() throws Exception {
        DocumentModel doc = session.createDocumentModel("/", "two", "File");
        doc.setPropertyValue("file:content", (Serializable) OCRTestUtils.scannedPdfBlob("ignored"));
        var attachment = new HashMap<String, Serializable>();
        attachment.put("file", (Serializable) OCRTestUtils.imageBlob("ignored"));
        doc.setPropertyValue("files:files", new ArrayList<>(List.of(attachment)));
        doc = session.createDocument(doc);
        doc = afterWorks(doc);

        assertEquals(2, results(doc).size());
        assertEquals(List.of("file:content", "files:files/0/file"),
                results(doc).stream().map(r -> (String) r.get(OCRConstants.RESULT_XPATH)).sorted().toList());
        assertEquals(2, MockOCRProvider.CALLS.get());

        // Replacing one blob only OCRs that one, and keeps the result of the other
        doc.setPropertyValue("file:content", (Serializable) OCRTestUtils.imageBlob("another"));
        doc = session.saveDocument(doc);
        doc = afterWorks(doc);
        assertEquals(2, results(doc).size());
        assertEquals(3, MockOCRProvider.CALLS.get());
    }

    @Test
    public void testProxyIsIgnored() throws Exception {
        DocumentModel folder = session.createDocument(session.createDocumentModel("/", "folder", "Folder"));
        DocumentModel doc = createFile("scan", OCRTestUtils.scannedPdfBlob("ignored"));
        doc = afterWorks(doc);
        assertEquals(1, MockOCRProvider.CALLS.get());

        session.createProxy(doc.getRef(), folder.getRef());
        afterWorks(doc);
        assertEquals(1, MockOCRProvider.CALLS.get());
    }

    @Test
    public void testDisableFlag() throws Exception {
        DocumentModel doc = session.createDocumentModel("/", "scan", "File");
        doc.setPropertyValue("file:content", (Serializable) OCRTestUtils.scannedPdfBlob("ignored"));
        doc.putContextData(OCRConstants.DISABLE_OCR_LISTENER, Boolean.TRUE);
        doc = session.createDocument(doc);
        doc = afterWorks(doc);

        assertFalse(doc.hasFacet(OCRConstants.FACET_OCR));
        assertEquals(0, MockOCRProvider.CALLS.get());
    }

    @Test
    @WithFrameworkProperty(name = OCRConstants.TEXT_MAX_CHARS_PROPERTY, value = "9")
    public void testStoredTextIsCut() throws Exception {
        DocumentModel doc = afterWorks(createFile("scan", OCRTestUtils.scannedPdfBlob("ignored")));

        Map<String, Serializable> result = results(doc).get(0);
        assertEquals(OCR_TEXT.substring(0, 9), result.get(OCRConstants.RESULT_TEXT));
        assertEquals(Boolean.TRUE, result.get(OCRConstants.RESULT_TRUNCATED));
    }

    @Test
    @WithFrameworkProperty(name = OCRConstants.TEXT_MAX_CHARS_PROPERTY, value = "0")
    public void testNoTextLimit() throws Exception {
        MockOCRProvider.fixedText = "x".repeat(OCRConstants.DEFAULT_TEXT_MAX_CHARS + 1);
        DocumentModel doc = afterWorks(createFile("scan", OCRTestUtils.scannedPdfBlob("ignored")));

        Map<String, Serializable> result = results(doc).get(0);
        assertEquals(MockOCRProvider.fixedText, result.get(OCRConstants.RESULT_TEXT));
        assertEquals(Boolean.FALSE, result.get(OCRConstants.RESULT_TRUNCATED));
    }

    @Test
    public void testTruncatedResultIsFlagged() throws Exception {
        MockOCRProvider.truncated = true;
        DocumentModel doc = afterWorks(createFile("scan", OCRTestUtils.scannedPdfBlob("ignored")));

        Map<String, Serializable> result = results(doc).get(0);
        assertEquals(OCR_TEXT, result.get(OCRConstants.RESULT_TEXT));
        assertEquals(Boolean.TRUE, result.get(OCRConstants.RESULT_TRUNCATED));
    }

    @Test
    public void testOcrDoneEvent() throws Exception {
        DocumentModel doc = createFile("scan", OCRTestUtils.scannedPdfBlob("ignored"));
        assertTrue(OCRDoneTestListener.EVENTS.isEmpty());
        doc = afterWorks(doc);

        assertEquals(1, OCRDoneTestListener.EVENTS.size());
        Received event = OCRDoneTestListener.EVENTS.get(0);
        assertEquals(doc.getId(), event.docId());
        assertEquals(List.of("file:content"), event.xpaths());
        // The listener sees the document with its results
        assertTrue(event.hasOcrFacet());

        // A change that triggers no OCR fires no event
        doc.setPropertyValue("dc:title", "A new title");
        doc = session.saveDocument(doc);
        afterWorks(doc);
        assertEquals(1, OCRDoneTestListener.EVENTS.size());
    }
}
