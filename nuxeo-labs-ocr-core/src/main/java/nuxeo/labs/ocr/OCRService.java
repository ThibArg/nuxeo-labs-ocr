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

import java.util.List;

import org.nuxeo.ecm.core.api.Blob;

import nuxeo.labs.ocr.automatic.OCRAutomaticConfiguration;

/**
 * Entry point for OCR. The actual work is done by an {@link OCRProvider}, contributed to the {@code provider}
 * extension point. Callers that do not name a provider get the default one.
 *
 * @since 2025.1
 */
public interface OCRService {

    /** nuxeo.conf property holding the name of the default provider. */
    String DEFAULT_PROVIDER_PROPERTY = "nuxeo.labs.ocr.default.provider";

    /** Name of the provider used when {@link #DEFAULT_PROVIDER_PROPERTY} is not set. */
    String DEFAULT_PROVIDER = "tesseract";

    /**
     * Runs the OCR with the default provider.
     *
     * @param options the options, {@code null} for {@link OCROptions#DEFAULT}
     */
    OCRResult ocr(Blob blob, OCROptions options);

    /**
     * Runs the OCR with the given provider.
     *
     * @param providerName the name of the provider, {@code null} or blank for the default one
     * @param options the options, {@code null} for {@link OCROptions#DEFAULT}
     * @throws org.nuxeo.ecm.core.api.NuxeoException if the provider is unknown, the blob is not supported or the OCR
     *             failed
     */
    OCRResult ocr(String providerName, Blob blob, OCROptions options);

    /**
     * @return the name of the provider used when the caller does not name one
     */
    String getDefaultProviderName();

    /**
     * @return the names of the registered providers
     */
    List<String> getProviderNames();

    /**
     * @param providerName the name of the provider, {@code null} or blank for the default one
     * @throws org.nuxeo.ecm.core.api.NuxeoException if no provider is registered under this name
     */
    OCRProvider getProvider(String providerName);

    /**
     * @return {@code true} if the provider is registered, available and accepts this mime type
     */
    boolean canOCR(String providerName, String mimeType);

    /**
     * @return the configuration of the automatic OCR (the {@code automatic} extension point). Never {@code null}
     */
    OCRAutomaticConfiguration getAutomaticConfiguration();
}
