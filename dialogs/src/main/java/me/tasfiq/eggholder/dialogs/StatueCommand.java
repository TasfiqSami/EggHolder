package me.tasfiq.eggholder.dialogs;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;

/**
 * /endwarstatue [player] places a Mannequin wearing that player's skin as a champion statue.
 * /endwarstatue clear removes statues within 6 blocks. Only statues made by this command are ever removed.
 */
final class StatueCommand implements CommandExecutor {

    private static final String TAG = "eggholder_statue";

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player admin)) {
            sender.sendMessage("This command can only be used in-game.");
            return true;
        }
        if (!admin.hasPermission("eggholder.admin")) {
            admin.sendMessage(Component.text("You do not have permission to do that.", NamedTextColor.RED));
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("clear")) {
            int removed = 0;
            for (Entity entity : admin.getNearbyEntities(6, 6, 6)) {
                if (entity instanceof Mannequin && entity.getScoreboardTags().contains(TAG)) {
                    entity.remove();
                    removed++;
                }
            }
            admin.sendMessage(Component.text("Removed " + removed + " statue(s).", NamedTextColor.GRAY));
            return true;
        }
        Player target = args.length >= 1 ? admin.getServer().getPlayerExact(args[0]) : admin;
        if (target == null) {
            admin.sendMessage(Component.text("That player is not online.", NamedTextColor.RED));
            return true;
        }
        Location where = admin.getLocation();
        where.getWorld().spawn(where, Mannequin.class, statue -> {
            statue.setProfile(ResolvableProfile.resolvableProfile().uuid(target.getUniqueId()).name(target.getName()).build());
            statue.setImmovable(true);
            statue.setDescription(Component.text("End War Champion", NamedTextColor.GOLD));
            statue.customName(Component.text(target.getName(), NamedTextColor.YELLOW));
            statue.setCustomNameVisible(true);
            statue.setInvulnerable(true);
            statue.addScoreboardTag(TAG);
        });
        admin.sendMessage(Component.text("Statue of " + target.getName() + " placed. Use /endwarstatue clear nearby to remove it.", NamedTextColor.GRAY));
        return true;
    }
}
