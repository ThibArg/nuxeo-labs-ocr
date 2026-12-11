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

import static org.junit.Assert.assertTrue;
import static org.nuxeo.audit.api.LogEntryConstants.LOG_DOC_UUID;
import static org.nuxeo.audit.api.LogEntryConstants.LOG_EVENT_ID;

import java.io.Serializable;
import java.util.List;

import jakarta.inject.Inject;

import org.junit.runner.RunWith;
import org.nuxeo.audit.api.AuditQueryBuilder;
import org.nuxeo.audit.api.LogEntry;
import org.nuxeo.audit.service.AuditBackend;
import org.nuxeo.audit.service.AuditService;
import org.nuxeo.audit.test.AuditFeature;
import org.nuxeo.ecm.core.api.CoreSession;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.query.sql.model.Predicates;
import org.nuxeo.ecm.core.test.CoreFeature;
import org.nuxeo.runtime.test.runner.Deploy;
import org.nuxeo.runtime.test.runner.Features;
import org.nuxeo.runtime.test.runner.FeaturesRunner;
import org.nuxeo.runtime.test.runner.TransactionalFeature;
import org.nuxeo.runtime.test.runner.WithFrameworkProperty;

/**
 * Base of the tests of the audit entry added by the {@code ocrDone} event. The audit property is read when the
 * components are loaded, so each value has its own subclass.
 */
@RunWith(FeaturesRunner.class)
// The AuditFeature must come first: it refuses to be deployed after the CoreFeature
@Features({ AuditFeature.class, CoreFeature.class })
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core")
@Deploy("nuxeo.labs.ocr.nuxeo-labs-ocr-core.tests:OSGI-INF/test-mock-provider-contrib.xml")
@WithFrameworkProperty(name = OCRService.DEFAULT_PROVIDER_PROPERTY, value = MockOCRProvider.NAME)
@WithFrameworkProperty(name = "nuxeo.labs.ocr.automatic.enabled", value = "true")
public abstract class AbstractTestOCRAudit {

    @Inject
    protected CoreSession session;

    @Inject
    protected TransactionalFeature txFeature;

    @Inject
    protected AuditService auditService;

    @Inject
    protected AuditBackend auditBackend;

    /**
     * Creates a document with a scan, waits for its automatic OCR and for the audit.
     */
    protected DocumentModel createOCRedDocument() throws Exception {
        DocumentModel doc = session.createDocumentModel("/", "scan", "File");
        doc.setPropertyValue("file:content", (Serializable) OCRTestUtils.scannedPdfBlob("ignored"));
        doc = session.createDocument(doc);
        // Once for the OCR work, once for the audit of the event fired by that work
        txFeature.nextTransaction();
        txFeature.nextTransaction();
        doc = session.getDocument(doc.getRef());
        assertTrue(doc.hasFacet(OCRConstants.FACET_OCR));
        return doc;
    }

    protected List<LogEntry> getEntries(DocumentModel doc, String eventId) {
        return auditBackend.queryLogs(new AuditQueryBuilder().predicate(Predicates.eq(LOG_DOC_UUID, doc.getId()))
                                                             .and(Predicates.eq(LOG_EVENT_ID, eventId)));
    }
}
