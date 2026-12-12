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

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.event.Event;
import org.nuxeo.ecm.core.event.EventListener;
import org.nuxeo.ecm.core.event.impl.DocumentEventContext;
import org.nuxeo.ecm.core.work.api.WorkManager;
import org.nuxeo.runtime.api.Framework;

import nuxeo.labs.ocr.OCRService;

/**
 * Schedules the OCR of a Picture document when Nuxeo has computed its views ({@code pictureViewsGenerationDone}).
 * <p>
 * The main file of a Picture is not OCRed when it is uploaded (see {@link OCRAutomaticListener}): it can be a big
 * file in a format the OCR cannot read, and its views are JPEG images. The OCR runs on one of the views, see
 * {@link OCRDocumentProcessor}.
 * <p>
 * Nuxeo also fires the event when the views of existing documents are computed again: a main file already OCRed is
 * then skipped by the work.
 *
 * @since 2025.1
 */
public class OCRPictureViewsListener implements EventListener {

    private static final Logger log = LogManager.getLogger(OCRPictureViewsListener.class);

    @Override
    public void handleEvent(Event event) {
        var config = Framework.getService(OCRService.class).getAutomaticConfiguration();
        if (!config.enabled() || !config.picturesEnabled()
                || !(event.getContext() instanceof DocumentEventContext ctx)) {
            return;
        }
        DocumentModel doc = ctx.getSourceDocument();
        if (doc == null || doc.isProxy() || doc.isVersion() || !config.isPictureHandled(doc)
                || !config.acceptsDocType(doc.getType())) {
            return;
        }
        log.debug("Scheduling the OCR of the views of document {}", doc::getId);
        var work = new OCRWork(doc.getRepositoryName(), doc.getId(),
                List.of(OCRAutomaticConfiguration.PICTURE_XPATH), false);
        Framework.getService(WorkManager.class).schedule(work, true);
    }
}
