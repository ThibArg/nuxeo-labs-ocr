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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.api.event.DocumentEventTypes;
import org.nuxeo.ecm.core.api.security.SecurityConstants;
import org.nuxeo.ecm.directory.Session;
import org.nuxeo.runtime.api.Framework;
import org.nuxeo.runtime.test.runner.WithFrameworkProperty;

import nuxeo.labs.ocr.audit.OCRAuditComponent;

/**
 * Tests the audit entry added by the {@code ocrDone} event when {@code nuxeo.labs.ocr.audit.enabled} is true, and the
 * row of the {@code eventTypes} vocabulary added at startup.
 */
@WithFrameworkProperty(name = OCRConstants.AUDIT_ENABLED_PROPERTY, value = "true")
public class TestOCRAudit extends AbstractTestOCRAudit {

    protected static final String VOCABULARY_SCHEMA = "vocabulary";

    protected static final String LABEL = "label";

    /** Key of the server translations (OSGI-INF/l10n/messages_*.properties). */
    protected static final String LABEL_KEY = "nuxeo.labs.audit.event.ocrDone";

    @Test
    public void testOcrDoneIsAudited() throws Exception {
        assertTrue(auditService.getAuditableEventNames().contains(OCRConstants.EVENT_OCR_DONE));

        DocumentModel doc = createOCRedDocument();

        var entries = getEntries(doc, OCRConstants.EVENT_OCR_DONE);
        assertEquals(1, entries.size());
        var entry = entries.get(0);
        assertEquals("OCR text stored: file:content (mock, mocklang, 1 page(s))", entry.getComment());
        assertEquals(SecurityConstants.SYSTEM_USERNAME, entry.getPrincipalName());
    }

    @Test
    public void testTruncatedIsInTheComment() throws Exception {
        MockOCRProvider.truncated = true;
        try {
            DocumentModel doc = createOCRedDocument();

            var entries = getEntries(doc, OCRConstants.EVENT_OCR_DONE);
            assertEquals("OCR text stored: file:content (mock, mocklang, 1 page(s), truncated)",
                    entries.get(0).getComment());
        } finally {
            MockOCRProvider.truncated = false;
        }
    }

    @Test
    public void testFailedIsInTheComment() throws Exception {
        MockOCRProvider.failed = true;
        try {
            DocumentModel doc = createOCRedDocument();

            var entries = getEntries(doc, OCRConstants.EVENT_OCR_DONE);
            assertEquals("OCR text stored: file:content (mock, mocklang, 1 page(s), truncated, failed)",
                    entries.get(0).getComment());
        } finally {
            MockOCRProvider.failed = false;
        }
    }

    @Test
    public void testSaveOfTheResultsStaysSilent() throws Exception {
        DocumentModel doc = createOCRedDocument();

        // Positive control: the audit does log the events of this document
        assertEquals(1, getEntries(doc, DocumentEventTypes.DOCUMENT_CREATED).size());
        assertEquals(0, getEntries(doc, DocumentEventTypes.DOCUMENT_UPDATED).size());
    }

    @Test
    public void testOcrDoneIsAddedToTheEventTypes() {
        DocumentModel row = getEventType(OCRConstants.EVENT_OCR_DONE);
        assertNotNull(row);
        assertEquals(LABEL_KEY, row.getProperty(VOCABULARY_SCHEMA, LABEL));
    }

    @Test
    public void testEventTypeRemovedIsAddedAgain() {
        try (Session dirSession = directoryService.open(OCRAuditComponent.EVENT_TYPES_DIRECTORY)) {
            dirSession.deleteEntry(OCRConstants.EVENT_OCR_DONE);
        }
        assertNull(getEventType(OCRConstants.EVENT_OCR_DONE));

        // Nuxeo restarts
        getAuditComponent().registerEventTypes();

        DocumentModel row = getEventType(OCRConstants.EVENT_OCR_DONE);
        assertNotNull(row);
        assertEquals(LABEL_KEY, row.getProperty(VOCABULARY_SCHEMA, LABEL));
    }

    @Test
    public void testEventTypeChangedByAnAdministratorIsKept() {
        setEventTypeLabel("Custom label");
        try {
            // Nuxeo restarts
            getAuditComponent().registerEventTypes();

            DocumentModel row = getEventType(OCRConstants.EVENT_OCR_DONE);
            assertEquals("Custom label", row.getProperty(VOCABULARY_SCHEMA, LABEL));
        } finally {
            setEventTypeLabel(LABEL_KEY);
        }
    }

    protected OCRAuditComponent getAuditComponent() {
        return (OCRAuditComponent) Framework.getRuntime().getComponent("nuxeo.labs.ocr.audit");
    }

    protected void setEventTypeLabel(String label) {
        try (Session dirSession = directoryService.open(OCRAuditComponent.EVENT_TYPES_DIRECTORY)) {
            DocumentModel row = dirSession.getEntry(OCRConstants.EVENT_OCR_DONE);
            row.setProperty(VOCABULARY_SCHEMA, LABEL, label);
            dirSession.updateEntry(row);
        }
    }
}
