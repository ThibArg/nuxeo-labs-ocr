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
package nuxeo.labs.ocr.automation;

import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.nuxeo.ecm.automation.core.util.Properties;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.Blobs;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.api.NuxeoException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import nuxeo.labs.ocr.OCROptions;

/**
 * Code shared by the OCR operations.
 *
 * @since 2025.1
 */
public final class OCROperationHelper {

    public static final String DEFAULT_XPATH = "file:content";

    protected static final ObjectMapper MAPPER = new ObjectMapper();

    protected static final int SC_BAD_REQUEST = 400;

    private OCROperationHelper() {
        // Utility class
    }

    /**
     * @return the blob of the document at the given xpath ({@code file:content} when blank)
     * @throws NuxeoException if the document has no blob there
     */
    public static Blob getBlob(DocumentModel doc, String xpath) {
        String path = StringUtils.defaultIfBlank(xpath, DEFAULT_XPATH);
        if (doc.getPropertyValue(path) instanceof Blob blob) {
            return blob;
        }
        throw new NuxeoException("No blob at " + path + " in the document " + doc.getId(), SC_BAD_REQUEST);
    }

    public static OCROptions options(String languages, boolean searchablePdf, Properties parameters) {
        return new OCROptions(languages, searchablePdf, parameters == null ? Map.of() : parameters);
    }

    public static Blob jsonBlob(Map<String, Object> values) {
        try {
            return Blobs.createJSONBlob(MAPPER.writeValueAsString(values));
        } catch (JsonProcessingException e) {
            throw new NuxeoException(e);
        }
    }
}
