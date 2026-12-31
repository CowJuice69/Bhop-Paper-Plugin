package org.bhop.bhopPlugin;

import com.destroystokyo.paper.event.player.PlayerJumpEvent;
import io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class BhopPlugin extends JavaPlugin implements Listener {

    private static final String PERMISSION_USE = "bhop.use";
    private static final String PERMISSION_RELOAD = "bhop.reload";
    private static final String PERMISSION_UPDATE = "bhop.update";

    // Update notice: fixed GitHub endpoints only. No text or URL from the
    // response is shown except a strictly parsed version tag.
    private static final String RELEASES_API_URL =
            "https://api.github.com/repos/CowJuice69/Bhop-Paper-Plugin/releases?per_page=20";
    private static final String RELEASE_PAGE_BASE =
            "https://github.com/CowJuice69/Bhop-Paper-Plugin/releases/tag/";
    private static final String UPDATE_USER_AGENT = "BhopPlugin-update-check";
    private static final Duration UPDATE_TIMEOUT = Duration.ofSeconds(5);
    private static final long UPDATE_CHECK_PERIOD_HOURS = 12L;
    private static final int MAX_RESPONSE_BYTES = 512 * 1024;
    private static final int MAX_JSON_DEPTH = 32;
    private static final Object JSON_NUMBER = new Object();
    private static final Pattern VERSION_PATTERN = Pattern.compile(
            "v?(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)"
                    + "(?:-((?:0|[1-9][0-9]*|[0-9]*[A-Za-z-][0-9A-Za-z-]*)"
                    + "(?:\\.(?:0|[1-9][0-9]*|[0-9]*[A-Za-z-][0-9A-Za-z-]*))*))?"
                    + "(?:\\+([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?");

    private static final double DEFAULT_SPEED_BOOST = 1.28;
    private static final double DEFAULT_MAX_SPEED = 4.5;
    private static final long DEFAULT_GROUND_GRACE_MILLIS = 500L;

    /** Below this horizontal speed (blocks/tick) there is no meaningful momentum to scale. */
    private static final double MIN_HORIZONTAL_SPEED = 0.01;
    /** Skip velocity updates that would not change the player's speed noticeably. */
    private static final double SPEED_EPSILON = 1e-4;

    /** Moving slower than this (blocks per move) means the player stopped, e.g. against a wall. */
    private static final double STOPPED_DISTANCE = 0.03;

    private double speedBoost;
    private double maxSpeed;
    private long groundGraceMillis;
    private boolean debug;
    private volatile boolean updateCheck;
    private volatile boolean pluginEnabled;
    private volatile UpdateInfo availableUpdate;
    private volatile Version currentVersion;
    private GlobalRegionScheduler globalScheduler;
    private ScheduledTask updateInitialTask;
    private ScheduledTask updatePeriodicTask;

    private final Map<UUID, Double> playerSpeed = new HashMap<>();
    private final Map<UUID, Long> groundTime = new HashMap<>();
    private final Map<UUID, Double> lastMoveDistance = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadConfigValues();
        pluginEnabled = true;
        globalScheduler = getServer().getGlobalRegionScheduler();
        currentVersion = Version.parse(getPluginMeta().getVersion());
        getServer().getPluginManager().registerEvents(this, this);
        syncUpdateCheck(false);
        getLogger().info("BhopPlugin enabled!");
    }

    @Override
    public void onDisable() {
        pluginEnabled = false;
        cancelUpdateCheck();
        availableUpdate = null;
        if (globalScheduler != null) {
            globalScheduler.cancelTasks(this);
        }
        playerSpeed.clear();
        groundTime.clear();
        lastMoveDistance.clear();
        getLogger().info("BhopPlugin disabled!");
    }

    private void loadConfigValues() {
        double configuredBoost = getConfig().getDouble("bhop.speed-boost", DEFAULT_SPEED_BOOST);
        if (Double.isFinite(configuredBoost) && configuredBoost >= 1.0) {
            speedBoost = configuredBoost;
        } else {
            getLogger().warning("bhop.speed-boost must be >= 1.0; using default " + DEFAULT_SPEED_BOOST);
            speedBoost = DEFAULT_SPEED_BOOST;
        }

        double configuredMax = getConfig().getDouble("bhop.max-speed", DEFAULT_MAX_SPEED);
        if (Double.isFinite(configuredMax) && configuredMax > 0.0) {
            maxSpeed = configuredMax;
        } else {
            getLogger().warning("bhop.max-speed must be > 0; using default " + DEFAULT_MAX_SPEED);
            maxSpeed = DEFAULT_MAX_SPEED;
        }

        long configuredGrace = getConfig().getLong("bhop.ground-grace-millis", DEFAULT_GROUND_GRACE_MILLIS);
        if (configuredGrace < 0L) {
            getLogger().warning("bhop.ground-grace-millis must be >= 0; using 0");
            configuredGrace = 0L;
        }
        groundGraceMillis = configuredGrace;

        debug = getConfig().getBoolean("bhop.debug", false);
        // Old config files without the key keep the update check enabled.
        updateCheck = getConfig().getBoolean("update-check", true);
        debug(() -> String.format(Locale.ROOT,
                "Config loaded: speed-boost=%.3f max-speed=%.3f ground-grace-millis=%d update-check=%s",
                speedBoost, maxSpeed, groundGraceMillis, updateCheck));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equalsIgnoreCase("bhopreload")) {
            return false;
        }
        if (!sender.hasPermission(PERMISSION_RELOAD)) {
            sender.sendMessage(Component.text("You don't have permission to use this command.", NamedTextColor.RED));
            return true;
        }

        boolean updateWasEnabled = updateCheck;
        reloadConfig();
        loadConfigValues();
        syncUpdateCheck(updateWasEnabled);
        sender.sendMessage(Component.text("Bhop config reloaded!", NamedTextColor.GREEN));
        return true;
    }

    @EventHandler(ignoreCancelled = true)
    public void onJump(PlayerJumpEvent event) {
        Player player = event.getPlayer();
        if (!player.hasPermission(PERMISSION_USE) || isBoostBlocked(player)) {
            return;
        }

        UUID id = player.getUniqueId();

        // Keep jumping again quickly to retain momentum; standing still on the ground
        // for longer than the grace period starts a fresh run instead.
        Long groundedSince = groundTime.remove(id);
        if (groundedSince != null && nowMillis() - groundedSince > groundGraceMillis) {
            playerSpeed.remove(id);
            debug(() -> player.getName() + ": momentum reset after standing on the ground too long");
        }

        // Stored momentum must not launch a player who was stopped by a wall or let go of the keys.
        Double moved = lastMoveDistance.get(id);
        if (moved != null && moved < STOPPED_DISTANCE) {
            reset(id, player.getName() + ": momentum reset after stopping");
        }

        // PlayerJumpEvent fires before the jump velocity is applied, so boost one tick later.
        getServer().getScheduler().runTaskLater(this, () -> applyBoost(player, id), 1L);
    }

    private void applyBoost(Player player, UUID id) {
        if (!player.isOnline() || !player.hasPermission(PERMISSION_USE) || isBoostBlocked(player)) {
            return;
        }

        Vector velocity = player.getVelocity();
        double horizontal = Math.sqrt(velocity.getX() * velocity.getX() + velocity.getZ() * velocity.getZ());
        if (horizontal < MIN_HORIZONTAL_SPEED) {
            return;
        }

        double stored = playerSpeed.getOrDefault(id, horizontal);
        double accelerated = Math.min(stored * speedBoost, maxSpeed);
        // Never slow the player down if they are already moving faster than the boosted value.
        double target = Math.max(accelerated, Math.min(horizontal, maxSpeed));
        playerSpeed.put(id, target);

        if (target <= horizontal + SPEED_EPSILON) {
            return;
        }

        double scale = target / horizontal;
        player.setVelocity(new Vector(
                velocity.getX() * scale,
                velocity.getY(),
                velocity.getZ() * scale
        ));
        debug(() -> String.format(Locale.ROOT, "%s: horizontal speed %.3f -> %.3f blocks/tick",
                player.getName(), horizontal, target));
    }

    // Player#isOnGround() is client-reported and deprecated, but it is still the most accurate
    // ground-contact signal available for this client-predicted movement mechanic.
    @SuppressWarnings("deprecation")
    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();

        // Fast path: players without stored momentum cost almost nothing.
        if (!playerSpeed.containsKey(id)) {
            return;
        }

        if (!player.hasPermission(PERMISSION_USE) || isBoostBlocked(player)) {
            reset(id, player.getName() + ": momentum cleared");
            return;
        }

        double dx = event.getTo().getX() - event.getFrom().getX();
        double dz = event.getTo().getZ() - event.getFrom().getZ();
        lastMoveDistance.put(id, Math.sqrt(dx * dx + dz * dz));

        if (player.isOnGround()) {
            long now = nowMillis();
            long groundedSince = groundTime.computeIfAbsent(id, key -> now);
            if (now - groundedSince > groundGraceMillis) {
                reset(id, player.getName() + ": momentum reset after standing on the ground too long");
            }
        } else {
            groundTime.remove(id);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        playerSpeed.remove(id);
        groundTime.remove(id);
        lastMoveDistance.remove(id);
    }

    /**
     * Runs on the player's region thread. Only one notice is sent per join,
     * from the cached result of the asynchronous check (no network here).
     */
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!updateCheck) {
            return;
        }
        UpdateInfo update = availableUpdate;
        if (update == null) {
            return;
        }
        Player player = event.getPlayer();
        if (!player.hasPermission(PERMISSION_UPDATE)) {
            return;
        }
        player.sendMessage(Component.text(
                "A new version of BhopPlugin is available: " + update.label()
                        + ". Release page: " + update.url(),
                NamedTextColor.GOLD));
    }

    private void syncUpdateCheck(boolean wasEnabled) {
        if (!pluginEnabled) {
            return;
        }
        if (!updateCheck) {
            cancelUpdateCheck();
            availableUpdate = null;
            return;
        }
        if (!wasEnabled || (updateInitialTask == null && updatePeriodicTask == null)) {
            cancelUpdateCheck();
            startUpdateCheck();
        }
    }

    /** Schedules the check immediately and then every 12 hours, off the main/region threads. */
    private void startUpdateCheck() {
        if (!updateCheck || currentVersion == null || globalScheduler == null
                || updateInitialTask != null || updatePeriodicTask != null) {
            return;
        }
        try {
            var asyncScheduler = getServer().getAsyncScheduler();
            updateInitialTask = asyncScheduler.runNow(this, task -> runUpdateCheck());
            updatePeriodicTask = asyncScheduler.runAtFixedRate(this, task -> runUpdateCheck(),
                    UPDATE_CHECK_PERIOD_HOURS, UPDATE_CHECK_PERIOD_HOURS, TimeUnit.HOURS);
        } catch (RuntimeException ignored) {
            // The notice is optional and must never break enabling or reloading.
            cancelUpdateCheck();
        }
    }

    private void cancelUpdateCheck() {
        ScheduledTask initial = updateInitialTask;
        updateInitialTask = null;
        if (initial != null) {
            initial.cancel();
        }
        ScheduledTask periodic = updatePeriodicTask;
        updatePeriodicTask = null;
        if (periodic != null) {
            periodic.cancel();
        }
    }

    /**
     * Runs on the async scheduler thread: only the HTTP GET, parsing and
     * scheduling a callback on the global region thread happen here. No
     * logger, player, config or other Bukkit game state is touched.
     */
    private void runUpdateCheck() {
        if (!pluginEnabled) {
            return;
        }
        try {
            byte[] body = fetchReleases();
            UpdateInfo latest = findLatestUpdate(decodeUtf8(body), currentVersion);
            GlobalRegionScheduler scheduler = globalScheduler;
            if (pluginEnabled && scheduler != null) {
                scheduler.execute(this, () -> applyUpdateResult(latest));
            }
        } catch (InterruptedException exc) {
            Thread.currentThread().interrupt();
        } catch (Exception ignored) {
            // Automatic checks are silent; keep any previously known notice.
        }
    }

    /** Runs on the global region thread, where logging and state updates are safe. */
    private void applyUpdateResult(UpdateInfo latest) {
        if (!pluginEnabled || !updateCheck) {
            return;
        }
        availableUpdate = latest;
        if (latest != null) {
            getLogger().info("A new version of BhopPlugin is available: " + latest.label()
                    + " (you are running " + currentVersion + "). Release page: " + latest.url());
        }
    }

    private static byte[] fetchReleases() throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(UPDATE_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        HttpRequest request = HttpRequest.newBuilder(URI.create(RELEASES_API_URL))
                .timeout(UPDATE_TIMEOUT)
                .header("User-Agent", UPDATE_USER_AGENT)
                .header("Accept", "application/vnd.github+json")
                .GET()
                .build();
        HttpResponse<InputStream> response =
                client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            if (response.statusCode() != 200) {
                throw new IOException("GitHub returned HTTP " + response.statusCode());
            }
            String contentLength = response.headers().firstValue("Content-Length").orElse(null);
            if (contentLength != null) {
                try {
                    if (Long.parseLong(contentLength) > MAX_RESPONSE_BYTES) {
                        throw new IOException("response too large");
                    }
                } catch (NumberFormatException ignored) {
                    // Fall through to the bounded read below.
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int read;
            while ((read = body.read(chunk)) != -1) {
                if (out.size() + read > MAX_RESPONSE_BYTES) {
                    throw new IOException("response too large");
                }
                out.write(chunk, 0, read);
            }
            return out.toByteArray();
        }
    }

    private static String decodeUtf8(byte[] body) throws CharacterCodingException {
        if (body.length > MAX_RESPONSE_BYTES) {
            throw new IllegalArgumentException("response too large");
        }
        return StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(body))
                .toString();
    }

    /**
     * Picks the highest strict SemVer release, ignoring drafts and unparsable
     * tags. Returns null unless it is newer than {@code current}.
     */
    private static UpdateInfo findLatestUpdate(String json, Version current) {
        Object root = JsonParser.parse(json);
        if (!(root instanceof List<?> releases)) {
            throw new IllegalArgumentException("release list expected");
        }
        UpdateInfo best = null;
        for (Object entry : releases) {
            if (!(entry instanceof Map<?, ?> fields)) {
                continue;
            }
            if (Boolean.TRUE.equals(fields.get("draft"))) {
                continue;
            }
            if (!(fields.get("tag_name") instanceof String tag)) {
                continue;
            }
            Version version = Version.parse(tag);
            if (version == null) {
                continue;
            }
            boolean prerelease = version.isPrerelease()
                    || Boolean.TRUE.equals(fields.get("prerelease"));
            UpdateInfo candidate = new UpdateInfo(version, tag, prerelease);
            if (best == null) {
                best = candidate;
                continue;
            }
            int order = candidate.version().compareTo(best.version());
            if (order > 0 || (order == 0 && best.prerelease() && !candidate.prerelease())) {
                best = candidate;
            }
        }
        if (best == null || best.version().compareTo(current) <= 0) {
            return null;
        }
        return best;
    }

    private record UpdateInfo(Version version, String tag, boolean prerelease) {
        String label() {
            return prerelease ? tag + " (pre-release)" : tag;
        }

        String url() {
            return RELEASE_PAGE_BASE + tag;
        }
    }

    /** Strict Semantic Versioning 2.0.0 value; build metadata is ignored for ordering. */
    private static final class Version implements Comparable<Version> {
        private final BigInteger major;
        private final BigInteger minor;
        private final BigInteger patch;
        private final List<String> prerelease;

        private Version(BigInteger major, BigInteger minor, BigInteger patch, List<String> prerelease) {
            this.major = major;
            this.minor = minor;
            this.patch = patch;
            this.prerelease = prerelease;
        }

        static Version parse(String tag) {
            if (tag == null || tag.isEmpty() || tag.length() > 128) {
                return null;
            }
            Matcher matcher = VERSION_PATTERN.matcher(tag);
            if (!matcher.matches()) {
                return null;
            }
            try {
                String pre = matcher.group(4);
                List<String> identifiers = pre == null || pre.isEmpty()
                        ? List.of()
                        : List.of(pre.split("\\."));
                return new Version(
                        new BigInteger(matcher.group(1)),
                        new BigInteger(matcher.group(2)),
                        new BigInteger(matcher.group(3)),
                        identifiers);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }

        boolean isPrerelease() {
            return !prerelease.isEmpty();
        }

        @Override
        public int compareTo(Version other) {
            int order = major.compareTo(other.major);
            if (order != 0) {
                return order;
            }
            order = minor.compareTo(other.minor);
            if (order != 0) {
                return order;
            }
            order = patch.compareTo(other.patch);
            if (order != 0) {
                return order;
            }
            if (prerelease.isEmpty() && other.prerelease.isEmpty()) {
                return 0;
            }
            if (prerelease.isEmpty()) {
                return 1;
            }
            if (other.prerelease.isEmpty()) {
                return -1;
            }
            int shared = Math.min(prerelease.size(), other.prerelease.size());
            for (int i = 0; i < shared; i++) {
                String left = prerelease.get(i);
                String right = other.prerelease.get(i);
                if (left.equals(right)) {
                    continue;
                }
                boolean leftNumeric = isNumeric(left);
                boolean rightNumeric = isNumeric(right);
                if (leftNumeric && rightNumeric) {
                    order = new BigInteger(left).compareTo(new BigInteger(right));
                    if (order != 0) {
                        return order;
                    }
                    continue;
                }
                if (leftNumeric != rightNumeric) {
                    return leftNumeric ? -1 : 1;
                }
                order = left.compareTo(right);
                if (order != 0) {
                    return order;
                }
            }
            return Integer.compare(prerelease.size(), other.prerelease.size());
        }

        private static boolean isNumeric(String identifier) {
            for (int i = 0; i < identifier.length(); i++) {
                char c = identifier.charAt(i);
                if (c < '0' || c > '9') {
                    return false;
                }
            }
            return true;
        }

        @Override
        public String toString() {
            String text = major + "." + minor + "." + patch;
            return prerelease.isEmpty() ? text : text + "-" + String.join(".", prerelease);
        }
    }

    /** Minimal strict JSON parser so the plugin stays dependency-free. */
    private static final class JsonParser {
        private final String text;
        private int pos;
        private int depth;

        private JsonParser(String text) {
            this.text = text;
        }

        static Object parse(String text) {
            JsonParser parser = new JsonParser(text);
            parser.skipWhitespace();
            Object value = parser.parseValue();
            parser.skipWhitespace();
            if (parser.pos != text.length()) {
                throw new IllegalArgumentException("trailing data");
            }
            return value;
        }

        private Object parseValue() {
            char c = peek();
            return switch (c) {
                case '{' -> parseObject();
                case '[' -> parseArray();
                case '"' -> parseString();
                case 't' -> {
                    literal("true");
                    yield Boolean.TRUE;
                }
                case 'f' -> {
                    literal("false");
                    yield Boolean.FALSE;
                }
                case 'n' -> {
                    literal("null");
                    yield null;
                }
                default -> {
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        yield parseNumber();
                    }
                    throw new IllegalArgumentException("unexpected value");
                }
            };
        }

        private Object parseObject() {
            enter();
            next();
            skipWhitespace();
            Map<String, Object> object = new LinkedHashMap<>();
            if (peekIfAny() == '}') {
                pos++;
                depth--;
                return object;
            }
            while (true) {
                skipWhitespace();
                if (peek() != '"') {
                    throw new IllegalArgumentException("object key expected");
                }
                String key = parseString();
                skipWhitespace();
                expect(':');
                skipWhitespace();
                object.put(key, parseValue());
                skipWhitespace();
                char c = next();
                if (c == ',') {
                    continue;
                }
                if (c == '}') {
                    depth--;
                    return object;
                }
                throw new IllegalArgumentException("',' or '}' expected");
            }
        }

        private Object parseArray() {
            enter();
            next();
            skipWhitespace();
            List<Object> array = new ArrayList<>();
            if (peekIfAny() == ']') {
                pos++;
                depth--;
                return array;
            }
            while (true) {
                skipWhitespace();
                array.add(parseValue());
                skipWhitespace();
                char c = next();
                if (c == ',') {
                    continue;
                }
                if (c == ']') {
                    depth--;
                    return array;
                }
                throw new IllegalArgumentException("',' or ']' expected");
            }
        }

        private String parseString() {
            expect('"');
            StringBuilder out = new StringBuilder();
            while (true) {
                char c = next();
                if (c == '"') {
                    return out.toString();
                }
                if (c < 0x20) {
                    throw new IllegalArgumentException("control character in string");
                }
                if (c != '\\') {
                    out.append(c);
                    continue;
                }
                char escape = next();
                switch (escape) {
                    case '"' -> out.append('"');
                    case '\\' -> out.append('\\');
                    case '/' -> out.append('/');
                    case 'b' -> out.append('\b');
                    case 'f' -> out.append('\f');
                    case 'n' -> out.append('\n');
                    case 'r' -> out.append('\r');
                    case 't' -> out.append('\t');
                    case 'u' -> parseUnicodeEscape(out);
                    default -> throw new IllegalArgumentException("invalid escape");
                }
            }
        }

        private void parseUnicodeEscape(StringBuilder out) {
            int first = parseHex4();
            int codePoint = first;
            if (first >= 0xD800 && first <= 0xDBFF) {
                if (peekIfAny() != '\\' || pos + 1 >= text.length() || text.charAt(pos + 1) != 'u') {
                    throw new IllegalArgumentException("unpaired surrogate");
                }
                pos += 2;
                int second = parseHex4();
                if (second < 0xDC00 || second > 0xDFFF) {
                    throw new IllegalArgumentException("unpaired surrogate");
                }
                codePoint = 0x10000 + ((first - 0xD800) << 10) + (second - 0xDC00);
            } else if (first >= 0xDC00 && first <= 0xDFFF) {
                throw new IllegalArgumentException("unpaired surrogate");
            }
            out.appendCodePoint(codePoint);
        }

        private int parseHex4() {
            int value = 0;
            for (int i = 0; i < 4; i++) {
                char c = next();
                int digit;
                if (c >= '0' && c <= '9') {
                    digit = c - '0';
                } else if (c >= 'a' && c <= 'f') {
                    digit = c - 'a' + 10;
                } else if (c >= 'A' && c <= 'F') {
                    digit = c - 'A' + 10;
                } else {
                    throw new IllegalArgumentException("invalid unicode escape");
                }
                value = (value << 4) | digit;
            }
            return value;
        }

        private Object parseNumber() {
            if (peekIfAny() == '-') {
                pos++;
            }
            char first = next();
            if (first == '0') {
                // A leading zero is the whole integer part.
            } else if (first >= '1' && first <= '9') {
                while (isDigit(peekIfAny())) {
                    pos++;
                }
            } else {
                throw new IllegalArgumentException("invalid number");
            }
            if (peekIfAny() == '.') {
                pos++;
                requireDigit();
                while (isDigit(peekIfAny())) {
                    pos++;
                }
            }
            if (peekIfAny() == 'e' || peekIfAny() == 'E') {
                pos++;
                if (peekIfAny() == '+' || peekIfAny() == '-') {
                    pos++;
                }
                requireDigit();
                while (isDigit(peekIfAny())) {
                    pos++;
                }
            }
            return JSON_NUMBER;
        }

        private void requireDigit() {
            if (!isDigit(peekIfAny())) {
                throw new IllegalArgumentException("digit expected");
            }
            pos++;
        }

        private static boolean isDigit(int c) {
            return c >= '0' && c <= '9';
        }

        private void literal(String word) {
            if (!text.startsWith(word, pos)) {
                throw new IllegalArgumentException("invalid literal");
            }
            pos += word.length();
        }

        private void enter() {
            if (++depth > MAX_JSON_DEPTH) {
                throw new IllegalArgumentException("JSON too deep");
            }
        }

        private void expect(char expected) {
            if (next() != expected) {
                throw new IllegalArgumentException("'" + expected + "' expected");
            }
        }

        private char peek() {
            if (pos >= text.length()) {
                throw new IllegalArgumentException("unexpected end of JSON");
            }
            return text.charAt(pos);
        }

        private int peekIfAny() {
            return pos < text.length() ? text.charAt(pos) : -1;
        }

        private char next() {
            char c = peek();
            pos++;
            return c;
        }

        private void skipWhitespace() {
            while (pos < text.length()) {
                char c = text.charAt(pos);
                if (c != ' ' && c != '\n' && c != '\r' && c != '\t') {
                    break;
                }
                pos++;
            }
        }
    }

    private static boolean isBoostBlocked(Player player) {
        return player.isInWater()
                || player.isInLava()
                || player.isFlying()
                || player.isGliding()
                || player.isInsideVehicle();
    }

    private static long nowMillis() {
        return System.nanoTime() / 1_000_000L;
    }

    private void reset(UUID id, String debugReason) {
        boolean hadMomentum = playerSpeed.remove(id) != null;
        groundTime.remove(id);
        lastMoveDistance.remove(id);
        if (hadMomentum) {
            debug(() -> debugReason);
        }
    }

    private void debug(Supplier<String> message) {
        if (debug) {
            getLogger().info(message);
        }
    }
}
