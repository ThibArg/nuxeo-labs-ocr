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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.runtime.api.Framework;
import org.nuxeo.runtime.model.ComponentContext;
import org.nuxeo.runtime.model.DefaultComponent;
import org.nuxeo.runtime.model.Descriptor;

import nuxeo.labs.ocr.automatic.OCRAutomaticConfiguration;
import nuxeo.labs.ocr.automatic.OCRAutomaticDescriptor;

/**
 * Default {@link OCRService} implementation: a registry of {@link OCRProvider}s, built from the {@code provider}
 * extension point when the component starts.
 *
 * @since 2025.1
 */
public class OCRServiceImpl extends DefaultComponent implements OCRService {

    private static final Logger log = LogManager.getLogger(OCRServiceImpl.class);

    public static final String XP_PROVIDER = "provider";

    public static final String XP_AUTOMATIC = "automatic";

    protected static final int SC_BAD_REQUEST = 400;

    // Replaced wholesale by start()/stop(), never mutated in place
    protected volatile Map<String, OCRProvider> providers = Map.of();

    protected volatile OCRAutomaticConfiguration automaticConfiguration = OCRAutomaticConfiguration.DISABLED;

    @Override
    public void start(ComponentContext context) {
        super.start(context);
        var map = new LinkedHashMap<String, OCRProvider>();
        List<OCRProviderDescriptor> descriptors = getDescriptors(XP_PROVIDER);
        for (var descriptor : descriptors) {
            var provider = newProvider(descriptor);
            if (provider != null) {
                map.put(descriptor.getName(), provider);
            }
        }
        providers = Map.copyOf(map);
        log.info("OCR providers: {}, default: {}", providers::keySet, this::getDefaultProviderName);

        OCRAutomaticDescriptor automatic = getDescriptor(XP_AUTOMATIC, Descriptor.UNIQUE_DESCRIPTOR_ID);
        automaticConfiguration = OCRAutomaticConfiguration.of(automatic);
        log.info("Automatic OCR: {}", automaticConfiguration);
    }

    @Override
    public void stop(ComponentContext context) throws InterruptedException {
        var stopped = providers;
        providers = Map.of();
        automaticConfiguration = OCRAutomaticConfiguration.DISABLED;
        stopped.forEach(this::closeProvider);
        super.stop(context);
    }

    protected void closeProvider(String name, OCRProvider provider) {
        try {
            provider.close();
        } catch (RuntimeException e) {
            // A provider must not prevent the others (nor Nuxeo) from stopping
            log.warn("Cannot close the OCR provider: {}", name, e);
        }
    }

    protected OCRProvider newProvider(OCRProviderDescriptor descriptor) {
        if (StringUtils.isBlank(descriptor.getName()) || descriptor.getProviderClass() == null) {
            log.error("Ignoring an OCR provider contribution without name or class");
            return null;
        }
        try {
            var provider = descriptor.getProviderClass().getDeclaredConstructor().newInstance();
            provider.init(descriptor);
            return provider;
        } catch (ReflectiveOperationException | RuntimeException e) {
            // A broken provider must not prevent the others (nor Nuxeo) from starting
            log.error("Cannot instantiate the OCR provider: {}", descriptor.getName(), e);
            return null;
        }
    }

    @Override
    public OCRResult ocr(Blob blob, OCROptions options) {
        return ocr(null, blob, options);
    }

    @Override
    public OCRResult ocr(String providerName, Blob blob, OCROptions options) {
        if (blob == null) {
            throw new NuxeoException("No blob to OCR", SC_BAD_REQUEST);
        }
        var provider = getProvider(providerName);
        var result = provider.ocr(blob, options == null ? OCROptions.DEFAULT : options);
        log.debug("OCR by {}: {} page(s), {} char(s), {} ms", result::provider, result::pageCount,
                () -> result.text().length(), result::durationMs);
        return result;
    }

    @Override
    public String getDefaultProviderName() {
        return StringUtils.defaultIfBlank(Framework.getProperty(DEFAULT_PROVIDER_PROPERTY), DEFAULT_PROVIDER);
    }

    @Override
    public List<String> getProviderNames() {
        return providers.keySet().stream().sorted().toList();
    }

    @Override
    public OCRProvider getProvider(String providerName) {
        String name = StringUtils.isBlank(providerName) ? getDefaultProviderName() : providerName;
        var provider = providers.get(name);
        if (provider == null) {
            throw new NuxeoException(
                    "Unknown OCR provider: " + name + ". Registered providers: " + getProviderNames(),
                    SC_BAD_REQUEST);
        }
        return provider;
    }

    @Override
    public boolean canOCR(String providerName, String mimeType) {
        String name = StringUtils.isBlank(providerName) ? getDefaultProviderName() : providerName;
        var provider = providers.get(name);
        String type = OCRMimeTypes.normalize(mimeType);
        return provider != null && type != null
                && provider.getSupportedMimeTypes().stream().map(OCRMimeTypes::normalize).anyMatch(type::equals)
                && provider.isAvailable();
    }

    @Override
    public OCRAutomaticConfiguration getAutomaticConfiguration() {
        return automaticConfiguration;
    }
}
