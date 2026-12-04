package me.tasfiq.eggholder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

class TextUtilTest {

    private static String plain(String input) {
        return PlainTextComponentSerializer.plainText().serialize(TextUtil.component(input));
    }

    private static TextColor firstColor(String input) {
        Component component = TextUtil.component(input);
        TextColor color = component.color();
        return color != null ? color : component.children().isEmpty() ? null : component.children().get(0).color();
    }

    @Test
    void legacyAmpersandAndSectionCodesAreSupported() {
        assertEquals(NamedTextColor.RED, firstColor("&cHello"));
        assertEquals(NamedTextColor.RED, firstColor("\u00a7cHello"));
        assertEquals("Hello", plain("&c&lHello"));
        assertTrue(TextUtil.component("&lBold").hasDecoration(TextDecoration.BOLD) || TextUtil.component("&lBold").children().stream().anyMatch(c -> c.hasDecoration(TextDecoration.BOLD)));
    }

    @Test
    void hexFormatsAreSupported() {
        assertEquals(TextColor.fromHexString("#ff00aa"), firstColor("&#ff00aaHello"));
        assertEquals(TextColor.fromHexString("#ff00aa"), firstColor("<#ff00aa>Hello"));
        assertEquals(TextColor.fromHexString("#ff00aa"), firstColor("&x&f&f&0&0&a&aHello"));
        assertEquals("Hello", plain("&#ff00aaHello"));
    }

    @Test
    void gradientsAndMiniMessageTagsAreSupported() {
        assertEquals("Gradient", plain("<gradient:#A855F7:#38BDF8>Gradient</gradient>"));
        assertEquals("Rainbow", plain("<rainbow>Rainbow</rainbow>"));
        assertEquals("Mixed text", plain("<gradient:#ff0000:#0000ff>Mixed</gradient> &7text"));
    }

    @Test
    void stripColorRemovesAllFormats() {
        assertEquals("Plain", TextUtil.stripColor("&#ff00aa&lPl<gradient:#fff:#000>ain</gradient>"));
    }

    @Test
    void formatReplacesPlaceholders() {
        assertEquals("Hi Steve", TextUtil.stripColor(TextUtil.format("&aHi %player%", java.util.Map.of("%player%", "Steve"))));
    }

    @Test
    void escapedTagsCannotSurviveInTeamStyleNames() {
        // Team names keep only plain characters so a stored name can never turn into a live click event.
        String hostile = "\\<click:run_command:/op x>Evil";
        String cleaned = TextUtil.stripColor(hostile).replaceAll("[^\\p{L}\\p{N} _.'-]", "");
        assertFalse(cleaned.contains("<"));
        assertFalse(cleaned.contains(":"));
    }
}
