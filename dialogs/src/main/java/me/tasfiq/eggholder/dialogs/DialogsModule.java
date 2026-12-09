package me.tasfiq.eggholder.dialogs;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Optional add-on for EggHolder. Shows the End War feature switches as a native dialog (Minecraft 1.21.6+, Paper 1.21.7+).
 * It only runs the existing {@code /endwar feature <id> on|off} command, so every rule EggHolder has still applies.
 */
public final class DialogsModule implements CommandExecutor {

    /** Feature id -> label shown in the dialog. Ids match EggHolder's {@code features.<id>.enabled} config keys. */
    private static final Map<String, String> FEATURES = new LinkedHashMap<>();

    static {
        FEATURES.put("end-storm", "End Storm");
        FEATURES.put("chaos-events", "Chaos events (low gravity, tiny)");
        FEATURES.put("egg-locator", "Egg locator bar (1.21.6+)");
        FEATURES.put("supply-drops", "Supply drops");
        FEATURES.put("hotspot-rotation", "Hotspot rotation");
        FEATURES.put("end-crystal-objectives", "Crystal objectives");
        FEATURES.put("bridge-collapse-event", "Bridge collapse");
        FEATURES.put("audience-tools", "Audience tools");
        FEATURES.put("anti-camp-detector", "Anti-camp detector");
        FEATURES.put("egg-shockwave", "Egg shockwave");
        FEATURES.put("no-escape-timer", "No Escape timer");
        FEATURES.put("panic-phase", "Panic phase");
        FEATURES.put("overtime-win-condition", "Overtime");
        FEATURES.put("mercyless-endgame", "Merciless endgame");
    }

    private static CorpseListener corpses;
    private final JavaPlugin plugin;

    private DialogsModule(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    /** Called by EggHolder (by reflection) on servers that have the Dialog API (Paper 1.21.7+). */
    public static void enable(JavaPlugin plugin) {
        DialogsModule module = new DialogsModule(plugin);
        if (plugin.getCommand("endwardialog") != null) {
            plugin.getCommand("endwardialog").setExecutor(module);
        }
        selfTest(plugin);
        // Mannequins exist from Minecraft 1.21.9. On 1.21.7/1.21.8 the dialog still works and statues/bodies are off.
        boolean mannequins;
        try {
            Class.forName("org.bukkit.entity.Mannequin");
            mannequins = true;
        } catch (ClassNotFoundException missing) {
            mannequins = false;
        }
        if (mannequins) {
            corpses = new CorpseListener(plugin);
            plugin.getServer().getPluginManager().registerEvents(corpses, plugin);
            if (plugin.getCommand("endwarstatue") != null) {
                plugin.getCommand("endwarstatue").setExecutor(new StatueCommand());
            }
        } else if (plugin.getCommand("endwarstatue") != null) {
            plugin.getCommand("endwarstatue").setExecutor((sender, command, label, args) -> {
                sender.sendMessage(net.kyori.adventure.text.Component.text("Statues need Minecraft 1.21.9 or newer."));
                return true;
            });
        }
    }

    public static void disable() {
        if (corpses != null) {
            corpses.removeAll();
            corpses = null;
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("This command can only be used in-game.");
            return true;
        }
        if (!player.hasPermission("eggholder.admin")) {
            player.sendMessage(Component.text("You do not have permission to do that.", NamedTextColor.RED));
            return true;
        }
        try {
            player.showDialog(buildDialog());
        } catch (RuntimeException | LinkageError failure) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Could not open the dialog", failure);
            player.sendMessage(Component.text("The dialog could not be opened. Use /endwar settings instead.", NamedTextColor.RED));
        }
        return true;
    }

    /** Dialog input keys may only contain letters, digits and underscores, so feature ids like end-storm are converted. */
    static String inputKey(String featureId) {
        return featureId.replace('-', '_');
    }

    /** Builds the dialog once at startup so a problem shows in the log (and in CI) instead of only when an admin clicks. */
    private static void selfTest(JavaPlugin plugin) {
        try {
            new DialogsModule(plugin).buildDialog();
            plugin.getLogger().info("Dialogs ready: /endwardialog is available.");
        } catch (RuntimeException | LinkageError failure) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Dialogs failed their startup self-test; /endwardialog will not work.", failure);
        }
    }

    /** Asks the running plugin for the real on/off state (menu and command toggles are not written to config). */
    private boolean liveState(String id, boolean fallback) {
        try {
            Object service = plugin.getClass().getMethod("getEndWarService").invoke(plugin);
            Object result = service.getClass().getMethod("isFeatureEnabled", String.class).invoke(service, id);
            return result instanceof Boolean value ? value : fallback;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            return fallback;
        }
    }

    private Dialog buildDialog() {
        FileConfiguration eggHolderConfig = plugin.getConfig();
        Map<String, Boolean> initial = new LinkedHashMap<>();
        List<DialogInput> inputs = new ArrayList<>();
        for (Map.Entry<String, String> feature : FEATURES.entrySet()) {
            boolean current = liveState(feature.getKey(), eggHolderConfig.getBoolean("features." + feature.getKey() + ".enabled", false));
            initial.put(feature.getKey(), current);
            inputs.add(DialogInput.bool(inputKey(feature.getKey()), Component.text(feature.getValue()))
                    .initial(current)
                    .build());
        }

        ActionButton apply = ActionButton.create(
                Component.text("Apply", NamedTextColor.GREEN),
                Component.text("Switch the features to match the boxes"),
                150,
                DialogAction.customClick((view, audience) -> {
                    if (!(audience instanceof Player player) || !player.hasPermission("eggholder.admin")) {
                        return;
                    }
                    for (Map.Entry<String, Boolean> entry : initial.entrySet()) {
                        Boolean wanted = view.getBoolean(inputKey(entry.getKey()));
                        if (wanted != null && !wanted.equals(entry.getValue())) {
                            Bukkit.dispatchCommand(player, "endwar feature " + entry.getKey() + (wanted ? " on" : " off"));
                        }
                    }
                }, ClickCallback.Options.builder().build())
        );
        ActionButton cancel = ActionButton.create(Component.text("Cancel", NamedTextColor.GRAY), null, 150, null);

        return Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().deserialize("<gradient:#7C5CFF:#19D3C5><bold>END WAR SETTINGS</bold></gradient>"))
                        .body(List.of(
                                DialogBody.item(new ItemStack(Material.DRAGON_EGG))
                                        .description(DialogBody.plainMessage(net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().deserialize("<#A3AEC2>Tick a box to turn a feature <#34D399>on<#A3AEC2>, untick to turn it <#F87171>off<#A3AEC2>.")))
                                        .showTooltip(false)
                                        .build()))
                        .inputs(inputs)
                        .build())
                .type(DialogType.confirmation(apply, cancel)));
    }
}
