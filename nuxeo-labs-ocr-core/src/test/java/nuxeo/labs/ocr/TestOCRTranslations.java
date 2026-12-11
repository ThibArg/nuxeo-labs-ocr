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

import static java.nio.charset.StandardCharsets.UTF_8;
import static nuxeo.labs.ocr.OCRConstants.EVENT_OCR_DONE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.BeforeClass;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import nuxeo.labs.ocr.audit.OCRAuditComponent;

/**
 * Checks the translations that {@code deployment-fragment.xml} appends to the files of the server. They are only
 * used on a running server, so nothing else tests them: an invalid JSON file makes the deployment fail (Nuxeo merges
 * the JSON files), a missing key shows as the key itself.
 */
public class TestOCRTranslations {

    protected static final String WEB_UI_EN = "web/nuxeo.war/ui/i18n/messages.json";

    protected static final String WEB_UI_FR = "web/nuxeo.war/ui/i18n/messages-fr.json";

    protected static final String SERVER_EN = "OSGI-INF/l10n/messages_en_US.properties";

    protected static final String SERVER_FR = "OSGI-INF/l10n/messages_fr_FR.properties";

    protected static final String FRAGMENT = "OSGI-INF/deployment-fragment.xml";

    /** Where the fragment unzips the bundle. */
    protected static final String FRAGMENT_TMP_PREFIX = "${bundle.fileName}.tmp/";

    /** The keys Web UI builds from the event id: History tab and audit screens, Activity panel. */
    protected static final List<String> WEB_UI_KEYS = List.of("eventType." + EVENT_OCR_DONE,
            "activity." + EVENT_OCR_DONE);

    protected static final String LABEL_KEY = "nuxeo.labs.audit.event.ocrDone";

    /** The content of the bundle: target/classes. */
    protected static Path bundle;

    @BeforeClass
    public static void findBundle() throws URISyntaxException {
        bundle = Path.of(OCRAuditComponent.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    @Test
    public void testWebUITranslations() throws IOException {
        Map<String, String> en = readJson(WEB_UI_EN);
        Map<String, String> fr = readJson(WEB_UI_FR);

        assertTrue(en.keySet().containsAll(WEB_UI_KEYS));
        assertEquals(en.keySet(), fr.keySet());
        en.values().forEach(value -> assertFalse(value.isBlank()));
        fr.values().forEach(value -> assertFalse(value.isBlank()));
        assertEquals("OCR Done", en.get("eventType." + EVENT_OCR_DONE));
    }

    @Test
    public void testServerTranslations() throws IOException {
        Properties en = readProperties(SERVER_EN);
        Properties fr = readProperties(SERVER_FR);

        assertEquals(en.stringPropertyNames(), fr.stringPropertyNames());
        assertEquals("OCR Done", en.getProperty(LABEL_KEY));
        assertEquals("OCR effectu\u00e9", fr.getProperty(LABEL_KEY));
    }

    @Test
    public void testEventTypeLabelsAreTranslated() throws IOException {
        Properties en = readProperties(SERVER_EN);
        Properties fr = readProperties(SERVER_FR);
        List<String> lines = Files.readAllLines(bundle.resolve(OCRAuditComponent.EVENT_TYPES_CSV), UTF_8);
        // Same columns as the event-types.csv of the platform
        assertEquals("id,label,obsolete,ordering", lines.get(0));

        List<String[]> rows = lines.stream()
                                   .skip(1)
                                   .filter(line -> !line.isBlank())
                                   .map(line -> line.replace("\"", "").split(","))
                                   .toList();
        assertTrue(rows.stream().anyMatch(row -> EVENT_OCR_DONE.equals(row[0])));
        for (String[] row : rows) {
            assertEquals(4, row.length);
            assertTrue("No English label for " + row[0], en.containsKey(row[1]));
            assertTrue("No French label for " + row[0], fr.containsKey(row[1]));
        }
    }

    @Test
    public void testFragmentAppendsFilesOfTheBundle() throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        var fragment = factory.newDocumentBuilder().parse(bundle.resolve(FRAGMENT).toFile());

        NodeList appends = fragment.getElementsByTagName("append");
        assertTrue(appends.getLength() > 0);
        for (int i = 0; i < appends.getLength(); i++) {
            String from = ((Element) appends.item(i)).getAttribute("from");
            assertTrue(from, from.startsWith(FRAGMENT_TMP_PREFIX));
            assertTrue(from, Files.isRegularFile(bundle.resolve(from.substring(FRAGMENT_TMP_PREFIX.length()))));
        }
    }

    protected static Map<String, String> readJson(String path) throws IOException {
        return new ObjectMapper().readValue(bundle.resolve(path).toFile(), new TypeReference<Map<String, String>>() {
        });
    }

    /**
     * Reads a properties file, checking it is ASCII: other characters must be written as unicode escapes.
     */
    protected static Properties readProperties(String path) throws IOException {
        byte[] bytes = Files.readAllBytes(bundle.resolve(path));
        for (byte b : bytes) {
            assertTrue(path + " must be ASCII", b >= 0);
        }
        var properties = new Properties();
        try (InputStream in = Files.newInputStream(bundle.resolve(path))) {
            properties.load(in);
        }
        return properties;
    }
}
