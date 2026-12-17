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
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;

import jakarta.inject.Inject;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.Blobs;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.ecm.core.test.CoreFeature;
import org.nuxeo.runtime.test.runner.Deploy;
import org.nuxeo.runtime.test.runner.Features;
import org.nuxeo.runtime.test.runner.FeaturesRunner;
import org.nuxeo.runtime.test.runner.HotDeployer;
import org.nuxeo.runtime.test.runner.WithFrameworkProperty;

import nuxeo.labs.ocr.tesseract.TesseractOCRProvider;

/**
 * Tests the provider registry and the choice of the default provider. No OCR engine is needed: the calls go to
 * {@link MockOCRProvider}.
 */
@RunWith(FeaturesRunner.class)
@Features(CoreFeature.class)
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core")
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-mock-provider-contrib.xml")
public class TestOCRService {

    protected static final Blob PDF = Blobs.createBlob("not a real pdf", "application/pdf", null, "file.pdf");

    @Inject
    protected OCRService ocrService;

    @Inject
    protected HotDeployer hotDeployer;

    @Test
    @Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-second-mock-provider-contrib.xml")
    public void testProvidersAreClosedWhenTheServiceStops() throws Exception {
        var mock = (MockOCRProvider) ocrService.getProvider(MockOCRProvider.NAME);
        var second = (MockOCRProvider) ocrService.getProvider("mock2");
        // Both fail: whatever the order, the second one is closed only if the first failure is caught
        MockOCRProvider.closeFails = true;
        try {
            // Stops and starts the components, as a hot reload does
            hotDeployer.deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-disable-tesseract-contrib.xml");
        } finally {
            MockOCRProvider.closeFails = false;
        }
        assertTrue(mock.closed);
        assertTrue(second.closed);

        assertEquals(List.of(MockOCRProvider.NAME, "mock2"), ocrService.getProviderNames());
        var restarted = (MockOCRProvider) ocrService.getProvider(MockOCRProvider.NAME);
        assertNotSame(mock, restarted);
        assertFalse(restarted.closed);
    }

    @Test
    public void testProvidersAreRegistered() {
        assertEquals(List.of(MockOCRProvider.NAME, TesseractOCRProvider.NAME), ocrService.getProviderNames());
        assertTrue(ocrService.getProvider(TesseractOCRProvider.NAME) instanceof TesseractOCRProvider);
        assertTrue(ocrService.getProvider(MockOCRProvider.NAME) instanceof MockOCRProvider);
    }

    @Test
    public void testTesseractIsTheDefaultProvider() {
        assertEquals(TesseractOCRProvider.NAME, ocrService.getDefaultProviderName());
        assertTrue(ocrService.getProvider(null) instanceof TesseractOCRProvider);
        assertTrue(ocrService.getProvider(" ") instanceof TesseractOCRProvider);
    }

    @Test
    public void testTesseractDefaultLanguages() {
        assertEquals("eng+fra", ocrService.getProvider(TesseractOCRProvider.NAME).getDefaultLanguages());
    }

    @Test
    @WithFrameworkProperty(name = TesseractOCRProvider.PROP_LANGUAGES, value = "deu")
    public void testTesseractDefaultLanguagesFromConfiguration() {
        assertEquals("deu", ocrService.getProvider(TesseractOCRProvider.NAME).getDefaultLanguages());
    }

    @Test
    @WithFrameworkProperty(name = OCRService.DEFAULT_PROVIDER_PROPERTY, value = MockOCRProvider.NAME)
    public void testDefaultProviderFromConfiguration() {
        assertEquals(MockOCRProvider.NAME, ocrService.getDefaultProviderName());
        OCRResult result = ocrService.ocr(PDF, null);
        assertEquals(MockOCRProvider.NAME, result.provider());
        assertEquals("mock text mocklang", result.text());
        assertNull(result.searchablePdf());
    }

    @Test
    public void testNamedProvider() {
        OCRResult result = ocrService.ocr(MockOCRProvider.NAME, PDF, OCROptions.searchablePdf("otherlang"));
        assertEquals("mock text otherlang", result.text());
        assertEquals("otherlang", result.languages());
        assertNotNull(result.searchablePdf());
        assertTrue(MockOCRProvider.lastOptions.searchablePdf());
    }

    @Test
    public void testUnknownProvider() {
        var e = assertThrows(NuxeoException.class, () -> ocrService.ocr("nope", PDF, null));
        assertTrue(e.getMessage(), e.getMessage().contains("Unknown OCR provider: nope"));
        assertEquals(400, e.getStatusCode());
    }

    @Test
    @WithFrameworkProperty(name = OCRService.DEFAULT_PROVIDER_PROPERTY, value = "nope")
    public void testUnknownDefaultProvider() {
        assertThrows(NuxeoException.class, () -> ocrService.ocr(PDF, null));
    }

    @Test
    public void testNullBlob() {
        assertThrows(NuxeoException.class, () -> ocrService.ocr(MockOCRProvider.NAME, null, null));
    }

    @Test
    public void testCanOCR() {
        assertTrue(ocrService.canOCR(MockOCRProvider.NAME, "image/png"));
        assertFalse(ocrService.canOCR(MockOCRProvider.NAME, "image/gif"));
        assertFalse(ocrService.canOCR(MockOCRProvider.NAME, null));
        assertFalse(ocrService.canOCR("nope", "image/png"));
    }

    @Test
    public void testCanOCRNormalizesTheMimeType() {
        // An alias of the mimetype registry, with parameters and in upper case
        assertTrue(ocrService.canOCR(MockOCRProvider.NAME, "image/pjpeg"));
        assertTrue(ocrService.canOCR(MockOCRProvider.NAME, " Image/PNG; charset=binary"));
        assertFalse(ocrService.canOCR(MockOCRProvider.NAME, "image/x-bitmap"));
    }

    @Test
    @Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-disable-tesseract-contrib.xml")
    public void testProviderCanBeDisabled() {
        assertEquals(List.of(MockOCRProvider.NAME), ocrService.getProviderNames());
        // Tesseract is still the configured default, but it is gone
        assertThrows(NuxeoException.class, () -> ocrService.getProvider(null));
    }
}
