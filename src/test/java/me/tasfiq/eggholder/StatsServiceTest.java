package me.tasfiq.eggholder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StatsServiceTest {

    private static EggHolderPlugin plugin(Path dir) {
        EggHolderPlugin plugin = mock(EggHolderPlugin.class);
        when(plugin.getDataFolder()).thenReturn(dir.toFile());
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        return plugin;
    }

    private static Player player(String name) {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.nameUUIDFromBytes(name.getBytes()));
        when(player.getName()).thenReturn(name);
        return player;
    }

    @Test
    void topRanksByValueAndSkipsZeroes(@TempDir Path dir) {
        StatsService stats = new StatsService(plugin(dir));
        Player alice = player("Alice");
        Player bob = player("Bob");
        Player carol = player("Carol");
        stats.addKill(alice);
        stats.addKill(bob);
        stats.addKill(bob);
        stats.addDeath(carol);

        List<StatsService.Entry> top = stats.top(StatsService.Category.KILLS, false, 10);
        assertEquals(List.of("Bob", "Alice"), top.stream().map(StatsService.Entry::name).toList());
        assertEquals(1, stats.top(StatsService.Category.DEATHS, false, 10).size());
    }

    @Test
    void matchStatsResetButLifetimeKeepsGrowing(@TempDir Path dir) {
        StatsService stats = new StatsService(plugin(dir));
        Player alice = player("Alice");
        stats.addKill(alice);
        stats.startMatch();
        stats.addKill(alice);

        assertEquals(1, stats.matchOf(alice.getUniqueId()).kills());
        assertEquals(2, stats.lifetimeOf(alice.getUniqueId()).kills());
    }

    @Test
    void statsSurviveSaveAndLoad(@TempDir Path dir) {
        EggHolderPlugin plugin = plugin(dir);
        StatsService first = new StatsService(plugin);
        Player alice = player("Alice");
        first.addKill(alice);
        first.addCrystal(alice);
        for (int i = 0; i < 90; i++) {
            first.addEggSecond(alice);
        }
        first.save();

        StatsService second = new StatsService(plugin);
        second.load();
        StatsService.Entry entry = second.lifetimeByName("alice");
        assertNotNull(entry);
        assertEquals(1, entry.kills());
        assertEquals(1, entry.crystals());
        assertEquals(90L, entry.eggSeconds());
        assertNull(second.lifetimeByName("nobody"));
    }

    @Test
    void eggTimeIsFormattedAsMinutesAndSeconds() {
        assertEquals("45s", StatsService.formatValue(StatsService.Category.EGG, 45));
        assertEquals("1m 30s", StatsService.formatValue(StatsService.Category.EGG, 90));
        assertEquals("7", StatsService.formatValue(StatsService.Category.KILLS, 7));
    }
}
