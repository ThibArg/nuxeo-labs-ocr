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
import org.nuxeo.ecm.automation.core.util.Properties;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.Blobs;
import org.nuxeo.ecm.core.api.DocumentModel;

import nuxeo.labs.ocr.OCRService;
import nuxeo.labs.ocr.OCRTimeLimits;

/**
 * Extracts the text of a PDF or an image by OCR.
 *
 * @since 2025.1
 */
@Operation(id = OCRExtractTextOp.ID, category = Constants.CAT_CONVERSION, label = "OCR: Extract Text", description = "Runs an OCR on the input blob (or on the blob of the input document, at xpath) and returns the result as a blob. With format=json (default), the blob is a JSON object with the fields provider, languages, pageCount, truncated (true when the provider stopped before the end of the document: page limit, or the OCR had to end before the request times out), durationMs and text. With format=text, it is the plain text. provider is the name of the OCR provider (the default one if empty). languages depends on the provider; for Tesseract, join the codes with + (eng+fra). When empty, the provider uses its default. parameters holds provider-specific values (Tesseract: dpi, psm). The OCR runs in the request: the number of OCRs run at the same time by this operation and OCR.ToSearchablePDF is limited per server (nuxeo.labs.ocr.sync.max.concurrent), above which the call fails with a 503 status. Use OCR.ProcessDocuments for long documents.")
public class OCRExtractTextOp {

    public static final String ID = "OCR.ExtractText";

    public static final String FORMAT_JSON = "json";

    public static final String FORMAT_TEXT = "text";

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

    @Param(name = "format", required = false, widget = Constants.W_OPTION, values = { FORMAT_JSON, FORMAT_TEXT })
    protected String format = FORMAT_JSON;

    @OperationMethod
    public Blob run(DocumentModel doc) {
        return run(OCROperationHelper.getBlob(doc, xpath));
    }

    @OperationMethod
    public Blob run(Blob blob) {
        // Ends before the request transaction times out: the text of the pages done is returned, flagged truncated
        var options = OCROperationHelper.options(languages, false, parameters)
                                        .withTimeLimit(OCRTimeLimits.beforeTransactionTimeout());
        var result = OCROperationHelper.ocr(ocrService, provider, blob, options);
        if (FORMAT_TEXT.equalsIgnoreCase(format)) {
            return Blobs.createBlob(result.text());
        }
        var json = new LinkedHashMap<String, Object>();
        json.put("provider", result.provider());
        json.put("languages", result.languages());
        json.put("pageCount", result.pageCount());
        json.put("truncated", result.truncated());
        json.put("durationMs", result.durationMs());
        json.put("text", result.text());
        return OCROperationHelper.jsonBlob(json);
    }
}
