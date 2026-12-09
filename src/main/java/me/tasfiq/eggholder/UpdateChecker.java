package me.tasfiq.eggholder;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/**
 * Checks Modrinth once on startup for a newer EggHolder release and tells admins about it.
 * The check is asynchronous, makes a single GET request and never throws into the server thread.
 * Disable it with {@code systems.check-for-updates: false}.
 */
public final class UpdateChecker implements Listener {

    static final String PROJECT_URL = "https://modrinth.com/plugin/eggholder";
    private static final String API_URL = "https://api.modrinth.com/v2/project/jm0TqH0V/version?loaders=%5B%22paper%22%5D";
    private static final Pattern RELEASE_PATTERN = Pattern.compile(
            "\"version_number\"\\s*:\\s*\"([^\"]+)\".*?\"version_type\"\\s*:\\s*\"(\\w+)\"", Pattern.DOTALL);

    private final EggHolderPlugin plugin;
    private volatile String latestVersion;

    public UpdateChecker(EggHolderPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        if (!plugin.getConfig().getBoolean("systems.check-for-updates", true)) {
            return;
        }
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, this::check);
    }

    private void check() {
        String current = plugin.getDescription().getVersion();
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            HttpRequest request = HttpRequest.newBuilder(URI.create(API_URL))
                    .timeout(Duration.ofSeconds(8))
                    .header("User-Agent", "EggHolder-UpdateChecker/" + current)
                    .GET()
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return;
            }

            String newest = findNewestRelease(response.body());
            if (newest != null && isNewer(newest, current)) {
                latestVersion = newest;
                plugin.getLogger().info("EggHolder " + newest + " is available (running " + current + "): " + PROJECT_URL);
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (Exception ignored) {
            // Offline servers or Modrinth downtime must never produce noise or affect the plugin.
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        String latest = latestVersion;
        Player player = event.getPlayer();
        if (latest == null || !player.hasPermission("eggholder.admin")) {
            return;
        }

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                plugin.getMessageManager().sendPrefixed(player, "update-available", Map.of(
                        "%latest%", latest.replaceAll("[^A-Za-z0-9._+\\-]", ""),
                        "%current%", plugin.getDescription().getVersion(),
                        "%url%", PROJECT_URL));
            }
        }, 60L);
    }

    /** Returns the highest stable ("release") version number in a Modrinth version list, or null. */
    static String findNewestRelease(String json) {
        if (json == null) {
            return null;
        }
        String newest = null;
        Matcher matcher = RELEASE_PATTERN.matcher(json);
        while (matcher.find()) {
            if (!"release".equals(matcher.group(2))) {
                continue;
            }
            String candidate = matcher.group(1);
            if (newest == null || isNewer(candidate, newest)) {
                newest = candidate;
            }
        }
        return newest;
    }

    /** True when {@code candidate} is a higher dotted version than {@code current}; suffixes after '-' are ignored. */
    static boolean isNewer(String candidate, String current) {
        if (candidate == null || current == null) {
            return false;
        }
        int[] candidateParts = parts(candidate);
        int[] currentParts = parts(current);
        int length = Math.max(candidateParts.length, currentParts.length);
        for (int i = 0; i < length; i++) {
            int left = i < candidateParts.length ? candidateParts[i] : 0;
            int right = i < currentParts.length ? currentParts[i] : 0;
            if (left != right) {
                return left > right;
            }
        }
        return false;
    }

    private static int[] parts(String version) {
        String core = version == null ? "" : version.trim().replaceFirst("^[vV]", "");
        int suffix = core.indexOf('-');
        if (suffix >= 0) {
            core = core.substring(0, suffix);
        }

        String[] tokens = core.split("\\.");
        int[] numbers = new int[tokens.length];
        for (int i = 0; i < tokens.length; i++) {
            String digits = tokens[i].replaceAll("\\D", "");
            try {
                numbers[i] = digits.isEmpty() ? 0 : Integer.parseInt(digits);
            } catch (NumberFormatException exception) {
                numbers[i] = 0;
            }
        }
        return numbers;
    }
}
