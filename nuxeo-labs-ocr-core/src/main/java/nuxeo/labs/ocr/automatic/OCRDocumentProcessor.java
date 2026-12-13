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

import static nuxeo.labs.ocr.OCRConstants.DEFAULT_TEXT_MAX_CHARS;
import static nuxeo.labs.ocr.OCRConstants.DISABLE_OCR_LISTENER;
import static nuxeo.labs.ocr.OCRConstants.EVENT_OCR_DONE;
import static nuxeo.labs.ocr.OCRConstants.EVENT_PROP_XPATHS;
import static nuxeo.labs.ocr.OCRConstants.FACET_OCR;
import static nuxeo.labs.ocr.OCRConstants.PROP_RESULTS;
import static nuxeo.labs.ocr.OCRConstants.RESULT_DATE;
import static nuxeo.labs.ocr.OCRConstants.RESULT_DIGEST;
import static nuxeo.labs.ocr.OCRConstants.RESULT_DURATION_MS;
import static nuxeo.labs.ocr.OCRConstants.RESULT_FAILED;
import static nuxeo.labs.ocr.OCRConstants.RESULT_LANGUAGES;
import static nuxeo.labs.ocr.OCRConstants.RESULT_PAGE_COUNT;
import static nuxeo.labs.ocr.OCRConstants.RESULT_PROVIDER;
import static nuxeo.labs.ocr.OCRConstants.RESULT_TEXT;
import static nuxeo.labs.ocr.OCRConstants.RESULT_TRUNCATED;
import static nuxeo.labs.ocr.OCRConstants.RESULT_VIEW;
import static nuxeo.labs.ocr.OCRConstants.RESULT_XPATH;
import static nuxeo.labs.ocr.OCRConstants.TEXT_MAX_CHARS_PROPERTY;
import static org.nuxeo.ecm.platform.picture.api.ImagingDocumentConstants.PICTURE_VIEWS_PROPERTY;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.nuxeo.common.utils.ExceptionUtils;
import org.nuxeo.ecm.core.api.Blob;
import org.nuxeo.ecm.core.api.CoreInstance;
import org.nuxeo.ecm.core.api.CoreSession;
import org.nuxeo.ecm.core.api.DocumentModel;
import org.nuxeo.ecm.core.api.IdRef;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.ecm.core.api.PropertyException;
import org.nuxeo.ecm.core.api.VersioningOption;
import org.nuxeo.ecm.core.api.blobholder.SimpleBlobHolder;
import org.nuxeo.ecm.core.api.versioning.VersioningService;
import org.nuxeo.ecm.core.convert.api.ConversionException;
import org.nuxeo.ecm.core.event.EventService;
import org.nuxeo.ecm.core.event.impl.DocumentEventContext;
import org.nuxeo.ecm.platform.dublincore.listener.DublinCoreListener;
import org.nuxeo.ecm.platform.mimetype.interfaces.MimetypeRegistry;
import org.nuxeo.ecm.platform.picture.PictureViewsHelper;
import org.nuxeo.ecm.platform.picture.api.PictureView;
import org.nuxeo.runtime.api.Framework;
import org.nuxeo.runtime.transaction.TransactionHelper;

import nuxeo.labs.ocr.OCROptions;
import nuxeo.labs.ocr.OCRPdfTextHelper;
import nuxeo.labs.ocr.OCRResult;
import nuxeo.labs.ocr.OCRService;

/**
 * OCRs the blobs of a document and stores the results in its {@code ocr:results} property.
 * <p>
 * The work is done in three steps, because an OCR can be long and must not hold a transaction (a command line is
 * also killed when the transaction it runs in is about to time out):
 * <ol>
 * <li>in a transaction: find the blobs that need an OCR;</li>
 * <li>outside any transaction: run the OCR;</li>
 * <li>in a new transaction: store the results, unless the blob changed in the meantime, and fire the
 * {@code ocrDone} event.</li>
 * </ol>
 * When Picture documents are handled, the main file of a Picture is OCRed from one of its views, see
 * {@link #getPictureViewCandidate}.
 * <p>
 * A result the provider flags {@link OCRResult#failed() failed} (an error after the first pages) is stored without
 * the digest of its blob: the blob is OCRed again at the next run, also without {@code force}.
 *
 * @since 2025.1
 */
public class OCRDocumentProcessor {

    private static final Logger log = LogManager.getLogger(OCRDocumentProcessor.class);

    // Same value as NotificationConstants.DISABLE_NOTIFICATION_SERVICE (nuxeo-platform-notification)
    protected static final String DISABLE_NOTIFICATION_SERVICE = "disableNotificationService";

    protected static final String COMMENT_PREFIX = "OCR text stored: ";

    // Size of the comment column of the SQL audit backend
    protected static final int COMMENT_MAX_LENGTH = 1024;

    protected record Candidate(String xpath, Blob blob, String digest, String view) {
    }

    protected record Done(Candidate candidate, OCRResult result) {
    }

    private OCRDocumentProcessor() {
        // Utility class
    }

    /**
     * OCRs the blobs of the document, with the default provider and its default languages.
     *
     * @param xpaths the properties to look at, {@code null} or empty for all the configured ones
     * @param force when {@code false}, a blob whose result is already stored (same digest, so not a failed result) is
     *            skipped, also when it was stored by another OCR while this one was running
     * @return the XPaths whose result was stored
     */
    public static List<String> process(String repositoryName, String docId, List<String> xpaths, boolean force) {
        var config = Framework.getService(OCRService.class).getAutomaticConfiguration();

        // Step 1
        List<Candidate> candidates = TransactionHelper.runInTransaction(() -> CoreInstance.doPrivileged(
                repositoryName, (CoreSession session) -> findCandidates(session, docId, xpaths, config, force)));
        if (candidates.isEmpty()) {
            return List.of();
        }

        // Step 2
        boolean inTransaction = TransactionHelper.isTransactionActive();
        if (inTransaction) {
            TransactionHelper.commitOrRollbackTransaction();
        }
        List<Done> done = new ArrayList<>();
        try {
            var ocrService = Framework.getService(OCRService.class);
            for (var candidate : candidates) {
                try {
                    done.add(new Done(candidate, ocrService.ocr(candidate.blob(), OCROptions.DEFAULT)));
                } catch (NuxeoException e) {
                    if (Thread.currentThread().isInterrupted() || ExceptionUtils.hasInterruptedCause(e)) {
                        // The node is stopping: the work must end as interrupted (run again later), not as done
                        Thread.currentThread().interrupt();
                        throw e;
                    }
                    log.warn("OCR failed for document {}, {}", docId, candidate.xpath(), e);
                }
            }
        } finally {
            if (inTransaction) {
                TransactionHelper.startTransaction();
            }
        }
        if (done.isEmpty()) {
            return List.of();
        }

        // Step 3
        return TransactionHelper.runInTransaction(() -> CoreInstance.doPrivileged(repositoryName,
                (CoreSession session) -> store(session, docId, done, force)));
    }

    protected static List<Candidate> findCandidates(CoreSession session, String docId, List<String> xpaths,
            OCRAutomaticConfiguration config, boolean force) {
        DocumentModel doc = getDocument(session, docId);
        if (doc == null || !config.accepts(doc)) {
            return List.of();
        }
        List<String> paths = xpaths == null || xpaths.isEmpty() ? config.xpathsFor(doc) : xpaths;
        boolean picture = config.isPictureHandled(doc);
        List<Candidate> candidates = new ArrayList<>();
        for (String xpath : paths) {
            Blob blob = getBlob(doc, xpath);
            boolean fromView = picture && OCRAutomaticConfiguration.PICTURE_XPATH.equals(xpath);
            // The mime type of a Picture file does not matter: one of its views is OCRed
            if (blob == null || (!fromView && !config.acceptsMimeType(blob.getMimeType()))) {
                continue;
            }
            String digest = blob.getDigest();
            if (!force && digest != null && digest.equals(getStoredDigest(doc, xpath))) {
                log.debug("Document {}, {}: already OCRed", docId, xpath);
                continue;
            }
            var candidate = fromView ? getPictureViewCandidate(doc, xpath, digest, config)
                    : new Candidate(xpath, blob, digest, null);
            if (candidate == null) {
                continue;
            }
            if (MimetypeRegistry.PDF_MIMETYPE.equals(candidate.blob().getMimeType())
                    && hasTextLayer(candidate.blob())) {
                log.debug("Document {}, {}: the PDF has a text layer, no OCR", docId, xpath);
                continue;
            }
            candidates.add(candidate);
        }
        return candidates;
    }

    /**
     * Picks the view to OCR instead of the main file of a Picture: the first view of the configuration that exists,
     * is not the placeholder Nuxeo sets while the views are computed, and can be read by the default provider (when
     * Nuxeo cannot convert a file, its views hold a copy of it).
     * <p>
     * The candidate keeps the XPath and the digest of the main file: the result belongs to it.
     *
     * @return {@code null} if no view can be OCRed
     */
    @SuppressWarnings("unchecked")
    protected static Candidate getPictureViewCandidate(DocumentModel doc, String xpath, String digest,
            OCRAutomaticConfiguration config) {
        List<Map<String, Serializable>> views;
        try {
            views = (List<Map<String, Serializable>>) doc.getPropertyValue(PICTURE_VIEWS_PROPERTY);
        } catch (PropertyException e) {
            return null;
        }
        if (views == null || views.isEmpty()) {
            log.debug("Document {}: the picture has no views", doc::getId);
            return null;
        }
        String placeholder = new PictureViewsHelper().getEmptyPicturePath().lastSegment();
        var ocrService = Framework.getService(OCRService.class);
        for (String title : config.pictureViews()) {
            for (var view : views) {
                if (!title.equals(view.get(PictureView.FIELD_TITLE))) {
                    continue;
                }
                if (placeholder.equals(view.get(PictureView.FIELD_FILENAME))) {
                    log.debug("Document {}: the view {} is not computed", doc.getId(), title);
                } else if (view.get(PictureView.FIELD_CONTENT) instanceof Blob blob
                        && ocrService.canOCR(null, blob.getMimeType())) {
                    return new Candidate(xpath, blob, digest, title);
                } else {
                    log.debug("Document {}: the view {} cannot be OCRed", doc.getId(), title);
                }
                break;
            }
        }
        log.debug("Document {}: no view to OCR among {}", doc::getId, config::pictureViews);
        return null;
    }

    protected static boolean hasTextLayer(Blob pdf) {
        try {
            var extracted = OCRPdfTextHelper.extract(new SimpleBlobHolder(pdf), null);
            return OCRPdfTextHelper.hasTextLayer(extracted);
        } catch (ConversionException e) {
            // Cannot tell (pdftotext missing, damaged PDF, ...): let the OCR decide
            log.debug("Cannot extract the text of the PDF {}", pdf.getFilename(), e);
            return false;
        }
    }

    protected static List<String> store(CoreSession session, String docId, List<Done> done, boolean force) {
        DocumentModel doc = getDocument(session, docId);
        if (doc == null) {
            return List.of();
        }
        var stored = new ArrayList<String>();
        var comments = new ArrayList<String>();
        List<Map<String, Serializable>> results = getResults(doc);
        for (var item : done) {
            String xpath = item.candidate().xpath();
            Blob current = getBlob(doc, xpath);
            if (current == null || !Objects.equals(current.getDigest(), item.candidate().digest())) {
                log.debug("Document {}, {}: the blob changed during the OCR, result dropped", docId, xpath);
                continue;
            }
            String digest = item.candidate().digest();
            boolean alreadyStored = digest != null && digest.equals(getStoredDigest(doc, xpath));
            if (alreadyStored && !force) {
                // Another work OCRed the same blob and stored it while this one was running
                log.debug("Document {}, {}: already stored by another OCR, result dropped", docId, xpath);
                continue;
            }
            if (alreadyStored && item.result().failed()) {
                log.debug("Document {}, {}: failed OCR, the complete result is kept", docId, xpath);
                continue;
            }
            results.removeIf(result -> xpath.equals(result.get(RESULT_XPATH)));
            Map<String, Serializable> map = toMap(docId, item);
            results.add(map);
            stored.add(xpath);
            comments.add(toComment(item, Boolean.TRUE.equals(map.get(RESULT_TRUNCATED))));
            if (item.result().failed()) {
                log.info("Document {}, {}: partial OCR text stored after a failure, the file will be OCRed again",
                        docId, xpath);
            }
        }
        if (stored.isEmpty()) {
            return stored;
        }
        if (!doc.hasFacet(FACET_OCR)) {
            doc.addFacet(FACET_OCR);
        }
        doc.setPropertyValue(PROP_RESULTS, (Serializable) results);
        setSilentSave(doc);
        doc = session.saveDocument(doc);

        var ctx = new DocumentEventContext(session, session.getPrincipal(), doc);
        ctx.setProperty(EVENT_PROP_XPATHS, stored);
        // The comment of the audit entry, when the event is audited (nuxeo.labs.ocr.audit.enabled)
        ctx.setComment(StringUtils.abbreviate(COMMENT_PREFIX + String.join("; ", comments), COMMENT_MAX_LENGTH));
        Framework.getService(EventService.class).fireEvent(ctx.newEvent(EVENT_OCR_DONE));
        return stored;
    }

    /**
     * @return what was OCRed and how, for example {@code file:content (tesseract, eng+fra, 3 page(s))}, or
     *         {@code file:content (view OriginalJpeg, tesseract, eng+fra, 1 page(s), truncated)} for a Picture whose
     *         stored text is not the whole text. {@code , failed} is added after {@code truncated} when the OCR
     *         stopped on an error
     */
    protected static String toComment(Done done, boolean truncated) {
        OCRResult result = done.result();
        String view = done.candidate().view() == null ? "" : "view " + done.candidate().view() + ", ";
        String end = (truncated ? ", truncated" : "") + (result.failed() ? ", failed" : "");
        return "%s (%s%s, %s, %d page(s)%s)".formatted(done.candidate().xpath(), view, result.provider(),
                result.languages(), result.pageCount(), end);
    }

    protected static Map<String, Serializable> toMap(String docId, Done done) {
        OCRResult result = done.result();
        String text = result.text();
        int maxChars = textMaxChars();
        String storedText = cut(text, maxChars);
        boolean cut = text != null && storedText.length() < text.length();
        if (cut) {
            log.info("Document {}, {}: OCR text of {} characters cut to {} ({})", docId, done.candidate().xpath(),
                    text.length(), storedText.length(), TEXT_MAX_CHARS_PROPERTY);
        }
        var map = new HashMap<String, Serializable>();
        map.put(RESULT_XPATH, done.candidate().xpath());
        map.put(RESULT_VIEW, done.candidate().view());
        map.put(RESULT_PROVIDER, result.provider());
        map.put(RESULT_LANGUAGES, result.languages());
        map.put(RESULT_PAGE_COUNT, (long) result.pageCount());
        map.put(RESULT_DURATION_MS, result.durationMs());
        map.put(RESULT_DATE, Calendar.getInstance());
        // No digest for a failed OCR: the blob is OCRed again, also without force
        map.put(RESULT_DIGEST, result.failed() ? null : done.candidate().digest());
        map.put(RESULT_TEXT, storedText);
        map.put(RESULT_TRUNCATED, result.truncated() || cut);
        map.put(RESULT_FAILED, result.failed());
        return map;
    }

    /**
     * @return the first {@code maxChars} characters of the text, one less when the last one would be the first half
     *         of a surrogate pair; the text itself when it is not longer or when {@code maxChars} is 0 or less
     */
    protected static String cut(String text, int maxChars) {
        if (text == null || maxChars <= 0 || text.length() <= maxChars) {
            return text;
        }
        int end = Character.isHighSurrogate(text.charAt(maxChars - 1)) ? maxChars - 1 : maxChars;
        return text.substring(0, end);
    }

    protected static int textMaxChars() {
        String raw = Framework.getProperty(TEXT_MAX_CHARS_PROPERTY);
        if (StringUtils.isBlank(raw)) {
            return DEFAULT_TEXT_MAX_CHARS;
        }
        try {
            return Integer.parseInt(raw.strip());
        } catch (NumberFormatException e) {
            log.warn("Invalid value for {}: {}, using {}", TEXT_MAX_CHARS_PROPERTY, raw, DEFAULT_TEXT_MAX_CHARS);
            return DEFAULT_TEXT_MAX_CHARS;
        }
    }

    /**
     * The OCR result is not a change made by a user: no new version, no change of the modification date and of the
     * last contributor, no audit entry, no notification. And no automatic OCR of this very save.
     */
    protected static void setSilentSave(DocumentModel doc) {
        doc.putContextData(VersioningService.VERSIONING_OPTION, VersioningOption.NONE);
        doc.putContextData(VersioningService.DISABLE_AUTOMATIC_VERSIONING, Boolean.TRUE);
        doc.putContextData(VersioningService.DISABLE_AUTO_CHECKOUT, Boolean.TRUE);
        doc.putContextData(DublinCoreListener.DISABLE_DUBLINCORE_LISTENER, Boolean.TRUE);
        doc.putContextData(DISABLE_NOTIFICATION_SERVICE, Boolean.TRUE);
        doc.putContextData(CoreSession.DISABLE_AUDIT_LOGGER, Boolean.TRUE);
        doc.putContextData(DISABLE_OCR_LISTENER, Boolean.TRUE);
    }

    /**
     * @return the live document, or {@code null} if it is gone or is a proxy or a version
     */
    protected static DocumentModel getDocument(CoreSession session, String docId) {
        var ref = new IdRef(docId);
        if (!session.exists(ref)) {
            return null;
        }
        DocumentModel doc = session.getDocument(ref);
        return doc.isProxy() || doc.isVersion() ? null : doc;
    }

    /**
     * @return the blob at the XPath, or {@code null} if the document has no such property or no blob there
     */
    public static Blob getBlob(DocumentModel doc, String xpath) {
        try {
            return doc.getPropertyValue(xpath) instanceof Blob blob ? blob : null;
        } catch (PropertyException e) {
            return null;
        }
    }

    /**
     * @return a modifiable copy of the OCR results of the document, empty if it has none
     */
    @SuppressWarnings("unchecked")
    public static List<Map<String, Serializable>> getResults(DocumentModel doc) {
        var results = new ArrayList<Map<String, Serializable>>();
        if (doc.hasFacet(FACET_OCR) && doc.getPropertyValue(PROP_RESULTS) instanceof List<?> list) {
            for (Object item : list) {
                results.add(new HashMap<>((Map<String, Serializable>) item));
            }
        }
        return results;
    }

    protected static String getStoredDigest(DocumentModel doc, String xpath) {
        return getResults(doc).stream()
                              .filter(result -> xpath.equals(result.get(RESULT_XPATH)))
                              .findFirst()
                              .map(result -> (String) result.get(RESULT_DIGEST))
                              .orElse(null);
    }

    /**
     * Removes the OCR result of the XPath from the document, in memory: the caller saves the document. The facet is
     * removed with its last result, unless it is declared on the document type: the list is then left empty.
     *
     * @return {@code true} if there was a result to remove
     */
    public static boolean removeResult(DocumentModel doc, String xpath) {
        List<Map<String, Serializable>> results = getResults(doc);
        if (!results.removeIf(result -> xpath.equals(result.get(RESULT_XPATH)))) {
            return false;
        }
        // Written in any case: removeFacet does nothing for a facet declared on the document type
        doc.setPropertyValue(PROP_RESULTS, (Serializable) results);
        if (results.isEmpty()) {
            doc.removeFacet(FACET_OCR);
        }
        return true;
    }
}
