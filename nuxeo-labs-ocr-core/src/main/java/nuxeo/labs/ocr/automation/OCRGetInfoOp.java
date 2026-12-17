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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.nuxeo.ecm.automation.core.Constants;
import org.nuxeo.ecm.automation.core.annotations.Context;
import org.nuxeo.ecm.automation.core.annotations.Operation;
import org.nuxeo.ecm.automation.core.annotations.OperationMethod;
import org.nuxeo.ecm.core.api.Blob;

import nuxeo.labs.ocr.OCRService;

/**
 * Describes the OCR setup: the providers, which one is the default, and what each of them can do. Meant to check an
 * installation (is Tesseract there? which languages?).
 *
 * @since 2025.1
 */
@Operation(id = OCRGetInfoOp.ID, category = Constants.CAT_CONVERSION, label = "OCR: Get Info", description = "Returns a JSON blob describing the OCR setup: defaultProvider, and providers, an array with, for each provider, name, available, version, defaultLanguages, availableLanguages and supportedMimeTypes. Use it to check an installation.")
public class OCRGetInfoOp {

    public static final String ID = "OCR.GetInfo";

    /** Value of {@code version} when the provider does not give it. */
    public static final String UNKNOWN_VERSION = "unknown - check OCRProvider#getVersion";

    @Context
    protected OCRService ocrService;

    @OperationMethod
    public Blob run() {
        var providers = new ArrayList<Map<String, Object>>();
        for (String name : ocrService.getProviderNames()) {
            var provider = ocrService.getProvider(name);
            boolean available = provider.isAvailable();
            String version = available ? provider.getVersion() : null;
            var info = new LinkedHashMap<String, Object>();
            info.put("name", name);
            info.put("available", available);
            info.put("version", version == null ? UNKNOWN_VERSION : version);
            info.put("defaultLanguages", provider.getDefaultLanguages());
            info.put("availableLanguages", available ? provider.getAvailableLanguages() : List.of());
            info.put("supportedMimeTypes", provider.getSupportedMimeTypes());
            providers.add(info);
        }
        var json = new LinkedHashMap<String, Object>();
        json.put("defaultProvider", ocrService.getDefaultProviderName());
        json.put("providers", providers);
        return OCROperationHelper.jsonBlob(json);
    }
}
