package me.tasfiq.eggholder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/** /endwar settings: live feature toggles and one-click triggers. Changes last until the next restart/reload. */
public final class AdminSettingsMenu implements Listener {

    private static final int SIZE = 54;
    private static final int START_SLOT = 49;
    private static final int STOP_SLOT = 50;
    private static final Map<String, Material> ICONS = Map.ofEntries(
            Map.entry("end-storm", Material.LIGHTNING_ROD),
            Map.entry("chaos-events", Material.DRAGON_BREATH),
            Map.entry("egg-locator", Material.COMPASS),
            Map.entry("anti-camp-detector", Material.CAMPFIRE),
            Map.entry("supply-drops", Material.CHEST),
            Map.entry("hotspot-rotation", Material.MAGMA_BLOCK),
            Map.entry("end-crystal-objectives", Material.END_CRYSTAL),
            Map.entry("audience-tools", Material.ECHO_SHARD),
            Map.entry("bridge-collapse-event", Material.CRACKED_STONE_BRICKS),
            Map.entry("egg-shockwave", Material.WIND_CHARGE),
            Map.entry("no-escape-timer", Material.ENDER_PEARL),
            Map.entry("panic-phase", Material.REDSTONE),
            Map.entry("overtime-win-condition", Material.CLOCK),
            Map.entry("mercyless-endgame", Material.WITHER_SKELETON_SKULL)
    );
    private static final java.util.Set<String> TRIGGERABLE = java.util.Set.of("end-storm", "chaos-events", "hotspot-rotation", "supply-drops", "audience-tools");

    private final EggHolderPlugin plugin;
    private final EndWarService endWarService;

    public AdminSettingsMenu(EggHolderPlugin plugin, EndWarService endWarService) {
        this.plugin = plugin;
        this.endWarService = endWarService;
    }

    public void open(Player player) {
        Inventory inventory = Bukkit.createInventory(new Holder(player.getUniqueId()), SIZE,
                TextUtil.component("<gradient:#7C5CFF:#19D3C5><bold>END WAR SETTINGS</bold></gradient>"));
        render(inventory);
        player.openInventory(inventory);
    }

    private void render(Inventory inventory) {
        inventory.clear();
        GuiStyle.frame(inventory);
        inventory.setItem(4, GuiStyle.info(Material.NETHER_STAR, "<gradient:#7C5CFF:#19D3C5><bold>Live controls</bold></gradient>", List.of(
                "<#A3AEC2>Left-click: <#F1F5F9>toggle a feature",
                "<#A3AEC2>Right-click: <#F1F5F9>trigger it now <#64748B>(if supported)",
                "<#64748B>Changes last until a reload or restart.")));

        List<Integer> slots = GuiStyle.contentSlots(inventory);
        List<String> ids = new ArrayList<>(endWarService.getFeatureIds());
        for (int index = 0; index < ids.size() && index < slots.size(); index++) {
            String id = ids.get(index);
            boolean enabled = endWarService.isFeatureEnabled(id);
            List<String> lore = new ArrayList<>();
            lore.add(enabled ? "<#34D399>✔ Enabled" : "<#F87171>✘ Disabled");
            lore.add("<#64748B>Left-click to " + (enabled ? "disable" : "enable"));
            if (TRIGGERABLE.contains(id)) {
                lore.add("<#64748B>Right-click to trigger now");
            }
            ItemStack item = GuiStyle.info(ICONS.getOrDefault(id, enabled ? Material.LIME_DYE : Material.GRAY_DYE),
                    (enabled ? "<#34D399>" : "<#F87171>") + "<bold>" + prettify(id), lore);
            inventory.setItem(slots.get(index), item);
        }
        inventory.setItem(START_SLOT, GuiStyle.info(Material.LIME_CONCRETE, "<#34D399><bold>Start match</bold>", List.of("<#A3AEC2>Opens the portal and begins the End War.")));
        inventory.setItem(STOP_SLOT, GuiStyle.info(Material.RED_CONCRETE, "<#F87171><bold>Stop match</bold>", List.of("<#A3AEC2>Ends the current match.")));
    }

    private static String prettify(String id) {
        StringBuilder out = new StringBuilder();
        for (String part : id.split("-")) {
            if (!part.isEmpty()) {
                out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1)).append(' ');
            }
        }
        return out.toString().trim();
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)
                || !player.getUniqueId().equals(holder.viewer())
                || !player.hasPermission("eggholder.admin")
                || event.getClickedInventory() == null
                || !event.getClickedInventory().equals(event.getView().getTopInventory())) {
            return;
        }

        int slot = event.getSlot();
        Inventory inventory = event.getView().getTopInventory();
        if (slot == START_SLOT) {
            if (endWarService.isGameRunning()) {
                plugin.getMessageManager().sendPrefixed(player, "game-already-running");
            } else if (!endWarService.startGame()) {
                plugin.getMessageManager().sendPrefixed(player, "game-start-failed");
            } else {
                plugin.getMessageManager().sendPrefixed(player, "game-started-admin");
            }
            return;
        }
        if (slot == STOP_SLOT) {
            endWarService.stopGame();
            plugin.getMessageManager().sendPrefixed(player, "game-stopped-admin");
            return;
        }

        List<Integer> slots = GuiStyle.contentSlots(inventory);
        int position = slots.indexOf(slot);
        List<String> ids = new ArrayList<>(endWarService.getFeatureIds());
        if (position < 0 || position >= ids.size()) {
            return;
        }
        String id = ids.get(position);
        if (event.isRightClick() && TRIGGERABLE.contains(id)) {
            if (endWarService.triggerFeature(id)) {
                plugin.getMessageManager().sendPrefixed(player, "endwar-feature-triggered", Map.of("%feature%", id));
            } else {
                plugin.getMessageManager().sendPrefixed(player, "endwar-feature-trigger-failed", Map.of("%feature%", id));
            }
            return;
        }
        if (event.isRightClick()) {
            return; // Right-click only triggers; it never toggles by accident.
        }
        boolean enable = !endWarService.isFeatureEnabled(id);
        endWarService.setFeature(id, enable);
        plugin.getMessageManager().sendPrefixed(player, "endwar-feature-set", Map.of("%feature%", id, "%state%", enable ? "enabled" : "disabled"));
        render(inventory);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    private record Holder(UUID viewer) implements InventoryHolder {
        @Override
        public Inventory getInventory() {
            return Bukkit.createInventory(this, 9);
        }
    }
}
