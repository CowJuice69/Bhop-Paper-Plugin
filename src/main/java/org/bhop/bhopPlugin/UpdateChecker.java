package org.bhop.bhopPlugin;

import com.google.gson.*;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.regex.*;

/** Checks GitHub Releases for a newer version. It only reports a notice. */
final class UpdateChecker {
    static final long PERIOD_TICKS = 12L * 60L * 60L * 20L;
    private static final String API_URL = "https://api.github.com/repos/CowJuice69/Bhop-Paper-Plugin/releases?per_page=20";
    private static final String RELEASE_PAGE = "https://github.com/CowJuice69/Bhop-Paper-Plugin/releases/tag/";
    private static final String USER_AGENT = "BhopPlugin-update-check";
    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    private static final int MAX_BYTES = 512 * 1024;
    private static final Pattern VERSION = Pattern.compile("v?(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)"
            + "(?:-((?:0|[1-9][0-9]*|[0-9]*[A-Za-z-][0-9A-Za-z-]*)(?:\\.(?:0|[1-9][0-9]*|[0-9]*[A-Za-z-][0-9A-Za-z-]*))*))?"
            + "(?:\\+([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?");
    private UpdateChecker() { }

    /** Network entry point; any failure, bad JSON or wrong field type yields null (silent). */
    static Update check(String currentVersion) {
        try {
            return chooseUpdate(fetch(), currentVersion);
        } catch (InterruptedException exc) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception ignored) {
            return null;
        }
    }

    /** Pure selection from JSON text (local fixtures in tests); null on any problem or no newer version. */
    static Update chooseUpdate(String json, String currentVersion) {
        Version current = Version.parse(currentVersion);
        if (current == null) return null;
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonArray()) return null;
            Update best = null;
            for (JsonElement element : root.getAsJsonArray()) {
                if (!element.isJsonObject()) return null;
                JsonObject fields = element.getAsJsonObject();
                Boolean draft = flag(fields, "draft"), flagged = flag(fields, "prerelease");
                String tag = string(fields, "tag_name");
                if (draft == null || flagged == null || tag == null) return null;
                Version version = Version.parse(tag);
                if (draft || version == null) continue;
                Update candidate = new Update(version, tag, version.isPrerelease() || flagged);
                if (best == null) { best = candidate; continue; }
                int order = candidate.version().compareTo(best.version());
                if (order > 0 || (order == 0 && best.prerelease() && !candidate.prerelease())) best = candidate;
            }
            return best != null && best.version().compareTo(current) > 0 ? best : null;
        } catch (JsonParseException | IllegalStateException | NumberFormatException ignored) { return null; }
    }

    private static Boolean flag(JsonObject fields, String name) {
        JsonElement element = fields.get(name);
        if (element == null) return false;
        return element.isJsonPrimitive() && element.getAsJsonPrimitive().isBoolean() ? element.getAsBoolean() : null;
    }

    private static String string(JsonObject fields, String name) {
        JsonElement element = fields.get(name);
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString() ? element.getAsString() : null;
    }

    private static String fetch() throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT).followRedirects(HttpClient.Redirect.NEVER).build();
        HttpRequest request = HttpRequest.newBuilder(URI.create(API_URL)).timeout(TIMEOUT)
                .header("User-Agent", USER_AGENT).header("Accept", "application/vnd.github+json").GET().build();
        HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            if (response.statusCode() != 200) throw new IOException("GitHub returned HTTP " + response.statusCode());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int read;
            while ((read = body.read(chunk)) != -1) {
                if (out.size() + read > MAX_BYTES) throw new IOException("response too large");
                out.write(chunk, 0, read);
            }
            return out.toString(StandardCharsets.UTF_8);
        }
    }

    record Update(Version version, String tag, boolean prerelease) {
        String label() { return prerelease ? tag + " (pre-release)" : tag; }
        String url() { return RELEASE_PAGE + tag; }
    }

    static final class Version implements Comparable<Version> {
        final long major, minor, patch;
        final String[] pre;
        Version(long major, long minor, long patch, String[] pre) {
            this.major = major; this.minor = minor; this.patch = patch; this.pre = pre;
        }
        static Version parse(String tag) {
            if (tag == null || tag.isEmpty() || tag.length() > 128) return null;
            Matcher matcher = VERSION.matcher(tag);
            if (!matcher.matches()) return null;
            try {
                String prerelease = matcher.group(4);
                String[] ids = prerelease == null || prerelease.isEmpty() ? new String[0] : prerelease.split("\\.");
                for (String id : ids) if (numeric(id) && id.length() > 18) return null;
                return new Version(number(matcher.group(1)), number(matcher.group(2)), number(matcher.group(3)), ids);
            } catch (NumberFormatException ignored) { return null; }
        }
        private static long number(String digits) {
            if (digits.length() > 18) throw new NumberFormatException("too long");
            return Long.parseLong(digits);
        }
        private static boolean numeric(String text) {
            return !text.isEmpty() && text.chars().allMatch(c -> c >= '0' && c <= '9');
        }
        boolean isPrerelease() { return pre.length > 0; }
        @Override
        public int compareTo(Version other) {
            int order = Long.compare(major, other.major);
            if (order == 0) order = Long.compare(minor, other.minor);
            if (order == 0) order = Long.compare(patch, other.patch);
            if (order != 0 || (pre.length == 0 && other.pre.length == 0)) return order;
            if (pre.length == 0) return 1;
            if (other.pre.length == 0) return -1;
            for (int i = 0; i < Math.min(pre.length, other.pre.length); i++) {
                if (pre[i].equals(other.pre[i])) continue;
                boolean leftNumeric = numeric(pre[i]), rightNumeric = numeric(other.pre[i]);
                order = leftNumeric && rightNumeric ? Long.compare(Long.parseLong(pre[i]), Long.parseLong(other.pre[i]))
                        : leftNumeric != rightNumeric ? (leftNumeric ? -1 : 1) : pre[i].compareTo(other.pre[i]);
                if (order != 0) return order;
            }
            return Integer.compare(pre.length, other.pre.length);
        }
    }
}
