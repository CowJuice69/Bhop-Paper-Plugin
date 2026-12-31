package org.bhop.bhopPlugin;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UpdateCheckerTest {
    @Test
    void picksHighestVersionNotFirstItemAndIgnoresDraftInvalidAndRemoteUrl() {
        String json = "[{\"tag_name\":\"v1.1.0\",\"draft\":false,\"prerelease\":false,\"html_url\":\"http://127.0.0.1/x\"},"
                + "{\"tag_name\":\"v1.10.0\",\"draft\":false,\"prerelease\":false},"
                + "{\"tag_name\":\"v1.9.0\",\"draft\":false},"
                + "{\"tag_name\":\"v9.0.0\",\"draft\":true,\"prerelease\":false},"
                + "{\"tag_name\":\"v99.0.0; rm -rf /\",\"draft\":false},"
                + "{\"tag_name\":\"v1.10.0-beta.2\",\"draft\":false,\"prerelease\":true}]";
        UpdateChecker.Update update = UpdateChecker.chooseUpdate(json, "1.1.0");
        assertNotNull(update);
        assertEquals("v1.10.0", update.label());
        assertFalse(update.prerelease());
        assertEquals("https://github.com/CowJuice69/Bhop-Paper-Plugin/releases/tag/v1.10.0", update.url());
    }

    @Test
    void includesPrereleasesLabelsThemAndComparesNumerically() {
        String json = "[{\"tag_name\":\"v1.2.0-beta.11\",\"draft\":false},{\"tag_name\":\"v1.2.0-beta.2\",\"draft\":false}]";
        UpdateChecker.Update update = UpdateChecker.chooseUpdate(json, "1.1.0");
        assertNotNull(update);
        assertEquals("v1.2.0-beta.11 (pre-release)", update.label());
        assertTrue(update.prerelease());
        assertTrue(update.url().endsWith("/releases/tag/v1.2.0-beta.11"));
        assertEquals("v2.0.0 (pre-release)", UpdateChecker.chooseUpdate("[{\"tag_name\":\"v2.0.0\",\"prerelease\":true}]", "1.0.0").label());
        assertNull(UpdateChecker.chooseUpdate("[{\"tag_name\":\"v1.2.0-beta.1\",\"draft\":false}]", "1.2.0"));
        assertNull(UpdateChecker.chooseUpdate("[{\"tag_name\":\"v1.2.0\",\"draft\":false}]", "1.2.0"));
        assertTrue(UpdateChecker.Version.parse("1.10.0").compareTo(UpdateChecker.Version.parse("1.9.0")) > 0);
        assertTrue(UpdateChecker.Version.parse("1.2.0").compareTo(UpdateChecker.Version.parse("1.2.0-beta.1")) > 0);
        assertNull(UpdateChecker.Version.parse("v1.2.3/../../x"));
        assertNull(UpdateChecker.Version.parse("v" + "9".repeat(40) + ".0.0"));
    }

    @Test
    void malformedJsonAndWrongTypesFailSilently() {
        assertNull(UpdateChecker.chooseUpdate("not json", "1.0.0"));
        assertNull(UpdateChecker.chooseUpdate("{}", "1.0.0"));
        assertNull(UpdateChecker.chooseUpdate("[null]", "1.0.0"));
        assertNull(UpdateChecker.chooseUpdate("[{\"tag_name\":12,\"draft\":false}]", "1.0.0"));
        assertNull(UpdateChecker.chooseUpdate("[{\"tag_name\":\"v2.0.0\",\"draft\":\"yes\"}]", "1.0.0"));
        assertNull(UpdateChecker.chooseUpdate("[{\"tag_name\":\"v2.0.0\",\"prerelease\":1}]", "1.0.0"));
        assertNull(UpdateChecker.chooseUpdate("[{\"tag_name\":\"v2.0.0-9999999999999999999\"}]", "1.0.0"));
        assertNull(UpdateChecker.chooseUpdate("[{\"tag_name\":\"v2.0.0\"}]", "2.0.0"));
    }
}
