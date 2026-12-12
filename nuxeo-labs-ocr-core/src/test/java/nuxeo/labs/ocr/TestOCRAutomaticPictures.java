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
import static org.nuxeo.ecm.platform.picture.api.ImagingDocumentConstants.PICTURE_VIEWS_PROPERTY;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.Blobs;
import org.nuxeo.ecm.core.api.CoreSession;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.event.EventService;
import org.nuxeo.ecm.core.event.impl.DocumentEventContext;
import org.nuxeo.ecm.core.test.CoreFeature;
import org.nuxeo.ecm.core.work.api.WorkManager;
import org.nuxeo.ecm.platform.picture.api.PictureView;
import org.nuxeo.ecm.platform.picture.recompute.RecomputeViewsAction.RecomputeViewsComputation;
import org.nuxeo.runtime.test.runner.Deploy;
import org.nuxeo.runtime.test.runner.Features;
import org.nuxeo.runtime.test.runner.FeaturesRunner;
import org.nuxeo.runtime.test.runner.TransactionalFeature;
import org.nuxeo.runtime.test.runner.WithFrameworkProperty;

import nuxeo.labs.ocr.automatic.OCRDocumentProcessor;
import nuxeo.labs.ocr.automatic.OCRWork;

/**
 * Tests the automatic OCR of Picture documents, enabled by the nuxeo.conf properties: the main file is OCRed from
 * one of its views, once they are computed.
 * <p>
 * Only the Picture type is deployed, not the listeners of the platform that compute the views (they need ImageMagick).
 * The tests do their job: they set the views, as Nuxeo does (placeholders at upload, then the computed views), and
 * fire {@code pictureViewsGenerationDone}. The views are fake JPEG blobs: {@link MockOCRProvider} does not read them,
 * and records the last one it received.
 */
@RunWith(FeaturesRunner.class)
@Features(CoreFeature.class)
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core")
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-mock-provider-contrib.xml")
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-ocrdone-listener-contrib.xml")
@Deploy("org.nuxeo.ecm.platform.tag:OSGI-INF/faceted-tag-service-core-types.xml")
@Deploy("org.nuxeo.ecm.platform.picture.core:OSGI-INF/picture-schemas-contrib.xml")
@WithFrameworkProperty(name = OCRService.DEFAULT_PROVIDER_PROPERTY, value = MockOCRProvider.NAME)
@WithFrameworkProperty(name = "nuxeo.labs.ocr.automatic.enabled", value = "true")
@WithFrameworkProperty(name = "nuxeo.labs.ocr.automatic.pictures.enabled", value = "true")
public class TestOCRAutomaticPictures {

    protected static final String OCR_TEXT = "mock text mocklang";

    // Name of the view Nuxeo sets while the views are computed (PictureViewsHelper.DEFAULT_PICTURE_VIEW_PATH)
    protected static final String PLACEHOLDER = "empty_picture.png";

    protected static final List<String> ALL_VIEWS = List.of("Thumbnail", "Small", "Medium", "FullHD",
            "OriginalJpeg");

    @Inject
    protected CoreSession session;

    @Inject
    protected TransactionalFeature txFeature;

    @Inject
    protected EventService eventService;

    @Inject
    protected WorkManager workManager;

    @Before
    public void setUp() {
        MockOCRProvider.CALLS.set(0);
        MockOCRProvider.lastBlob = null;
        OCRDoneTestListener.EVENTS.clear();
    }

    /** A main file the OCR cannot read, as a Photoshop file. */
    protected Blob original(String name) {
        Blob blob = Blobs.createBlob("not an image the OCR can read: " + name, "image/vnd.adobe.photoshop");
        blob.setFilename(name + ".psd");
        return blob;
    }

    protected Map<String, Serializable> view(String title, String filename, Blob content) {
        content.setFilename(filename);
        var view = new HashMap<String, Serializable>();
        view.put(PictureView.FIELD_TITLE, title);
        view.put(PictureView.FIELD_FILENAME, filename);
        view.put(PictureView.FIELD_CONTENT, (Serializable) content);
        return view;
    }

    /** The views as Nuxeo computes them: JPEG images named after the view and the main file. */
    protected List<Map<String, Serializable>> computedViews(String name, List<String> titles) {
        var views = new ArrayList<Map<String, Serializable>>();
        for (String title : titles) {
            String filename = title + "_" + name + ".jpg";
            views.add(view(title, filename, Blobs.createBlob("jpeg " + filename, "image/jpeg")));
        }
        return views;
    }

    /** The views as Nuxeo sets them when the main file is uploaded, before they are computed. */
    protected List<Map<String, Serializable>> placeholderViews() {
        var views = new ArrayList<Map<String, Serializable>>();
        for (String title : ALL_VIEWS) {
            views.add(view(title, PLACEHOLDER, Blobs.createBlob("png placeholder", "image/png")));
        }
        return views;
    }

    protected DocumentModel createPicture(String name, Blob main, List<Map<String, Serializable>> views) {
        DocumentModel doc = session.createDocumentModel("/", name, "Picture");
        doc.setPropertyValue("dc:title", name);
        doc.setPropertyValue("file:content", (Serializable) main);
        doc.setPropertyValue(PICTURE_VIEWS_PROPERTY, (Serializable) views);
        return session.createDocument(doc);
    }

    /** Does what Nuxeo does once it has computed the views: saves them and fires the event, then waits. */
    protected DocumentModel viewsComputed(DocumentModel doc, List<Map<String, Serializable>> views) {
        doc.setPropertyValue(PICTURE_VIEWS_PROPERTY, (Serializable) views);
        doc = session.saveDocument(doc);
        var ctx = new DocumentEventContext(session, session.getPrincipal(), doc);
        eventService.fireEvent(ctx.newEvent(RecomputeViewsComputation.PICTURE_VIEWS_GENERATION_DONE_EVENT));
        return afterWorks(doc);
    }

    /** Waits for the OCR works and returns the document as it is now. */
    protected DocumentModel afterWorks(DocumentModel doc) {
        txFeature.nextTransaction();
        return session.getDocument(doc.getRef());
    }

    protected List<Map<String, Serializable>> results(DocumentModel doc) {
        return OCRDocumentProcessor.getResults(doc);
    }

    protected String digest(DocumentModel doc) {
        return ((Blob) doc.getPropertyValue("file:content")).getDigest();
    }

    // ==================== Main cases ====================

    @Test
    public void testOriginalJpegViewIsOCRed() {
        DocumentModel doc = createPicture("photo", original("photo"), placeholderViews());
        doc = afterWorks(doc);
        // Not OCRed at upload
        assertEquals(0, MockOCRProvider.CALLS.get());
        assertFalse(doc.hasFacet(OCRConstants.FACET_OCR));

        doc = viewsComputed(doc, computedViews("photo", ALL_VIEWS));

        assertEquals(1, MockOCRProvider.CALLS.get());
        assertEquals("OriginalJpeg_photo.jpg", MockOCRProvider.lastBlob.getFilename());
        assertEquals(1, results(doc).size());
        Map<String, Serializable> result = results(doc).get(0);
        // The result belongs to the main file
        assertEquals("file:content", result.get(OCRConstants.RESULT_XPATH));
        assertEquals(digest(doc), result.get(OCRConstants.RESULT_DIGEST));
        assertEquals("OriginalJpeg", result.get(OCRConstants.RESULT_VIEW));
        assertEquals(OCR_TEXT, result.get(OCRConstants.RESULT_TEXT));
        assertEquals("OriginalJpeg", doc.getPropertyValue("ocr:results/0/view"));

        assertEquals(1, OCRDoneTestListener.EVENTS.size());
        assertEquals(List.of("file:content"), OCRDoneTestListener.EVENTS.get(0).xpaths());
    }

    @Test
    public void testUploadedPdfIsNotOCRed() throws Exception {
        // A PDF is OCRed at upload with this configuration, but not the main file of a Picture. Not even when its
        // views are already there (an import, for example): the OCR waits for the event
        DocumentModel doc = createPicture("scan", OCRTestUtils.scannedPdfBlob("ignored"),
                computedViews("scan", ALL_VIEWS));
        doc = afterWorks(doc);
        assertEquals(0, MockOCRProvider.CALLS.get());
        assertFalse(doc.hasFacet(OCRConstants.FACET_OCR));

        doc = viewsComputed(doc, computedViews("scan", ALL_VIEWS));
        assertEquals(1, MockOCRProvider.CALLS.get());
        assertEquals("OriginalJpeg", results(doc).get(0).get(OCRConstants.RESULT_VIEW));
    }

    @Test
    public void testFileIsStillOCRedAtUpload() throws Exception {
        // Positive control: documents that are not Pictures are not affected
        DocumentModel doc = session.createDocumentModel("/", "scan", "File");
        doc.setPropertyValue("file:content", (Serializable) OCRTestUtils.scannedPdfBlob("ignored"));
        doc = session.createDocument(doc);
        doc = afterWorks(doc);

        assertEquals(1, MockOCRProvider.CALLS.get());
        assertEquals("scan.pdf", MockOCRProvider.lastBlob.getFilename());
        assertNull(results(doc).get(0).get(OCRConstants.RESULT_VIEW));
    }

    // ==================== Choice of the view ====================

    @Test
    public void testFullHDWhenNoOriginalJpeg() {
        DocumentModel doc = createPicture("photo", original("photo"), placeholderViews());
        doc = viewsComputed(doc, computedViews("photo", List.of("Thumbnail", "Small", "Medium", "FullHD")));

        assertEquals("FullHD_photo.jpg", MockOCRProvider.lastBlob.getFilename());
        assertEquals("FullHD", results(doc).get(0).get(OCRConstants.RESULT_VIEW));
    }

    @Test
    public void testViewTheProviderCannotReadIsSkipped() {
        // When Nuxeo cannot convert the main file, a view holds a copy of it
        var views = computedViews("photo", List.of("FullHD"));
        views.add(view("OriginalJpeg", "OriginalJpeg_photo.psd", original("photo")));
        DocumentModel doc = createPicture("photo", original("photo"), placeholderViews());
        doc = viewsComputed(doc, views);

        assertEquals(1, MockOCRProvider.CALLS.get());
        assertEquals("FullHD", results(doc).get(0).get(OCRConstants.RESULT_VIEW));
    }

    @Test
    public void testPlaceholderViewsAreNotOCRed() {
        // Nuxeo could not compute the views: the placeholders stay, and the event is fired anyway
        DocumentModel doc = createPicture("photo", original("photo"), placeholderViews());
        doc = viewsComputed(doc, placeholderViews());

        assertEquals(0, MockOCRProvider.CALLS.get());
        assertFalse(doc.hasFacet(OCRConstants.FACET_OCR));
        assertTrue(OCRDoneTestListener.EVENTS.isEmpty());
    }

    @Test
    @Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-automatic-pictures-contrib.xml")
    public void testConfiguredView() {
        DocumentModel doc = createPicture("photo", original("photo"), placeholderViews());
        doc = viewsComputed(doc, computedViews("photo", ALL_VIEWS));

        assertEquals("Medium_photo.jpg", MockOCRProvider.lastBlob.getFilename());
        assertEquals("Medium", results(doc).get(0).get(OCRConstants.RESULT_VIEW));
    }

    // ==================== Life of the document ====================

    @Test
    public void testViewsComputedAgainDoNotOCRAgain() {
        DocumentModel doc = createPicture("photo", original("photo"), placeholderViews());
        doc = viewsComputed(doc, computedViews("photo", ALL_VIEWS));
        assertEquals(1, MockOCRProvider.CALLS.get());

        // Same main file: an administrator computed the views again
        doc = viewsComputed(doc, computedViews("photo", ALL_VIEWS));
        assertEquals(1, MockOCRProvider.CALLS.get());
        assertEquals(1, results(doc).size());
    }

    @Test
    public void testMainFileReplaced() {
        DocumentModel doc = createPicture("photo", original("photo"), placeholderViews());
        doc = viewsComputed(doc, computedViews("photo", ALL_VIEWS));
        String firstDigest = (String) results(doc).get(0).get(OCRConstants.RESULT_DIGEST);

        // As Nuxeo does, the views are placeholders again in the save that replaces the file
        doc.setPropertyValue("file:content", (Serializable) original("other"));
        doc.setPropertyValue(PICTURE_VIEWS_PROPERTY, (Serializable) placeholderViews());
        doc = session.saveDocument(doc);
        // The result of the previous file is gone with the save, and the new file is not OCRed yet
        assertFalse(doc.hasFacet(OCRConstants.FACET_OCR));
        doc = afterWorks(doc);
        assertEquals(1, MockOCRProvider.CALLS.get());

        doc = viewsComputed(doc, computedViews("other", ALL_VIEWS));
        assertEquals(2, MockOCRProvider.CALLS.get());
        assertEquals("OriginalJpeg_other.jpg", MockOCRProvider.lastBlob.getFilename());
        assertEquals(1, results(doc).size());
        String secondDigest = (String) results(doc).get(0).get(OCRConstants.RESULT_DIGEST);
        assertEquals(digest(doc), secondDigest);
        assertFalse(firstDigest.equals(secondDigest));
    }

    @Test
    public void testExistingPictureIsOCRedFromItsView() {
        // A Picture created before the automatic OCR was enabled: its views are there, no event is coming
        DocumentModel doc = createPicture("photo", original("photo"), computedViews("photo", ALL_VIEWS));
        doc = afterWorks(doc);
        assertEquals(0, MockOCRProvider.CALLS.get());

        // What OCR.ProcessDocuments schedules: all the XPaths of the configuration
        workManager.schedule(new OCRWork(session.getRepositoryName(), doc.getId(), List.of(), false), true);
        doc = afterWorks(doc);

        assertEquals(1, MockOCRProvider.CALLS.get());
        assertEquals("file:content", results(doc).get(0).get(OCRConstants.RESULT_XPATH));
        assertEquals("OriginalJpeg", results(doc).get(0).get(OCRConstants.RESULT_VIEW));
    }

    @Test
    @Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-automatic-enabled-contrib.xml")
    public void testPicturesNotHandled() throws Exception {
        // This contribution has no <pictures>: the main file is handled as any other, PNG being accepted
        DocumentModel doc = createPicture("photo", OCRTestUtils.imageBlob("ignored"), placeholderViews());
        doc = afterWorks(doc);
        assertEquals(1, MockOCRProvider.CALLS.get());
        assertEquals("scan.png", MockOCRProvider.lastBlob.getFilename());
        assertNull(results(doc).get(0).get(OCRConstants.RESULT_VIEW));

        // And the views being computed changes nothing
        doc = viewsComputed(doc, computedViews("photo", ALL_VIEWS));
        assertEquals(1, MockOCRProvider.CALLS.get());
    }
}
