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

import java.util.LinkedHashMap;

import org.nuxeo.ecm.automation.core.Constants;
import org.nuxeo.ecm.automation.core.annotations.Context;
import org.nuxeo.ecm.automation.core.annotations.Operation;
import org.nuxeo.ecm.automation.core.annotations.OperationMethod;
import org.nuxeo.ecm.automation.core.annotations.Param;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.CoreSession;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.ecm.core.bulk.BulkService;
import org.nuxeo.ecm.core.bulk.message.BulkCommand;

import nuxeo.labs.ocr.automatic.OCRBulkAction;

/**
 * Schedules the OCR of the documents returned by a query, for the content that was there before the automatic OCR
 * was enabled. Reserved to administrators.
 *
 * @since 2025.1
 */
@Operation(id = OCRProcessDocumentsOp.ID, category = Constants.CAT_CONVERSION, label = "OCR: Process Documents", description = "Schedules the OCR of the documents returned by the NXQL query, as the automatic OCR does for new content: same mime types, XPaths, document types and facets (the 'automatic' configuration, whether it is enabled or not), default provider, results stored in ocr:results. Blobs already OCRed are skipped unless force is true. Reserved to administrators. Returns a JSON blob with the commandId of the bulk command, which is completed when the OCRs are scheduled; the ocrDone event tells when a document is done.")
public class OCRProcessDocumentsOp {

    public static final String ID = "OCR.ProcessDocuments";

    protected static final int SC_FORBIDDEN = 403;

    @Context
    protected CoreSession session;

    @Context
    protected BulkService bulkService;

    @Param(name = "query")
    protected String query;

    @Param(name = "force", required = false)
    protected boolean force;

    @OperationMethod
    public Blob run() {
        var principal = session.getPrincipal();
        if (!principal.isAdministrator()) {
            throw new NuxeoException("Only an administrator can run " + ID, SC_FORBIDDEN);
        }
        var command = new BulkCommand.Builder(OCRBulkAction.ACTION_NAME, query,
                principal.getName()).repository(session.getRepositoryName())
                                    .param(OCRBulkAction.PARAM_FORCE, force)
                                    .build();
        String commandId = bulkService.submit(command);

        var json = new LinkedHashMap<String, Object>();
        json.put("commandId", commandId);
        return OCROperationHelper.jsonBlob(json);
    }
}
