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

import org.junit.Test;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.api.event.DocumentEventTypes;

/**
 * Tests that the {@code ocrDone} event is not audited by default, and not added to the {@code eventTypes} vocabulary.
 */
public class TestOCRAuditDisabled extends AbstractTestOCRAudit {

    @Test
    public void testOcrDoneIsNotAuditedByDefault() throws Exception {
        assertFalse(auditService.getAuditableEventNames().contains(OCRConstants.EVENT_OCR_DONE));

        DocumentModel doc = createOCRedDocument();

        // Positive control: the audit does log the events of this document
        assertEquals(1, getEntries(doc, DocumentEventTypes.DOCUMENT_CREATED).size());
        assertEquals(0, getEntries(doc, OCRConstants.EVENT_OCR_DONE).size());
    }

    @Test
    public void testOcrDoneIsNotAddedToTheEventTypes() {
        // getEventType checks the vocabulary of the platform is loaded
        assertNull(getEventType(OCRConstants.EVENT_OCR_DONE));
    }
}
