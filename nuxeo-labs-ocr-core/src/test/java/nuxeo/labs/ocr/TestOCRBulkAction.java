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
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.Serializable;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.nuxeo.ecm.automation.AutomationService;
import org.nuxeo.ecm.automation.OperationContext;
import org.nuxeo.ecm.automation.test.AutomationFeature;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.Blobs;
import org.nuxeo.ecm.core.api.CoreSession;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.ecm.core.bulk.BulkService;
import org.nuxeo.ecm.core.bulk.CoreBulkFeature;
import org.nuxeo.ecm.core.bulk.message.BulkStatus;
import org.nuxeo.ecm.core.test.CoreFeature;
import org.nuxeo.runtime.test.runner.Deploy;
import org.nuxeo.runtime.test.runner.Features;
import org.nuxeo.runtime.test.runner.FeaturesRunner;
import org.nuxeo.runtime.test.runner.TransactionalFeature;
import org.nuxeo.runtime.test.runner.WithFrameworkProperty;

import com.fasterxml.jackson.databind.ObjectMapper;

import nuxeo.labs.ocr.automation.OCRProcessDocumentsOp;

/**
 * Tests the OCR of existing documents with {@code OCR.ProcessDocuments}. The automatic OCR is left off (default
 * configuration: PDF at {@code file:content}), so the documents are created without any OCR, as content that was
 * there before the feature.
 */
@RunWith(FeaturesRunner.class)
@Features({ AutomationFeature.class, CoreBulkFeature.class })
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core")
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-mock-provider-contrib.xml")
@WithFrameworkProperty(name = OCRService.DEFAULT_PROVIDER_PROPERTY, value = MockOCRProvider.NAME)
public class TestOCRBulkAction {

    protected static final ObjectMapper MAPPER = new ObjectMapper();

    protected static final String QUERY = "SELECT * FROM File";

    @Inject
    protected CoreSession session;

    @Inject
    protected CoreFeature coreFeature;

    @Inject
    protected AutomationService automationService;

    @Inject
    protected BulkService bulkService;

    @Inject
    protected TransactionalFeature txFeature;

    @Before
    public void setUp() throws Exception {
        MockOCRProvider.CALLS.set(0);
        for (int i = 0; i < 3; i++) {
            createFile("scan" + i, OCRTestUtils.scannedPdfBlob("ignored " + i));
        }
        Blob text = Blobs.createBlob("just some text", "text/plain");
        text.setFilename("note.txt");
        createFile("note", text);
        txFeature.nextTransaction();
        // The automatic OCR is off: nothing was OCRed at creation
        assertEquals(0, MockOCRProvider.CALLS.get());
    }

    protected void createFile(String name, Blob blob) {
        DocumentModel doc = session.createDocumentModel("/", name, "File");
        doc.setPropertyValue("file:content", (Serializable) blob);
        session.createDocument(doc);
    }

    /** Runs the operation, then waits for the bulk command and for the OCR works it scheduled. */
    protected void processDocuments(CoreSession userSession, boolean force) throws Exception {
        Map<String, Serializable> params = new HashMap<>();
        params.put("query", QUERY);
        params.put("force", force);
        Blob result;
        try (var ctx = new OperationContext(userSession)) {
            result = (Blob) automationService.run(ctx, OCRProcessDocumentsOp.ID, params);
        }
        String commandId = MAPPER.readTree(result.getString()).get("commandId").asText();
        txFeature.nextTransaction();
        assertTrue("The bulk command did not complete", bulkService.await(commandId, Duration.ofSeconds(60)));
        assertEquals(BulkStatus.State.COMPLETED, bulkService.getStatus(commandId).getState());
        assertEquals(4, bulkService.getStatus(commandId).getProcessed());
        txFeature.nextTransaction();
    }

    @Test
    public void testProcessDocuments() throws Exception {
        processDocuments(session, false);

        // The 3 scans are OCRed, the text file is not
        assertEquals(3, MockOCRProvider.CALLS.get());
        for (DocumentModel doc : session.query(QUERY)) {
            boolean isScan = doc.getName().startsWith("scan");
            assertEquals(doc.getName(), isScan, doc.hasFacet(OCRConstants.FACET_OCR));
            if (isScan) {
                assertEquals("file:content", doc.getPropertyValue("ocr:results/0/xpath"));
                assertEquals("mock text mocklang", doc.getPropertyValue("ocr:results/0/text"));
            }
        }
    }

    @Test
    public void testAlreadyOCRedAreSkippedUnlessForced() throws Exception {
        processDocuments(session, false);
        assertEquals(3, MockOCRProvider.CALLS.get());

        processDocuments(session, false);
        assertEquals(3, MockOCRProvider.CALLS.get());

        processDocuments(session, true);
        assertEquals(6, MockOCRProvider.CALLS.get());
        // Forcing replaces the results, it does not add to them
        for (DocumentModel doc : session.query(QUERY + " WHERE ecm:mixinType = 'OCR'")) {
            assertEquals(1, ((List<?>) doc.getPropertyValue(OCRConstants.PROP_RESULTS)).size());
        }
    }

    @Test
    public void testReservedToAdministrators() {
        CoreSession bobSession = coreFeature.getCoreSession("bob");
        assertFalse(bobSession.getPrincipal().isAdministrator());
        var e = assertThrows(NuxeoException.class, () -> processDocuments(bobSession, false));
        assertEquals(403, e.getStatusCode());
        txFeature.nextTransaction();
        assertEquals(0, MockOCRProvider.CALLS.get());
    }
}
