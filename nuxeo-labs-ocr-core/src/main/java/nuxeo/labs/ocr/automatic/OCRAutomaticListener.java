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

import static org.nuxeo.ecm.core.api.event.DocumentEventTypes.DOCUMENT_CREATED;

import java.util.ArrayList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.api.PropertyException;
import org.nuxeo.ecm.core.api.model.Property;
import org.nuxeo.ecm.core.event.Event;
import org.nuxeo.ecm.core.event.EventListener;
import org.nuxeo.ecm.core.event.impl.DocumentEventContext;
import org.nuxeo.ecm.core.work.api.WorkManager;
import org.nuxeo.runtime.api.Framework;

import nuxeo.labs.ocr.OCRConstants;
import nuxeo.labs.ocr.OCRService;

/**
 * Schedules the OCR of a document when one of its configured blobs is created or replaced.
 * <p>
 * It is a synchronous listener on {@code documentCreated} and {@code beforeDocumentModification}, because that is
 * the only place where Nuxeo still knows which property was modified. It only decides (cheap checks) and schedules
 * an {@link OCRWork} for after the commit; the OCR itself runs in the background.
 * <p>
 * When a blob is replaced, its previous OCR result is removed in the same save, so that a text never outlives the
 * blob it was read from.
 * <p>
 * The main file of a Picture document, when Pictures are handled, is not OCRed here: its previous result is removed,
 * and the OCR is scheduled by {@link OCRPictureViewsListener} once its views are computed.
 *
 * @since 2025.1
 */
public class OCRAutomaticListener implements EventListener {

    private static final Logger log = LogManager.getLogger(OCRAutomaticListener.class);

    @Override
    public void handleEvent(Event event) {
        var config = Framework.getService(OCRService.class).getAutomaticConfiguration();
        if (!config.enabled() || !(event.getContext() instanceof DocumentEventContext ctx)) {
            return;
        }
        DocumentModel doc = ctx.getSourceDocument();
        if (doc.isProxy() || doc.isVersion() || !config.acceptsDocType(doc.getType())) {
            return;
        }
        if (Boolean.TRUE.equals(ctx.getProperty(OCRConstants.DISABLE_OCR_LISTENER))) {
            log.trace("Automatic OCR is disabled for this save of document {}", doc::getId);
            return;
        }

        boolean created = DOCUMENT_CREATED.equals(event.getName());
        boolean picture = config.isPictureHandled(doc);
        List<String> xpaths = new ArrayList<>();
        for (String xpath : config.xpathsFor(doc)) {
            Property property;
            try {
                property = doc.getProperty(xpath);
            } catch (PropertyException e) {
                // The document has no such property
                continue;
            }
            if (!created) {
                if (!property.isDirty()) {
                    continue;
                }
                OCRDocumentProcessor.removeResult(doc, xpath);
            }
            if (picture && OCRAutomaticConfiguration.PICTURE_XPATH.equals(xpath)) {
                // OCRed from one of its views, once Nuxeo has computed them: see OCRPictureViewsListener
                continue;
            }
            if (property.getValue() instanceof Blob blob && config.acceptsMimeType(blob.getMimeType())) {
                xpaths.add(xpath);
            }
        }
        if (!xpaths.isEmpty()) {
            log.debug("Scheduling the OCR of document {}: {}", doc::getId, () -> xpaths);
            var work = new OCRWork(doc.getRepositoryName(), doc.getId(), xpaths, false);
            Framework.getService(WorkManager.class).schedule(work, true);
        }
    }
}
