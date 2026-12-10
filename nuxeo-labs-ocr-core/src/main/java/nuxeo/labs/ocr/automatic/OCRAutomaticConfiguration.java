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
package nuxeo.labs.ocr.automatic;

import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.nuxeo.ecm.platform.mimetype.interfaces.MimetypeRegistry;

/**
 * The effective configuration of the automatic OCR, with the defaults applied.
 *
 * @param enabled whether blobs are OCRed when they are created or replaced. The OCR of existing documents, asked
 *            explicitly, does not depend on it
 * @param mimeTypes the mime types of the blobs to OCR. Never empty
 * @param xpaths the properties holding the blobs to OCR. Never empty
 * @param docTypes the document types to OCR. Empty means all the types
 * @since 2025.1
 */
public record OCRAutomaticConfiguration(boolean enabled, List<String> mimeTypes, List<String> xpaths,
        List<String> docTypes) {

    public static final String DEFAULT_MIME_TYPE = MimetypeRegistry.PDF_MIMETYPE;

    public static final String DEFAULT_XPATH = "file:content";

    /** Used when there is no contribution at all. */
    public static final OCRAutomaticConfiguration DISABLED = new OCRAutomaticConfiguration(false, List.of(),
            List.of(), List.of());

    public OCRAutomaticConfiguration {
        mimeTypes = clean(mimeTypes);
        if (mimeTypes.isEmpty()) {
            mimeTypes = List.of(DEFAULT_MIME_TYPE);
        }
        xpaths = clean(xpaths);
        if (xpaths.isEmpty()) {
            xpaths = List.of(DEFAULT_XPATH);
        }
        docTypes = clean(docTypes);
    }

    public static OCRAutomaticConfiguration of(OCRAutomaticDescriptor descriptor) {
        if (descriptor == null) {
            return DISABLED;
        }
        return new OCRAutomaticConfiguration(descriptor.isEnabled(), descriptor.getMimeTypes(),
                descriptor.getXpaths(), descriptor.getDocTypes());
    }

    public boolean acceptsMimeType(String mimeType) {
        return mimeType != null && mimeTypes.contains(mimeType);
    }

    public boolean acceptsDocType(String docType) {
        return docTypes.isEmpty() || docTypes.contains(docType);
    }

    protected static List<String> clean(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream().filter(StringUtils::isNotBlank).map(String::strip).distinct().toList();
    }
}
