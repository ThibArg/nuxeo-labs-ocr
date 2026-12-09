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
import static org.junit.Assert.assertTrue;

import java.io.Serializable;
import java.util.List;

import jakarta.inject.Inject;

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

/**
 * Tests that the automatic OCR is switched on by the nuxeo.conf property alone, with no XML contribution. The
 * property is read when the components are loaded, hence a class of its own with the property set on the class.
 */
@RunWith(FeaturesRunner.class)
@Features(CoreFeature.class)
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core")
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-mock-provider-contrib.xml")
@WithFrameworkProperty(name = OCRService.DEFAULT_PROVIDER_PROPERTY, value = MockOCRProvider.NAME)
@WithFrameworkProperty(name = "nuxeo.labs.ocr.automatic.enabled", value = "true")
public class TestOCRAutomaticProperty {

    @Inject
    protected CoreSession session;

    @Inject
    protected OCRService ocrService;

    @Inject
    protected TransactionalFeature txFeature;

    @Test
    public void testEnabledFromProperty() throws Exception {
        var config = ocrService.getAutomaticConfiguration();
        assertTrue(config.enabled());
        assertEquals(List.of("application/pdf"), config.mimeTypes());
        assertEquals(List.of("file:content"), config.xpaths());

        DocumentModel doc = session.createDocumentModel("/", "scan", "File");
        doc.setPropertyValue("file:content", (Serializable) OCRTestUtils.scannedPdfBlob("ignored"));
        doc = session.createDocument(doc);
        txFeature.nextTransaction();
        doc = session.getDocument(doc.getRef());

        assertTrue(doc.hasFacet(OCRConstants.FACET_OCR));
        assertEquals("mock text mocklang", doc.getPropertyValue("ocr:results/0/text"));
    }
}
