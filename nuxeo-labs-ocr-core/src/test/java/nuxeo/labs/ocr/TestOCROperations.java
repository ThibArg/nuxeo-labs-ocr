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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.Serializable;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import jakarta.inject.Inject;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.nuxeo.ecm.automation.AutomationService;
import org.nuxeo.ecm.automation.OperationContext;
import org.nuxeo.ecm.automation.OperationException;
import org.nuxeo.ecm.automation.core.util.Properties;
import org.nuxeo.ecm.automation.test.AutomationFeature;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.Blobs;
import org.nuxeo.ecm.core.api.CoreSession;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.runtime.api.Framework;
import org.nuxeo.runtime.test.runner.Deploy;
import org.nuxeo.runtime.test.runner.Features;
import org.nuxeo.runtime.test.runner.FeaturesRunner;
import org.nuxeo.runtime.test.runner.WithFrameworkProperty;
import org.nuxeo.runtime.transaction.TransactionHelper;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import nuxeo.labs.ocr.automation.OCRExtractTextOp;
import nuxeo.labs.ocr.automation.OCRGetInfoOp;
import nuxeo.labs.ocr.automation.OCROperationHelper;
import nuxeo.labs.ocr.automation.OCRToSearchablePdfOp;

/**
 * Tests the operations against {@link MockOCRProvider}: what they pass to the service and what they return.
 */
@RunWith(FeaturesRunner.class)
@Features(AutomationFeature.class)
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core")
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-mock-provider-contrib.xml")
public class TestOCROperations {

    protected static final ObjectMapper MAPPER = new ObjectMapper();

    @Inject
    protected CoreSession session;

    @Inject
    protected AutomationService automationService;

    protected Blob pdf() {
        return Blobs.createBlob("not a real pdf", "application/pdf", null, "file.pdf");
    }

    protected Blob run(String operationId, Object input, Map<String, Serializable> params)
            throws OperationException {
        try (var ctx = new OperationContext(session)) {
            ctx.setInput(input);
            return (Blob) automationService.run(ctx, operationId, params);
        }
    }

    protected Map<String, Serializable> mockParams() {
        var params = new HashMap<String, Serializable>();
        params.put("provider", MockOCRProvider.NAME);
        return params;
    }

    @Test
    public void testExtractTextAsJson() throws Exception {
        var params = mockParams();
        params.put("languages", "otherlang");
        var parameters = new Properties();
        parameters.put("psm", "6");
        params.put("parameters", parameters);

        // Read before the operation: it only decreases, in whole seconds
        int ttl = TransactionHelper.getTransactionTimeToLive();
        Blob result = run(OCRExtractTextOp.ID, pdf(), params);

        assertEquals("application/json", result.getMimeType());
        JsonNode json = MAPPER.readTree(result.getString());
        assertEquals(MockOCRProvider.NAME, json.get("provider").asText());
        assertEquals("otherlang", json.get("languages").asText());
        assertEquals(1, json.get("pageCount").asInt());
        assertFalse(json.get("truncated").asBoolean());
        assertEquals("mock text otherlang", json.get("text").asText());
        assertTrue(json.has("durationMs"));
        // The provider-specific parameters reached the provider, and no PDF was asked
        assertEquals("6", MockOCRProvider.lastOptions.parameters().get("psm"));
        assertFalse(MockOCRProvider.lastOptions.searchablePdf());
        // The OCR ends before the request transaction times out
        Duration timeLimit = MockOCRProvider.lastOptions.timeLimit();
        assertNotNull(timeLimit);
        assertTrue(timeLimit.toSeconds() <= ttl - 60);
    }

    @Test
    public void testExtractTextTruncated() throws Exception {
        MockOCRProvider.truncated = true;
        try {
            JsonNode json = MAPPER.readTree(run(OCRExtractTextOp.ID, pdf(), mockParams()).getString());
            assertTrue(json.get("truncated").asBoolean());
        } finally {
            MockOCRProvider.truncated = false;
        }
    }

    @Test
    public void testExtractTextAsText() throws Exception {
        var params = mockParams();
        params.put("format", "text");
        Blob result = run(OCRExtractTextOp.ID, pdf(), params);
        assertEquals("text/plain", result.getMimeType());
        assertEquals("mock text mocklang", result.getString());
    }

    @Test
    @WithFrameworkProperty(name = OCRService.DEFAULT_PROVIDER_PROPERTY, value = MockOCRProvider.NAME)
    public void testExtractTextWithDefaultProvider() throws Exception {
        Blob result = run(OCRExtractTextOp.ID, pdf(), new HashMap<>());
        assertEquals(MockOCRProvider.NAME, MAPPER.readTree(result.getString()).get("provider").asText());
    }

    @Test
    public void testExtractTextFromDocument() throws Exception {
        DocumentModel doc = session.createDocumentModel("/", "scan", "File");
        doc.setPropertyValue("file:content", (Serializable) pdf());
        doc = session.createDocument(doc);

        var params = mockParams();
        params.put("format", "text");
        assertEquals("mock text mocklang", run(OCRExtractTextOp.ID, doc, params).getString());

        // An explicit xpath without blob is an error, not an empty result
        params.put("xpath", "files:files/0/file");
        DocumentModel input = doc;
        assertThrows(NuxeoException.class, () -> run(OCRExtractTextOp.ID, input, params));
    }

    @Test
    public void testToSearchablePdf() throws Exception {
        Blob result = run(OCRToSearchablePdfOp.ID, pdf(), mockParams());
        assertEquals("application/pdf", result.getMimeType());
        assertEquals(MockOCRProvider.PDF_CONTENT, result.getString());
        assertTrue(MockOCRProvider.lastOptions.searchablePdf());
        // Fails before the request transaction times out, instead of at the timeout
        assertNotNull(MockOCRProvider.lastOptions.timeLimit());
    }

    @Test
    public void testToSearchablePdfTruncatedFails() throws Exception {
        MockOCRProvider.truncated = true;
        try {
            // A searchable PDF missing pages is never returned, whatever the provider
            var e = assertThrows(NuxeoException.class, () -> run(OCRToSearchablePdfOp.ID, pdf(), mockParams()));
            assertEquals(413, e.getStatusCode());
        } finally {
            MockOCRProvider.truncated = false;
        }
    }

    @Test
    @WithFrameworkProperty(name = OCROperationHelper.PROP_SYNC_MAX_CONCURRENT, value = "1")
    @WithFrameworkProperty(name = OCROperationHelper.PROP_SYNC_WAIT, value = "1s")
    public void testTooManyConcurrentOCRs() throws Exception {
        MockOCRProvider.started = new CountDownLatch(1);
        MockOCRProvider.release = new CountDownLatch(1);
        Blob blob = pdf();
        var running = new Thread(() -> OCROperationHelper.ocr(Framework.getService(OCRService.class),
                MockOCRProvider.NAME, blob, OCROptions.DEFAULT));
        try {
            running.start();
            assertTrue(MockOCRProvider.started.await(10, TimeUnit.SECONDS));

            var e = assertThrows(NuxeoException.class, () -> run(OCRExtractTextOp.ID, pdf(), mockParams()));
            assertEquals(503, e.getStatusCode());
            e = assertThrows(NuxeoException.class, () -> run(OCRToSearchablePdfOp.ID, pdf(), mockParams()));
            assertEquals(503, e.getStatusCode());
        } finally {
            MockOCRProvider.release.countDown();
            running.join(10_000);
            MockOCRProvider.started = null;
            MockOCRProvider.release = null;
        }
        // The OCR that ended released its place
        assertEquals("application/json", run(OCRExtractTextOp.ID, pdf(), mockParams()).getMimeType());
    }

    @Test
    @WithFrameworkProperty(name = OCROperationHelper.PROP_SYNC_MAX_CONCURRENT, value = "1")
    @WithFrameworkProperty(name = OCROperationHelper.PROP_SYNC_WAIT, value = "10s")
    public void testTimeLimitCountsTheWaitForAPlace() throws Exception {
        checkTimeLimitCountsTheWaitForAPlace(OCRExtractTextOp.ID);
        checkTimeLimitCountsTheWaitForAPlace(OCRToSearchablePdfOp.ID);
    }

    protected void checkTimeLimitCountsTheWaitForAPlace(String operationId) throws Exception {
        long waitMs = 2000;
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        MockOCRProvider.started = started;
        MockOCRProvider.release = release;
        Blob blob = pdf();
        var running = new Thread(() -> OCROperationHelper.ocr(Framework.getService(OCRService.class),
                MockOCRProvider.NAME, blob, OCROptions.DEFAULT));
        var releasing = new Thread(() -> {
            try {
                Thread.sleep(waitMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            release.countDown();
        });
        int ttl;
        long elapsed;
        try {
            running.start();
            assertTrue(started.await(10, TimeUnit.SECONDS));

            ttl = TransactionHelper.getTransactionTimeToLive();
            assertTrue(ttl > 70);
            long start = System.currentTimeMillis();
            releasing.start();
            run(operationId, pdf(), mockParams());
            elapsed = System.currentTimeMillis() - start;
        } finally {
            release.countDown();
            running.join(10_000);
            releasing.join(10_000);
            MockOCRProvider.started = null;
            MockOCRProvider.release = null;
        }
        // The call waited for the running OCR, and this wait was taken off its time limit
        assertTrue(elapsed >= waitMs);
        Duration timeLimit = MockOCRProvider.lastOptions.timeLimit();
        assertNotNull(timeLimit);
        assertTrue(operationId + ": " + timeLimit + ", ttl " + ttl,
                timeLimit.toSeconds() <= ttl - 60 - waitMs / 1000);
    }

    @Test
    public void testUnknownProvider() {
        var params = new HashMap<String, Serializable>();
        params.put("provider", "nope");
        assertThrows(NuxeoException.class, () -> run(OCRExtractTextOp.ID, pdf(), params));
    }

    @Test
    public void testGetInfo() throws Exception {
        Blob result = run(OCRGetInfoOp.ID, null, new HashMap<>());
        JsonNode json = MAPPER.readTree(result.getString());
        assertEquals("tesseract", json.get("defaultProvider").asText());
        JsonNode providers = json.get("providers");
        assertEquals(2, providers.size());

        JsonNode mock = providers.get(0);
        assertEquals(MockOCRProvider.NAME, mock.get("name").asText());
        assertTrue(mock.get("available").asBoolean());
        assertEquals(MockOCRProvider.DEFAULT_LANGUAGES, mock.get("defaultLanguages").asText());
        assertEquals(2, mock.get("availableLanguages").size());
        assertEquals(3, mock.get("supportedMimeTypes").size());

        JsonNode tesseract = providers.get(1);
        assertEquals("tesseract", tesseract.get("name").asText());
        assertEquals("eng+fra", tesseract.get("defaultLanguages").asText());
        assertEquals(5, tesseract.get("supportedMimeTypes").size());
    }
}
