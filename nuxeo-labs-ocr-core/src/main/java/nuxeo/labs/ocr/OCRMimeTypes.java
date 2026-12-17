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

import java.util.Locale;

import org.apache.commons.lang3.StringUtils;
import org.nuxeo.ecm.platform.mimetype.interfaces.MimetypeRegistry;
import org.nuxeo.runtime.api.Framework;

/**
 * Mime types as Nuxeo names them: an alias known by the mimetype registry ({@code image/pjpeg}) is replaced by its
 * normalized type ({@code image/jpeg}). The mime type of a blob is trusted this way: the content of an image is still
 * checked against it by the provider.
 *
 * @since 2025.1
 */
public class OCRMimeTypes {

    private OCRMimeTypes() {
        // Utility class
    }

    /**
     * @return the normalized mime type, without parameters ({@code ; charset=...}) and in lower case. The cleaned
     *         value when the registry does not know it, {@code null} for a blank value
     */
    public static String normalize(String mimeType) {
        String type = StringUtils.lowerCase(StringUtils.trimToNull(StringUtils.substringBefore(mimeType, ';')),
                Locale.ROOT);
        if (type == null) {
            return null;
        }
        var registry = Framework.getService(MimetypeRegistry.class);
        return registry == null ? type : registry.getNormalizedMimeType(type).orElse(type);
    }
}
