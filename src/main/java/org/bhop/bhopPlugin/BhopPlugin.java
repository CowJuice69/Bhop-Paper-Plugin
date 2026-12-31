package org.bhop.bhopPlugin;

import com.destroystokyo.paper.event.player.PlayerJumpEvent;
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
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

public final class BhopPlugin extends JavaPlugin implements Listener {

    private static final String PERMISSION_USE = "bhop.use";
    private static final String PERMISSION_RELOAD = "bhop.reload";
    private static final String PERMISSION_UPDATE = "bhop.update";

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
    private volatile UpdateChecker.Update availableUpdate;
    private volatile String currentVersion;
    private String lastLoggedUpdate;
    private BukkitScheduler scheduler;
    private BukkitTask updateTask;

    private final Map<UUID, Double> playerSpeed = new HashMap<>();
    private final Map<UUID, Long> groundTime = new HashMap<>();
    private final Map<UUID, Double> lastMoveDistance = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadConfigValues();
        pluginEnabled = true;
        scheduler = getServer().getScheduler();
        currentVersion = getPluginMeta().getVersion();
        getServer().getPluginManager().registerEvents(this, this);
        syncUpdateCheck(false);
        getLogger().info("BhopPlugin enabled!");
    }

    @Override
    public void onDisable() {
        pluginEnabled = false;
        cancelUpdateCheck();
        availableUpdate = null;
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
                "Config loaded: speed-boost=%.3f max-speed=%.3f ground-grace-millis=%d",
                speedBoost, maxSpeed, groundGraceMillis));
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

    /** One notice per join, from the cached check result; no network here. */
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!updateCheck) return;
        UpdateChecker.Update update = availableUpdate;
        if (update == null || !event.getPlayer().hasPermission(PERMISSION_UPDATE)) return;
        event.getPlayer().sendMessage(Component.text("A new version of BhopPlugin is available: "
                + update.label() + ". Release page: " + update.url(), NamedTextColor.GOLD));
    }

    private void syncUpdateCheck(boolean wasEnabled) {
        if (!pluginEnabled) return;
        if (!updateCheck) { cancelUpdateCheck(); availableUpdate = null; return; }
        if (!wasEnabled || updateTask == null) { cancelUpdateCheck(); startUpdateCheck(); }
    }

    private void startUpdateCheck() {
        if (!updateCheck || currentVersion == null || scheduler == null || updateTask != null) return;
        try {
            updateTask = scheduler.runTaskTimerAsynchronously(this, this::runUpdateCheck, 0L, UpdateChecker.PERIOD_TICKS);
        } catch (RuntimeException ignored) { cancelUpdateCheck(); }
    }

    private void cancelUpdateCheck() {
        BukkitTask task = updateTask;
        updateTask = null;
        if (task != null) task.cancel();
    }

    /** Async thread: HTTP, JSON selection and scheduling the main-thread result only; no Bukkit state. */
    private void runUpdateCheck() {
        if (!pluginEnabled) return;
        UpdateChecker.Update latest = UpdateChecker.check(currentVersion);
        BukkitScheduler mainScheduler = scheduler;
        if (!pluginEnabled || mainScheduler == null) return;
        try { mainScheduler.runTask(this, () -> applyUpdateResult(latest)); }
        catch (RuntimeException ignored) { /* Plugin disabled while the check was running. */ }
    }

    /** Main thread: cache the notice and log one line only when the version differs from the last logged one. */
    private void applyUpdateResult(UpdateChecker.Update latest) {
        if (!pluginEnabled || !updateCheck) return;
        if (latest == null) return; // Up to date, or the check failed: keep a notice already found.
        availableUpdate = latest;
        if (!latest.tag().equals(lastLoggedUpdate)) {
            lastLoggedUpdate = latest.tag();
            getLogger().info("A new version of BhopPlugin is available: " + latest.label()
                    + " (you are running " + currentVersion + "). Release page: " + latest.url());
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
