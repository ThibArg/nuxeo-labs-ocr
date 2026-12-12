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

import java.time.Duration;

import org.nuxeo.runtime.transaction.TransactionHelper;

/**
 * Time limits of the OCR calls made inside a transaction: an OCR must end before the transaction times out, otherwise
 * its command line is killed and the work of the caller is lost.
 *
 * @since 2025.1
 */
public final class OCRTimeLimits {

    /** Time kept between the end of the OCR and the transaction timeout, for the caller to finish its work. */
    public static final Duration TRANSACTION_MARGIN = Duration.ofSeconds(60);

    private OCRTimeLimits() {
        // Utility class
    }

    /**
     * @return the time left before the current transaction times out, minus {@link #TRANSACTION_MARGIN} (zero when
     *         less), or {@code null} outside a transaction
     */
    public static Duration beforeTransactionTimeout() {
        int ttl = TransactionHelper.getTransactionTimeToLive();
        if (ttl < 0) {
            return null;
        }
        return Duration.ofSeconds(Math.max(0, ttl - TRANSACTION_MARGIN.toSeconds()));
    }
}
