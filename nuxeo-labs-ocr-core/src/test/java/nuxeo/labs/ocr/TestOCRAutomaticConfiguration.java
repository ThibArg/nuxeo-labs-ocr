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

import java.io.Serializable;
import java.util.List;

import jakarta.inject.Inject;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.nuxeo.ecm.core.api.CoreSession;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.test.CoreFeature;
import org.nuxeo.runtime.test.runner.Deploy;
import org.nuxeo.runtime.test.runner.Features;
import org.nuxeo.runtime.test.runner.FeaturesRunner;
import org.nuxeo.runtime.test.runner.TransactionalFeature;
import org.nuxeo.runtime.test.runner.WithFrameworkProperty;

import nuxeo.labs.ocr.automatic.OCRAutomaticConfiguration;

/**
 * Tests the {@code automatic} extension point: the default contribution of the plugin (off), and the document type
 * and facet filters. The contributions that enable the automatic OCR are deployed per test.
 */
@RunWith(FeaturesRunner.class)
@Features(CoreFeature.class)
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core")
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-mock-provider-contrib.xml")
@WithFrameworkProperty(name = OCRService.DEFAULT_PROVIDER_PROPERTY, value = MockOCRProvider.NAME)
public class TestOCRAutomaticConfiguration {

    @Inject
    protected CoreSession session;

    @Inject
    protected OCRService ocrService;

    @Inject
    protected TransactionalFeature txFeature;

    @Before
    public void setUp() {
        MockOCRProvider.CALLS.set(0);
    }

    protected DocumentModel createScan() throws Exception {
        return createScan("scan", null);
    }

    protected DocumentModel createScan(String name, String facet) throws Exception {
        DocumentModel doc = session.createDocumentModel("/", name, "File");
        if (facet != null) {
            doc.addFacet(facet);
        }
        doc.setPropertyValue("file:content", (Serializable) OCRTestUtils.scannedPdfBlob("ignored"));
        doc = session.createDocument(doc);
        txFeature.nextTransaction();
        return session.getDocument(doc.getRef());
    }

    @Test
    public void testDisabledByDefault() throws Exception {
        OCRAutomaticConfiguration config = ocrService.getAutomaticConfiguration();
        assertFalse(config.enabled());
        assertEquals(List.of("application/pdf"), config.mimeTypes());
        assertEquals(List.of("file:content"), config.xpaths());
        assertTrue(config.docTypes().isEmpty());
        assertTrue(config.facets().isEmpty());
        assertFalse(config.picturesEnabled());
        assertEquals(List.of("OriginalJpeg", "FullHD"), config.pictureViews());

        DocumentModel doc = createScan();
        assertFalse(doc.hasFacet(OCRConstants.FACET_OCR));
        assertEquals(0, MockOCRProvider.CALLS.get());
    }

    @Test
    @Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-automatic-enabled-contrib.xml")
    public void testContributionReplacesTheDefaultOne() {
        OCRAutomaticConfiguration config = ocrService.getAutomaticConfiguration();
        assertTrue(config.enabled());
        assertEquals(List.of("application/pdf", "image/png"), config.mimeTypes());
        assertEquals(List.of("file:content", "files:files/0/file"), config.xpaths());
        // No <pictures> element: Picture documents are not handled, the views get their default value
        assertFalse(config.picturesEnabled());
        assertEquals(List.of("OriginalJpeg", "FullHD"), config.pictureViews());
    }

    @Test
    public void testMimeTypesAreNormalized() {
        var config = new OCRAutomaticConfiguration(true, List.of("image/jpeg", "image/x-bitmap"), List.of(), List.of(),
                List.of(), false, List.of());
        // Aliases of the mimetype registry, on both sides, parameters and case
        assertTrue(config.acceptsMimeType("image/pjpeg"));
        assertTrue(config.acceptsMimeType("Image/JPEG; charset=binary"));
        assertTrue(config.acceptsMimeType("image/bmp"));
        assertFalse(config.acceptsMimeType("image/png"));
        assertFalse(config.acceptsMimeType(null));
    }

    @Test
    @Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-automatic-doctype-file-contrib.xml")
    public void testDocumentTypeAccepted() throws Exception {
        OCRAutomaticConfiguration config = ocrService.getAutomaticConfiguration();
        assertEquals(List.of("File"), config.docTypes());
        // Lists left out of the contribution get their default value
        assertEquals(List.of("application/pdf"), config.mimeTypes());
        assertEquals(List.of("file:content"), config.xpaths());

        DocumentModel doc = createScan();
        assertTrue(doc.hasFacet(OCRConstants.FACET_OCR));
        assertEquals(1, MockOCRProvider.CALLS.get());
    }

    @Test
    @Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-automatic-doctype-note-contrib.xml")
    public void testDocumentTypeFilteredOut() throws Exception {
        assertTrue(ocrService.getAutomaticConfiguration().enabled());
        assertEquals(List.of("Note"), ocrService.getAutomaticConfiguration().docTypes());

        // Same document as in testDocumentTypeAccepted, where it is OCRed
        DocumentModel doc = createScan();
        assertFalse(doc.hasFacet(OCRConstants.FACET_OCR));
        assertEquals(0, MockOCRProvider.CALLS.get());
    }

    @Test
    @Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-automatic-facet-contrib.xml")
    public void testFacet() throws Exception {
        OCRAutomaticConfiguration config = ocrService.getAutomaticConfiguration();
        assertEquals(List.of("OCRTestFacet"), config.facets());
        assertTrue(config.docTypes().isEmpty());

        DocumentModel withFacet = createScan("withFacet", "OCRTestFacet");
        assertTrue(withFacet.hasFacet(OCRConstants.FACET_OCR));
        assertEquals(1, MockOCRProvider.CALLS.get());

        DocumentModel withoutFacet = createScan("withoutFacet", null);
        assertFalse(withoutFacet.hasFacet(OCRConstants.FACET_OCR));
        assertEquals(1, MockOCRProvider.CALLS.get());
    }

    @Test
    @Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-automatic-doctype-facet-contrib.xml")
    public void testDocumentTypeOrFacet() throws Exception {
        OCRAutomaticConfiguration config = ocrService.getAutomaticConfiguration();
        assertEquals(List.of("Note"), config.docTypes());
        assertEquals(List.of("OCRTestFacet"), config.facets());

        // Not a Note, but it has the facet
        DocumentModel withFacet = createScan("withFacet", "OCRTestFacet");
        assertTrue(withFacet.hasFacet(OCRConstants.FACET_OCR));
        assertEquals(1, MockOCRProvider.CALLS.get());

        DocumentModel withoutFacet = createScan("withoutFacet", null);
        assertFalse(withoutFacet.hasFacet(OCRConstants.FACET_OCR));
        assertEquals(1, MockOCRProvider.CALLS.get());
    }
}
