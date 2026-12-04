package me.tasfiq.eggholder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.util.StringUtil;

/** /endwarstats [player] and /endwarstats top [kills|egg|crystals|deaths]. */
public final class StatsCommand implements CommandExecutor, TabCompleter {

    private final EggHolderPlugin plugin;
    private final StatsService stats;

    public StatsCommand(EggHolderPlugin plugin, StatsService stats) {
        this.plugin = plugin;
        this.stats = stats;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        MessageManager messages = plugin.getMessageManager();
        if (args.length >= 1 && args[0].equalsIgnoreCase("top")) {
            StatsService.Category category = args.length >= 2 ? StatsService.Category.fromId(args[1]) : StatsService.Category.KILLS;
            if (category == null) {
                messages.sendPrefixed(sender, "stats-usage", Map.of("%label%", label));
                return true;
            }
            List<StatsService.Entry> top = stats.top(category, false, 10);
            sender.sendMessage(TextUtil.component(TextUtil.replacePlaceholders(messages.raw("stats-top-header"), Map.of("%title%", category.title()))));
            if (top.isEmpty()) {
                sender.sendMessage(TextUtil.component(messages.raw("stats-summary-none")));
                return true;
            }
            int rank = 1;
            for (StatsService.Entry entry : top) {
                sender.sendMessage(TextUtil.component(TextUtil.replacePlaceholders(messages.raw("stats-top-line"), Map.of(
                        "%rank%", Integer.toString(rank++),
                        "%player%", entry.name(),
                        "%value%", StatsService.formatValue(category, entry.value(category))))));
            }
            return true;
        }

        StatsService.Entry entry;
        String name;
        if (args.length >= 1) {
            entry = stats.lifetimeByName(args[0]);
            name = args[0];
        } else if (sender instanceof Player player) {
            entry = stats.lifetimeOf(player.getUniqueId());
            name = player.getName();
        } else {
            messages.sendPrefixed(sender, "stats-usage", Map.of("%label%", label));
            return true;
        }
        if (entry == null) {
            messages.sendPrefixed(sender, "stats-none", Map.of("%player%", name));
            return true;
        }
        sender.sendMessage(TextUtil.component(TextUtil.replacePlaceholders(messages.raw("stats-player"), Map.of(
                "%player%", entry.name(),
                "%kills%", Integer.toString(entry.kills()),
                "%deaths%", Integer.toString(entry.deaths()),
                "%egg%", StatsService.formatValue(StatsService.Category.EGG, entry.eggSeconds()),
                "%crystals%", Integer.toString(entry.crystals()),
                "%matches%", Integer.toString(entry.matches())))));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> matches = new ArrayList<>();
        if (args.length == 1) {
            List<String> options = new ArrayList<>(List.of("top"));
            Bukkit.getOnlinePlayers().forEach(player -> options.add(player.getName()));
            StringUtil.copyPartialMatches(args[0], options, matches);
        } else if (args.length == 2 && args[0].equalsIgnoreCase("top")) {
            for (StatsService.Category category : StatsService.Category.values()) {
                StringUtil.copyPartialMatches(args[1].toLowerCase(Locale.ROOT), List.of(category.id()), matches);
            }
        }
        Collections.sort(matches);
        return matches;
    }
}
