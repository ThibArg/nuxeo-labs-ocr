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
import java.util.concurrent.CopyOnWriteArrayList;

import org.nuxeo.ecm.core.event.Event;
import org.nuxeo.ecm.core.event.EventListener;
import org.nuxeo.ecm.core.event.impl.DocumentEventContext;

/**
 * Records the {@code ocrDone} events. Every event is kept (not only the last one), so that a test can tell an event
 * fired once from an event fired twice.
 */
public class OCRDoneTestListener implements EventListener {

    public record Received(String docId, List<String> xpaths, boolean hasOcrFacet) {
    }

    public static final List<Received> EVENTS = new CopyOnWriteArrayList<>();

    @Override
    @SuppressWarnings("unchecked")
    public void handleEvent(Event event) {
        var ctx = (DocumentEventContext) event.getContext();
        var doc = ctx.getSourceDocument();
        var xpaths = (List<String>) ctx.getProperty(OCRConstants.EVENT_PROP_XPATHS);
        EVENTS.add(new Received(doc.getId(), List.copyOf(xpaths), doc.hasFacet(OCRConstants.FACET_OCR)));
    }
}
