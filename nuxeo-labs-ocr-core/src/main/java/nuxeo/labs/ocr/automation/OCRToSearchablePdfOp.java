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

import org.nuxeo.ecm.automation.core.Constants;
import org.nuxeo.ecm.automation.core.annotations.Context;
import org.nuxeo.ecm.automation.core.annotations.Operation;
import org.nuxeo.ecm.automation.core.annotations.OperationMethod;
import org.nuxeo.ecm.automation.core.annotations.Param;
import org.nuxeo.ecm.automation.core.util.Properties;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.api.NuxeoException;

import nuxeo.labs.ocr.OCRService;
import nuxeo.labs.ocr.OCRTimeLimits;

/**
 * Converts a scanned PDF or an image to a searchable PDF (the page images plus an invisible text layer).
 *
 * @since 2025.1
 */
@Operation(id = OCRToSearchablePdfOp.ID, category = Constants.CAT_CONVERSION, label = "OCR: To Searchable PDF", description = "Runs an OCR on the input blob (or on the blob of the input document, at xpath) and returns a searchable PDF: the page images plus an invisible text layer. The input document is not modified. provider is the name of the OCR provider (the default one if empty). languages depends on the provider; for Tesseract, join the codes with + (eng+fra). When empty, the provider uses its default. parameters holds provider-specific values (Tesseract: dpi, psm). The OCR runs in the request: the number of OCRs run at the same time by this operation and OCR.ExtractText is limited per server (nuxeo.labs.ocr.sync.max.concurrent), above which the call fails with a 503 status. A searchable PDF never misses pages: when the document has more pages than the provider's limit, or cannot be OCRed before the request times out, the call fails with a 413 status (Tesseract tells it after the first page). Use OCR.ProcessDocuments for long documents.")
public class OCRToSearchablePdfOp {

    public static final String ID = "OCR.ToSearchablePDF";

    protected static final int SC_PAYLOAD_TOO_LARGE = 413;

    @Context
    protected OCRService ocrService;

    @Param(name = "provider", required = false)
    protected String provider;

    @Param(name = "languages", required = false)
    protected String languages;

    @Param(name = "parameters", required = false)
    protected Properties parameters;

    @Param(name = "xpath", required = false, values = { OCROperationHelper.DEFAULT_XPATH })
    protected String xpath = OCROperationHelper.DEFAULT_XPATH;

    @OperationMethod
    public Blob run(DocumentModel doc) {
        return run(OCROperationHelper.getBlob(doc, xpath));
    }

    @OperationMethod
    public Blob run(Blob blob) {
        // Fails early, rather than at the transaction timeout, when the document cannot be done in time
        var options = OCROperationHelper.options(languages, true, parameters)
                                        .withTimeLimit(OCRTimeLimits.beforeTransactionTimeout());
        var result = OCROperationHelper.ocr(ocrService, provider, blob, options);
        // A searchable PDF missing pages would not tell it
        if (result.truncated()) {
            throw new NuxeoException("The OCR provider " + result.provider() + " did not process all the pages of "
                    + blob.getFilename() + ", no searchable PDF returned", SC_PAYLOAD_TOO_LARGE);
        }
        if (result.searchablePdf() == null) {
            throw new NuxeoException("The OCR provider " + result.provider() + " did not return a searchable PDF");
        }
        return result.searchablePdf();
    }
}
