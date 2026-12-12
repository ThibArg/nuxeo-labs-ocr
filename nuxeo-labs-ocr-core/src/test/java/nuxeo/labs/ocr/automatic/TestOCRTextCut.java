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

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * Plain JUnit test of the cut of the stored text. It cannot go through the repository: the test repository drops all
 * the surrogate characters (paired or not), so a half surrogate pair would not show.
 */
public class TestOCRTextCut {

    // "abc", an emoji (two chars), "def"
    protected static final String TEXT = "abc\uD83D\uDE00def";

    @Test
    public void testCutDoesNotSplitASurrogatePair() {
        assertEquals("abc", OCRDocumentProcessor.cut(TEXT, 4));
        assertEquals("abc\uD83D\uDE00", OCRDocumentProcessor.cut(TEXT, 5));
    }
}
