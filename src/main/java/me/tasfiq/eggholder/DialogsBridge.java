package me.tasfiq.eggholder;

import java.lang.reflect.Method;
import java.util.logging.Level;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Loads the dialog, statue and dead-body code only on servers that can run it. That code is compiled against a newer
 * Paper API and shipped inside this jar, so older servers never touch those classes.
 */
final class DialogsBridge {

    private static final String MODULE = "me.tasfiq.eggholder.dialogs.DialogsModule";

    private DialogsBridge() {
    }

    static void enable(JavaPlugin plugin) {
        try {
            Class.forName("io.papermc.paper.dialog.Dialog");
            Class<?> module = Class.forName(MODULE);
            module.getMethod("enable", JavaPlugin.class).invoke(null, plugin);
        } catch (ClassNotFoundException | NoClassDefFoundError unsupported) {
            unavailable(plugin, "needs Minecraft 1.21.7 or newer");
        } catch (ReflectiveOperationException | LinkageError failure) {
            plugin.getLogger().log(Level.WARNING, "Dialogs could not start; the chest menus still work.", failure);
            unavailable(plugin, "could not start on this server version");
        }
    }

    static void disable() {
        try {
            Class<?> module = Class.forName(MODULE);
            Method method = module.getMethod("disable");
            method.invoke(null);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            // Not loaded on this server.
        }
    }

    private static void unavailable(JavaPlugin plugin, String reason) {
        for (String name : new String[] {"endwardialog", "endwarstatue"}) {
            PluginCommand command = plugin.getCommand(name);
            if (command != null) {
                command.setExecutor((sender, cmd, label, args) -> {
                    sender.sendMessage("This command " + reason + ". Use /endwar settings instead.");
                    return true;
                });
            }
        }
    }
}
