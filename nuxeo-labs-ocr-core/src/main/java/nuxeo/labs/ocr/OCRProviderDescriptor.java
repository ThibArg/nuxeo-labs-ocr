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

import java.util.HashMap;
import java.util.Map;

import org.nuxeo.common.xmap.annotation.XNode;
import org.nuxeo.common.xmap.annotation.XNodeMap;
import org.nuxeo.common.xmap.annotation.XObject;
import org.nuxeo.runtime.model.Descriptor;

/**
 * Contribution to the {@code provider} extension point of {@link OCRService}.
 * <p>
 * A later contribution with the same name replaces the previous one; {@code enabled="false"} removes the provider.
 *
 * @since 2025.1
 */
@XObject("provider")
public class OCRProviderDescriptor implements Descriptor {

    @XNode("@name")
    protected String name;

    @XNode("@class")
    protected Class<? extends OCRProvider> klass;

    @XNode("@enabled")
    protected boolean enabled = true;

    @XNodeMap(value = "parameter", key = "@name", type = HashMap.class, componentType = String.class)
    protected Map<String, String> parameters = new HashMap<>();

    @Override
    public String getId() {
        return name;
    }

    public String getName() {
        return name;
    }

    public Class<? extends OCRProvider> getProviderClass() {
        return klass;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /**
     * @return the free-form parameters of the contribution, for the provider to interpret
     */
    public Map<String, String> getParameters() {
        return parameters;
    }

    @Override
    public boolean doesRemove() {
        return !enabled;
    }
}
