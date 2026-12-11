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
package nuxeo.labs.ocr.audit;

import static java.nio.charset.StandardCharsets.UTF_8;
import static nuxeo.labs.ocr.OCRConstants.AUDIT_ENABLED_PROPERTY;
import static org.nuxeo.ecm.directory.BaseDirectoryDescriptor.DATA_LOADING_POLICY_SKIP_DUPLICATE;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.Blobs;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.ecm.directory.api.DirectoryService;
import org.nuxeo.runtime.api.Framework;
import org.nuxeo.runtime.cluster.ClusterService;
import org.nuxeo.runtime.model.ComponentContext;
import org.nuxeo.runtime.model.DefaultComponent;
import org.nuxeo.runtime.transaction.TransactionHelper;

/**
 * Adds the {@code ocrDone} event to the {@code eventTypes} vocabulary of the platform, which lists the events of the
 * "Performed actions" filter of the Web UI audit screens. Done at startup, and only when the audit of the event is
 * enabled ({@code nuxeo.labs.ocr.audit.enabled}): otherwise the filter would offer an event that is never logged.
 * The row stays when the audit is disabled later, like the entries already logged.
 * <p>
 * The row is added in code, from {@link #EVENT_TYPES_CSV}, on purpose. A {@code <dataFile>} contribution to
 * {@code eventTypes} would <b>replace</b> the data file of the platform (a directory has a single one), and it would
 * only be loaded when the table is created, so never on an existing instance. The {@code skip_duplicate} policy keeps
 * a row already there, as an administrator may have changed its label.
 * <p>
 * The label of the row is a key of the server translations ({@code OSGI-INF/l10n/messages_*.properties}), against
 * which {@code Directory.SuggestEntries} localizes the vocabulary labels.
 *
 * @since 2025.1
 */
public class OCRAuditComponent extends DefaultComponent {

    private static final Logger log = LogManager.getLogger(OCRAuditComponent.class);

    /** Vocabulary of the platform listing the audit events, fed by {@code nuxeo-platform-audit-core}. */
    public static final String EVENT_TYPES_DIRECTORY = "eventTypes";

    /**
     * The rows added to {@link #EVENT_TYPES_DIRECTORY}, in the format of the {@code event-types.csv} of the platform.
     * A unique name: every bundle shares the class path of the server.
     */
    public static final String EVENT_TYPES_CSV = "directories/nuxeo-labs-ocr-event-types.csv";

    protected static final String CLUSTER_LOCK_KEY = "nuxeo-labs-ocr-event-types";

    protected static final Duration CLUSTER_LOCK_DURATION = Duration.ofMinutes(1);

    protected static final Duration CLUSTER_LOCK_POLL_DELAY = Duration.ofSeconds(1);

    @Override
    public void start(ComponentContext context) {
        super.start(context);
        if (Framework.isBooleanPropertyTrue(AUDIT_ENABLED_PROPERTY)) {
            registerEventTypes();
        }
    }

    /**
     * Loads {@link #EVENT_TYPES_CSV} into {@link #EVENT_TYPES_DIRECTORY}. Never fails: the only consequence of a
     * failure is a missing entry in the audit filter, which must not prevent Nuxeo from starting. Can be called again:
     * a row already there is kept as is.
     *
     * @since 2025.1
     */
    public void registerEventTypes() {
        var directoryService = Framework.getService(DirectoryService.class);
        // The directory service starts before this component (order 97 vs 1000): a missing directory is not late,
        // it does not exist on this runtime (no audit, or no template-vocabulary)
        if (directoryService == null || directoryService.getDirectory(EVENT_TYPES_DIRECTORY) == null) {
            log.debug("No {} directory, the OCR events will not be in the audit filter", EVENT_TYPES_DIRECTORY);
            return;
        }
        try {
            Blob csv = readEventTypes();
            Runnable load = () -> TransactionHelper.runInTransaction(
                    () -> Framework.doPrivileged(() -> loadEventTypes(directoryService, csv)));
            // Nodes of a cluster starting together on a new database would all insert the row
            var clusterService = Framework.getService(ClusterService.class);
            if (clusterService == null) {
                load.run();
            } else {
                clusterService.runAtomically(CLUSTER_LOCK_KEY, CLUSTER_LOCK_DURATION, CLUSTER_LOCK_POLL_DELAY, load);
            }
            log.debug("OCR events added to the {} directory", EVENT_TYPES_DIRECTORY);
        } catch (RuntimeException e) { // NOSONAR - a vocabulary row must never prevent Nuxeo from starting
            log.error("Cannot add the OCR events to the {} directory, they will not be in the audit filter",
                    EVENT_TYPES_DIRECTORY, e);
        }
    }

    protected static void loadEventTypes(DirectoryService directoryService, Blob csv) {
        directoryService.loadFromCSV(EVENT_TYPES_DIRECTORY, csv, DATA_LOADING_POLICY_SKIP_DUPLICATE);
    }

    protected static Blob readEventTypes() {
        try (InputStream in = OCRAuditComponent.class.getClassLoader().getResourceAsStream(EVENT_TYPES_CSV)) {
            if (in == null) {
                throw new NuxeoException("Resource not found: " + EVENT_TYPES_CSV);
            }
            String fileName = EVENT_TYPES_CSV.substring(EVENT_TYPES_CSV.lastIndexOf('/') + 1);
            return Blobs.createBlob(new String(in.readAllBytes(), UTF_8), "text/csv", UTF_8.name(), fileName);
        } catch (IOException e) {
            throw new NuxeoException("Cannot read " + EVENT_TYPES_CSV, e);
        }
    }
}
