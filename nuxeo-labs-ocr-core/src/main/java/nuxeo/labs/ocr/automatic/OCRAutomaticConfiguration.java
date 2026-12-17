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

import java.util.ArrayList;
import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.platform.mimetype.interfaces.MimetypeRegistry;
import org.nuxeo.ecm.platform.picture.api.ImagingDocumentConstants;

import nuxeo.labs.ocr.OCRMimeTypes;

/**
 * The effective configuration of the automatic OCR, with the defaults applied.
 *
 * @param enabled whether blobs are OCRed when they are created or replaced. The OCR of existing documents, asked
 *            explicitly, does not depend on it
 * @param mimeTypes the mime types of the blobs to OCR. Never empty
 * @param xpaths the properties holding the blobs to OCR. Never empty
 * @param docTypes the document types to OCR (exact names)
 * @param facets the facets of the documents to OCR. A document is OCRed when its type is in {@code docTypes} or it
 *            has one of these facets. Both empty means all the documents
 * @param picturesEnabled whether the main file of a Picture document is OCRed from one of its views, once Nuxeo has
 *            computed them, instead of from the original file
 * @param pictureViews the titles of the Picture views to OCR, by order of preference. Never empty
 * @since 2025.1
 */
public record OCRAutomaticConfiguration(boolean enabled, List<String> mimeTypes, List<String> xpaths,
        List<String> docTypes, List<String> facets, boolean picturesEnabled, List<String> pictureViews) {

    public static final String DEFAULT_MIME_TYPE = MimetypeRegistry.PDF_MIMETYPE;

    public static final String DEFAULT_XPATH = "file:content";

    /** The blob of a Picture document whose views Nuxeo computes. */
    public static final String PICTURE_XPATH = "file:content";

    public static final List<String> DEFAULT_PICTURE_VIEWS = List.of("OriginalJpeg", "FullHD");

    /** Used when there is no contribution at all. */
    public static final OCRAutomaticConfiguration DISABLED = new OCRAutomaticConfiguration(false, List.of(),
            List.of(), List.of(), List.of(), false, List.of());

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
        facets = clean(facets);
        pictureViews = clean(pictureViews);
        if (pictureViews.isEmpty()) {
            pictureViews = DEFAULT_PICTURE_VIEWS;
        }
    }

    public static OCRAutomaticConfiguration of(OCRAutomaticDescriptor descriptor) {
        if (descriptor == null) {
            return DISABLED;
        }
        return new OCRAutomaticConfiguration(descriptor.isEnabled(), descriptor.getMimeTypes(),
                descriptor.getXpaths(), descriptor.getDocTypes(), descriptor.getFacets(),
                descriptor.isPicturesEnabled(), descriptor.getPictureViews());
    }

    /**
     * @return {@code true} if the mime type is one of {@link #mimeTypes()}, both normalized: {@code image/pjpeg}
     *         matches {@code image/jpeg}
     */
    public boolean acceptsMimeType(String mimeType) {
        String type = OCRMimeTypes.normalize(mimeType);
        return type != null && mimeTypes.stream().map(OCRMimeTypes::normalize).anyMatch(type::equals);
    }

    /**
     * @return {@code true} if the document type is configured or the document has one of the configured facets,
     *         or when neither is configured
     */
    public boolean accepts(DocumentModel doc) {
        if (docTypes.isEmpty() && facets.isEmpty()) {
            return true;
        }
        return docTypes.contains(doc.getType()) || facets.stream().anyMatch(doc::hasFacet);
    }

    /**
     * @return {@code true} if the main file of the document is OCRed from one of its Picture views
     */
    public boolean isPictureHandled(DocumentModel doc) {
        return picturesEnabled && doc.hasFacet(ImagingDocumentConstants.PICTURE_FACET);
    }

    /**
     * @return the properties to look at for the document: the configured ones, plus the main file of a Picture
     *         document when it is OCRed from its views
     */
    public List<String> xpathsFor(DocumentModel doc) {
        if (!isPictureHandled(doc) || xpaths.contains(PICTURE_XPATH)) {
            return xpaths;
        }
        var all = new ArrayList<>(xpaths);
        all.add(PICTURE_XPATH);
        return List.copyOf(all);
    }

    protected static List<String> clean(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream().filter(StringUtils::isNotBlank).map(String::strip).distinct().toList();
    }
}
