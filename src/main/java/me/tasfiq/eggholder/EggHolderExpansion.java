package me.tasfiq.eggholder;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * PlaceholderAPI expansion. Only loaded when PlaceholderAPI is installed.
 *
 * <p>%eggholder_holder%, %eggholder_phase%, %eggholder_kills%, %eggholder_streak%, %eggholder_team%,
 * %eggholder_team_kills%, %eggholder_stat_kills%, %eggholder_stat_deaths%, %eggholder_stat_crystals%,
 * %eggholder_stat_egg_seconds%, %eggholder_stat_matches%</p>
 */
final class EggHolderExpansion extends PlaceholderExpansion {

    private final EggHolderPlugin plugin;

    EggHolderExpansion(EggHolderPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "eggholder";
    }

    @Override
    public @NotNull String getAuthor() {
        return "TasfiqSami";
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public @Nullable String onRequest(OfflinePlayer offline, @NotNull String params) {
        EndWarService war = plugin.getEndWarService();
        switch (params.toLowerCase(java.util.Locale.ROOT)) {
            case "holder" -> {
                String holder = plugin.getEggHolderService().getCurrentHolderName();
                return holder == null ? "None" : holder;
            }
            case "phase" -> {
                return war.getDisplayPhase();
            }
            default -> {
            }
        }
        if (offline == null) {
            return "";
        }
        Player player = offline.getPlayer();
        TeamService.EndWarTeam team = player == null ? null : plugin.getTeamService().getTeam(player);
        StatsService.Entry life = plugin.getStatsService().lifetimeOf(offline.getUniqueId());
        return switch (params.toLowerCase(java.util.Locale.ROOT)) {
            case "kills" -> Integer.toString(war.getKills(player));
            case "streak" -> Integer.toString(war.getKillStreak(player));
            case "team" -> team == null ? "Solo" : team.name();
            case "team_kills" -> Integer.toString(team == null ? 0 : team.kills());
            case "stat_kills" -> Integer.toString(life == null ? 0 : life.kills());
            case "stat_deaths" -> Integer.toString(life == null ? 0 : life.deaths());
            case "stat_crystals" -> Integer.toString(life == null ? 0 : life.crystals());
            case "stat_egg_seconds" -> Long.toString(life == null ? 0L : life.eggSeconds());
            case "stat_matches" -> Integer.toString(life == null ? 0 : life.matches());
            default -> null;
        };
    }
}
