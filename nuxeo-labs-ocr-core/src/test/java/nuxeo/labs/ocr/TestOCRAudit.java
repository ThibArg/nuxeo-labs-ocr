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

import org.junit.Test;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.api.event.DocumentEventTypes;
import org.nuxeo.ecm.core.api.security.SecurityConstants;
import org.nuxeo.runtime.test.runner.WithFrameworkProperty;

/**
 * Tests the audit entry added by the {@code ocrDone} event when {@code nuxeo.labs.ocr.audit.enabled} is true.
 */
@WithFrameworkProperty(name = OCRConstants.AUDIT_ENABLED_PROPERTY, value = "true")
public class TestOCRAudit extends AbstractTestOCRAudit {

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
    public void testSaveOfTheResultsStaysSilent() throws Exception {
        DocumentModel doc = createOCRedDocument();

        // Positive control: the audit does log the events of this document
        assertEquals(1, getEntries(doc, DocumentEventTypes.DOCUMENT_CREATED).size());
        assertEquals(0, getEntries(doc, DocumentEventTypes.DOCUMENT_UPDATED).size());
    }
}
