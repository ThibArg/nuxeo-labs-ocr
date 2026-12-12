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

import org.nuxeo.common.xmap.annotation.XNode;
import org.nuxeo.common.xmap.annotation.XNodeList;
import org.nuxeo.common.xmap.annotation.XObject;
import org.nuxeo.runtime.model.Descriptor;

/**
 * Contribution to the {@code automatic} extension point of the OCR service.
 * <p>
 * There is a single configuration: a later contribution replaces the previous one as a whole (lists are not merged).
 *
 * @since 2025.1
 */
@XObject("automatic")
public class OCRAutomaticDescriptor implements Descriptor {

    @XNode("@enabled")
    protected boolean enabled;

    @XNodeList(value = "mime-type", type = ArrayList.class, componentType = String.class)
    protected List<String> mimeTypes = new ArrayList<>();

    @XNodeList(value = "xpath", type = ArrayList.class, componentType = String.class)
    protected List<String> xpaths = new ArrayList<>();

    @XNodeList(value = "doc-type", type = ArrayList.class, componentType = String.class)
    protected List<String> docTypes = new ArrayList<>();

    @XNodeList(value = "facet", type = ArrayList.class, componentType = String.class)
    protected List<String> facets = new ArrayList<>();

    @XNode("pictures@enabled")
    protected boolean picturesEnabled;

    @XNodeList(value = "pictures/view", type = ArrayList.class, componentType = String.class)
    protected List<String> pictureViews = new ArrayList<>();

    @Override
    public String getId() {
        return UNIQUE_DESCRIPTOR_ID;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public List<String> getMimeTypes() {
        return mimeTypes;
    }

    public List<String> getXpaths() {
        return xpaths;
    }

    public List<String> getDocTypes() {
        return docTypes;
    }

    public List<String> getFacets() {
        return facets;
    }

    public boolean isPicturesEnabled() {
        return picturesEnabled;
    }

    public List<String> getPictureViews() {
        return pictureViews;
    }
}
