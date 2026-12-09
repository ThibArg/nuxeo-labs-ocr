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

import org.nuxeo.ecm.core.work.AbstractWork;

import nuxeo.labs.ocr.OCRConstants;

/**
 * Background OCR of one document, see {@link OCRDocumentProcessor}.
 * <p>
 * The works run in the {@code ocr} queue, whose number of threads is the limit of simultaneous automatic OCRs on a
 * Nuxeo node.
 *
 * @since 2025.1
 */
public class OCRWork extends AbstractWork {

    private static final long serialVersionUID = 1L;

    protected final ArrayList<String> xpaths;

    protected final boolean force;

    /**
     * @param xpaths the properties to look at, empty for all the configured ones
     * @param force when {@code false}, a blob whose result is already stored is skipped
     */
    public OCRWork(String repositoryName, String docId, List<String> xpaths, boolean force) {
        // Random id: two changes of the same document are two works
        super();
        setDocument(repositoryName, docId);
        this.xpaths = xpaths == null ? new ArrayList<>() : new ArrayList<>(xpaths);
        this.force = force;
    }

    @Override
    public String getCategory() {
        return OCRConstants.WORK_CATEGORY;
    }

    @Override
    public String getTitle() {
        return "OCR of document " + docId;
    }

    @Override
    public boolean isIdempotent() {
        return false;
    }

    @Override
    public void work() {
        setStatus("OCR");
        setProgress(Progress.PROGRESS_INDETERMINATE);
        OCRDocumentProcessor.process(repositoryName, docId, xpaths, force);
        setStatus("Done");
    }
}
