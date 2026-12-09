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

import static org.nuxeo.ecm.core.bulk.BulkServiceImpl.STATUS_STREAM;
import static org.nuxeo.lib.stream.computation.AbstractComputation.INPUT_1;
import static org.nuxeo.lib.stream.computation.AbstractComputation.OUTPUT_1;

import java.io.Serializable;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.nuxeo.ecm.core.api.CoreSession;
import org.nuxeo.ecm.core.bulk.action.computation.AbstractBulkComputation;
import org.nuxeo.ecm.core.work.api.WorkManager;
import org.nuxeo.lib.stream.computation.Topology;
import org.nuxeo.runtime.api.Framework;
import org.nuxeo.runtime.stream.StreamProcessorTopology;

/**
 * Bulk action scheduling the OCR of existing documents, for the content created before the automatic OCR was
 * enabled.
 * <p>
 * It only schedules one {@link OCRWork} per document: the {@code ocr} work queue remains the single limit of
 * simultaneous OCRs, and a long OCR is not tied to the transaction of the bulk action. As a consequence, the bulk
 * command is completed when the works are scheduled, not when the documents are OCRed.
 *
 * @since 2025.1
 */
public class OCRBulkAction implements StreamProcessorTopology {

    public static final String ACTION_NAME = "ocrDocuments";

    public static final String ACTION_FULL_NAME = "bulk/" + ACTION_NAME;

    /** Boolean parameter of the command: OCR again the blobs whose result is already stored. */
    public static final String PARAM_FORCE = "force";

    @Override
    public Topology getTopology(Map<String, String> options) {
        return Topology.builder()
                       .addComputation(OCRBulkComputation::new,
                               Arrays.asList(INPUT_1 + ":" + ACTION_FULL_NAME, OUTPUT_1 + ":" + STATUS_STREAM))
                       .build();
    }

    public static class OCRBulkComputation extends AbstractBulkComputation {

        public OCRBulkComputation() {
            super(ACTION_FULL_NAME);
        }

        @Override
        protected void compute(CoreSession session, List<String> ids, Map<String, Serializable> properties) {
            Serializable raw = properties.get(PARAM_FORCE);
            boolean force = raw != null && Boolean.parseBoolean(raw.toString());
            var workManager = Framework.getService(WorkManager.class);
            for (String id : ids) {
                // No XPath: all the configured ones. The work checks the document and its blobs itself.
                workManager.schedule(new OCRWork(session.getRepositoryName(), id, List.of(), force), true);
            }
        }
    }
}
