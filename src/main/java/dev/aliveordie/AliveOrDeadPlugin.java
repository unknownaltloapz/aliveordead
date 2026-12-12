package dev.aliveordie;

import com.destroystokyo.paper.event.player.PlayerJumpEvent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public final class AliveOrDeadPlugin extends JavaPlugin implements Listener, CommandExecutor {

    private static final String PREFIX = ChatColor.DARK_GRAY + "[" + ChatColor.GOLD + "AliveOrDead"
            + ChatColor.DARK_GRAY + "] " + ChatColor.RESET;

    private final Set<UUID> participants = new HashSet<>();
    private final Set<UUID> answered = new HashSet<>();
    private final Set<UUID> penalized = new HashSet<>();
    private final Set<UUID> pendingPenalties = new HashSet<>();

    private BukkitTask nextRoundTask;
    private BukkitTask warningTask;
    private BukkitTask reactionTimeout;
    private boolean running;
    private boolean roundPending;
    private boolean roundOpen;
    private Call currentCall;
    private Call previousCall;

    private int minimumIntervalSeconds;
    private int maximumIntervalSeconds;
    private int nextRoundDelaySeconds;
    private int warningSeconds;
    private int reactionSeconds;
    private double wrongMoveDamage;
    private File pendingPenaltyFile;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        migrateConfig();
        loadSettings();
        loadPendingPenalties();

        Bukkit.getPluginManager().registerEvents(this, this);
        if (getCommand("aliveordie") != null) {
            getCommand("aliveordie").setExecutor(this);
        }

        if (getConfig().getBoolean("auto-start", true)) {
            startGame();
        }

        getLogger().info("AliveOrDead is ready (v0.0.1).");
    }

    @Override
    public void onDisable() {
        stopGame(false);
        savePendingPenalties();
    }

    private void migrateConfig() {
        int configVersion = getConfig().getInt("config-version", 1);
        if (configVersion < 2) {
            getConfig().set("reaction-time-seconds", 2);
        }
        if (configVersion < 3) {
            if (getConfig().getInt("warning-time-seconds", 0) <= 0) {
                getConfig().set("warning-time-seconds", 3);
            }
            configVersion = 3;
        }
        if (configVersion < 4) {
            getConfig().set("round-interval-min-seconds", 20);
            getConfig().set("round-interval-max-seconds", 120);
            getConfig().set("round-interval-seconds", null);
            getConfig().set("config-version", 4);
            saveConfig();
        }
    }

    private void loadSettings() {
        minimumIntervalSeconds = clampInterval(getConfig().getInt("round-interval-min-seconds", 20));
        maximumIntervalSeconds = clampInterval(getConfig().getInt("round-interval-max-seconds", 120));
        if (minimumIntervalSeconds > maximumIntervalSeconds) {
            int swap = minimumIntervalSeconds;
            minimumIntervalSeconds = maximumIntervalSeconds;
            maximumIntervalSeconds = swap;
        }
        warningSeconds = Math.max(1, Math.min(10, getConfig().getInt("warning-time-seconds", 3)));
        reactionSeconds = Math.max(1, Math.min(10, getConfig().getInt("reaction-time-seconds", 2)));

        double configuredDamage = getConfig().getDouble("wrong-move-damage", 10.0);
        wrongMoveDamage = Double.isFinite(configuredDamage) ? Math.max(0.0, configuredDamage) : 10.0;
    }

    private int clampInterval(int seconds) {
        return Math.max(20, Math.min(120, seconds));
    }

    private void startGame() {
        if (running) {
            return;
        }

        loadSettings();
        running = true;
        scheduleNextRound();
    }

    private void scheduleNextRound() {
        if (!running) {
            return;
        }

        cancelTask(nextRoundTask);
        nextRoundDelaySeconds = ThreadLocalRandom.current().nextInt(
                minimumIntervalSeconds, maximumIntervalSeconds + 1);
        nextRoundTask = Bukkit.getScheduler().runTaskLater(
                this,
                () -> {
                    nextRoundTask = null;
                    startRound();
                },
                nextRoundDelaySeconds * 20L
        );
    }

    private void stopGame(boolean notify) {
        running = false;
        roundPending = false;
        roundOpen = false;

        cancelTask(nextRoundTask);
        cancelTask(warningTask);
        cancelTask(reactionTimeout);
        nextRoundTask = null;
        warningTask = null;
        reactionTimeout = null;

        participants.clear();
        answered.clear();
        penalized.clear();
        currentCall = null;

        if (notify) {
            broadcast(PREFIX + ChatColor.RED + "The game has been stopped.");
        }
    }

    private void cancelTask(BukkitTask task) {
        if (task != null) {
            task.cancel();
        }
    }

    private void startRound() {
        if (!running) {
            return;
        }
        if (Bukkit.getOnlinePlayers().isEmpty()) {
            scheduleNextRound();
            return;
        }

        participants.clear();
        answered.clear();
        penalized.clear();

        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getGameMode() == GameMode.SURVIVAL
                    || player.getGameMode() == GameMode.ADVENTURE) {
                participants.add(player.getUniqueId());
            }
        }

        if (participants.isEmpty()) {
            scheduleNextRound();
            return;
        }

        Call next = ThreadLocalRandom.current().nextBoolean() ? Call.ALIVE : Call.DEAD;
        if (next == previousCall) {
            next = next.opposite();
        }
        previousCall = next;
        currentCall = next;

        roundPending = true;
        roundOpen = false;
        warningTask = null;
        reactionTimeout = null;

        broadcast(PREFIX + ChatColor.YELLOW + ChatColor.BOLD + "GET READY! "
                + ChatColor.RESET + ChatColor.YELLOW + "A new command is coming in "
                + warningSeconds + " seconds. Wait for [GO]; there is no penalty during this warning.");
        scheduleWarningTick(warningSeconds);
    }

    private void scheduleWarningTick(int secondsRemaining) {
        warningTask = Bukkit.getScheduler().runTaskLater(this, () -> {
            if (!roundPending || roundOpen) {
                return;
            }

            int next = secondsRemaining - 1;
            if (next > 0) {
                broadcast(PREFIX + ChatColor.GRAY + next + "...");
                scheduleWarningTick(next);
            } else {
                openCall();
            }
        }, 20L);
    }

    private void openCall() {
        if (!roundPending) {
            return;
        }

        roundOpen = true;
        warningTask = null;

        String instruction = currentCall == Call.ALIVE
                ? "[GO] ALIVE! JUMP (SPACE) NOW. DO NOT SNEAK."
                : "[GO] DEAD! SNEAK (SHIFT) NOW. DO NOT JUMP.";
        ChatColor color = currentCall == Call.ALIVE ? ChatColor.GREEN : ChatColor.RED;

        broadcast(PREFIX + color + ChatColor.BOLD + instruction + ChatColor.RESET
                + ChatColor.YELLOW + " You have " + reactionSeconds + " seconds. React now!");

        reactionTimeout = Bukkit.getScheduler().runTaskLater(
                this,
                this::finishRound,
                reactionSeconds * 20L
        );
    }

    private void finishRound() {
        if (!roundPending) {
            return;
        }

        for (UUID id : participants) {
            if (answered.contains(id) || penalized.contains(id)) {
                continue;
            }

            Player player = Bukkit.getPlayer(id);
            if (player != null && player.isOnline()) {
                answered.add(id);
                penalized.add(id);
                penalize(player, "Too slow! You did not react within the time limit.");
            } else {
                pendingPenalties.add(id);
            }
        }

        savePendingPenalties();
        roundPending = false;
        roundOpen = false;
        participants.clear();
        answered.clear();
        penalized.clear();
        reactionTimeout = null;
        warningTask = null;
        currentCall = null;

        if (running) {
            scheduleNextRound();
            broadcast(PREFIX + ChatColor.YELLOW + "Round finished. Next round in "
                    + nextRoundDelaySeconds + " seconds.");
        }
    }

    private void handleMove(Player player, Call move) {
        UUID id = player.getUniqueId();
        if (!roundPending || !participants.contains(id) || penalized.contains(id)) {
            return;
        }

        // The warning phase is a safe preparation period. Ignore all jump/sneak
        // input until the [GO] message; it must never cause damage or a penalty.
        if (!roundOpen) {
            return;
        }

        if (move == Call.ALIVE && player.isSneaking()) {
            fail(player, "You cannot jump and sneak at the same time.");
            return;
        }

        if (move == Call.DEAD && !player.isOnGround()) {
            fail(player, "You cannot sneak while jumping or falling.");
            return;
        }

        if (answered.contains(id)) {
            if (move != currentCall) {
                fail(player, "You used both actions in the same round.");
            }
            return;
        }

        if (move != currentCall) {
            fail(player, "Wrong move! The command was " + currentCall.name() + ".");
            return;
        }

        answered.add(id);
        player.sendMessage(PREFIX + ChatColor.GREEN + "Correct! Wait for the next round.");
    }

    private void fail(Player player, String reason) {
        UUID id = player.getUniqueId();
        if (!penalized.add(id)) {
            return;
        }
        answered.add(id);
        penalize(player, reason);
    }

    private void penalize(Player player, String reason) {
        player.sendMessage(PREFIX + ChatColor.RED + reason + " -"
                + formatDamage(wrongMoveDamage) + " damage.");
        if (wrongMoveDamage > 0.0) {
            player.damage(wrongMoveDamage);
        }
    }

    private void broadcast(String message) {
        // Send directly to online players instead of Bukkit.broadcastMessage.
        // This avoids the return-type linkage mismatch seen on some 26.3 builds.
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.sendMessage(message);
        }
    }

    private String formatDamage(double damage) {
        if (damage == Math.rint(damage)) {
            return Integer.toString((int) damage);
        }
        return Double.toString(damage);
    }

    @EventHandler(ignoreCancelled = true)
    public void onJump(PlayerJumpEvent event) {
        Player player = event.getPlayer();
        handleMove(player, Call.ALIVE);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSneak(PlayerToggleSneakEvent event) {
        if (!event.isSneaking()) {
            return;
        }
        handleMove(event.getPlayer(), Call.DEAD);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();

        if (roundPending && participants.contains(id)
                && !answered.contains(id) && !penalized.contains(id)) {
            if (roundOpen) {
                pendingPenalties.add(id);
                answered.add(id);
                savePendingPenalties();
                broadcast(PREFIX + ChatColor.RED + player.getName()
                        + " left during an active round. A penalty has been saved for their next login.");
            } else {
                // Leaving during the warning phase is allowed and never penalized.
                participants.remove(id);
                if (participants.isEmpty()) {
                    cancelTask(warningTask);
                    warningTask = null;
                    roundPending = false;
                    currentCall = null;
                    scheduleNextRound();
                }
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        if (!pendingPenalties.contains(id)) {
            return;
        }

        Bukkit.getScheduler().runTaskLater(this, () -> {
            Player onlinePlayer = Bukkit.getPlayer(id);
            if (onlinePlayer == null || !onlinePlayer.isOnline() || !pendingPenalties.contains(id)) {
                return;
            }

            penalize(onlinePlayer, "You left during an active round. Your saved penalty is being applied.");
            pendingPenalties.remove(id);
            savePendingPenalties();
        }, 1L);
    }

    private void loadPendingPenalties() {
        pendingPenaltyFile = new File(getDataFolder(), "pending-penalties.txt");
        pendingPenalties.clear();
        if (!pendingPenaltyFile.isFile()) {
            return;
        }

        try {
            for (String line : Files.readAllLines(pendingPenaltyFile.toPath(), StandardCharsets.UTF_8)) {
                try {
                    pendingPenalties.add(UUID.fromString(line.trim()));
                } catch (IllegalArgumentException ignored) {
                    getLogger().warning("Ignoring invalid UUID in pending-penalties.txt: " + line);
                }
            }
        } catch (IOException exception) {
            getLogger().severe("Could not load pending penalties: " + exception.getMessage());
        }
    }

    private void savePendingPenalties() {
        if (pendingPenaltyFile == null) {
            pendingPenaltyFile = new File(getDataFolder(), "pending-penalties.txt");
        }

        try {
            Files.createDirectories(pendingPenaltyFile.toPath().getParent());
            StringBuilder contents = new StringBuilder();
            for (UUID id : pendingPenalties) {
                contents.append(id).append('\n');
            }
            Files.writeString(pendingPenaltyFile.toPath(), contents, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            getLogger().severe("Could not save pending penalties: " + exception.getMessage());
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length != 1) {
            sender.sendMessage(PREFIX + ChatColor.YELLOW + "Usage: /aliveordie <start|stop|status>");
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "start" -> {
                if (running) {
                    sender.sendMessage(PREFIX + ChatColor.YELLOW + "The game is already running.");
                } else {
                    startGame();
                    sender.sendMessage(PREFIX + ChatColor.GREEN + "Game started. First round in "
                            + nextRoundDelaySeconds + " seconds.");
                }
            }
            case "stop" -> {
                if (!running) {
                    sender.sendMessage(PREFIX + ChatColor.YELLOW + "The game is not running.");
                } else {
                    stopGame(true);
                }
            }
            case "status" -> sender.sendMessage(PREFIX + (running
                    ? (roundPending
                        ? ChatColor.GREEN + "Running. A round is in progress."
                        : ChatColor.GREEN + "Running. Next round in " + nextRoundDelaySeconds + " seconds.")
                    : ChatColor.RED + "Stopped."));
            default -> sender.sendMessage(PREFIX + ChatColor.YELLOW
                    + "Usage: /aliveordie <start|stop|status>");
        }
        return true;
    }

    private enum Call {
        ALIVE,
        DEAD;

        private Call opposite() {
            return this == ALIVE ? DEAD : ALIVE;
        }
    }
}
