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
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.nuxeo.runtime.api.Framework;

/**
 * Limits the number of OCRs run at the same time on this node by one caller (the synchronous operations, the fulltext
 * converter, ...). The number of permits is given at each call, typically read from nuxeo.conf: when it changes, a new
 * semaphore replaces the previous one, and a call in progress releases the one it acquired.
 *
 * @since 2025.1
 */
public class OCRConcurrencyLimit {

    private static final Logger log = LogManager.getLogger(OCRConcurrencyLimit.class);

    /** A permit to release once the OCR is done. Releasing it more than once has no effect. */
    public interface Permit extends AutoCloseable {

        @Override
        void close();
    }

    protected static final Permit NO_LIMIT = () -> {
    };

    protected record Limit(int permits, Semaphore semaphore) {
    }

    protected final AtomicReference<Limit> limit = new AtomicReference<>();

    /**
     * Takes a permit without waiting.
     *
     * @param permits the maximum number of OCRs at the same time, 0 or less for no limit
     * @return the permit, {@code null} when none is free
     */
    public Permit tryAcquire(int permits) {
        if (permits <= 0) {
            return NO_LIMIT;
        }
        Semaphore semaphore = semaphore(permits);
        return semaphore.tryAcquire() ? permit(semaphore) : null;
    }

    /**
     * Takes a permit, waiting at most the given time for one to be released.
     *
     * @param permits the maximum number of OCRs at the same time, 0 or less for no limit
     * @return the permit, {@code null} when none was released in time
     */
    public Permit tryAcquire(int permits, Duration wait) throws InterruptedException {
        if (permits <= 0) {
            return NO_LIMIT;
        }
        Semaphore semaphore = semaphore(permits);
        return semaphore.tryAcquire(wait.toMillis(), TimeUnit.MILLISECONDS) ? permit(semaphore) : null;
    }

    protected Semaphore semaphore(int permits) {
        return limit.updateAndGet(
                current -> current != null && current.permits() == permits ? current
                        : new Limit(permits, new Semaphore(permits)))
                    .semaphore();
    }

    protected Permit permit(Semaphore semaphore) {
        var released = new AtomicBoolean();
        return () -> {
            if (released.compareAndSet(false, true)) {
                semaphore.release();
            }
        };
    }

    /**
     * @return the integer value of a nuxeo.conf property, the default value when it is blank or invalid (WARN)
     */
    public static int intProperty(String name, int defaultValue) {
        String raw = StringUtils.strip(Framework.getProperty(name));
        if (StringUtils.isBlank(raw)) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            log.warn("Invalid value for {}: {}, using {}", name, raw, defaultValue);
            return defaultValue;
        }
    }
}
