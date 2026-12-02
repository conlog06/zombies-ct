package de.crafterteam.zombies.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.CommandSender;

/**
 * Texte & Farbpalette. Eigene Tags: &lt;pri&gt; Zombie-Grün, &lt;acc&gt; Gold, &lt;ok&gt;, &lt;bad&gt;, &lt;info&gt;,
 * &lt;mut&gt; Grau, &lt;dim&gt; Dunkelgrau, &lt;txt&gt; Weiß, &lt;gold&gt;-Ersatz &lt;g&gt;, &lt;logo&gt;.
 */
public final class Msg {

    public static final String PRIMARY = "#4ADE80";
    public static final String PRIMARY_2 = "#166534";
    public static final String ACCENT = "#FACC15";
    public static final String OK = "#4ADE80";
    public static final String BAD = "#F87171";
    public static final String INFO = "#60A5FA";
    public static final String MUTED = "#A1A1AA";
    public static final String DIM = "#52525B";
    public static final String TEXT = "#F4F4F5";
    public static final String BLOOD = "#DC2626";

    public static final String LOGO = "<bold><gradient:" + PRIMARY_2 + ":" + PRIMARY + ">ZOMBIES</gradient></bold>";
    public static String prefix = "<dim>[</dim><gradient:" + PRIMARY_2 + ":" + PRIMARY + ">Zombies</gradient><dim>]</dim> <mut>";

    private static final TagResolver PALETTE = TagResolver.resolver(
            color("pri", PRIMARY), color("acc", ACCENT), color("ok", OK), color("bad", BAD),
            color("info", INFO), color("mut", MUTED), color("dim", DIM), color("txt", TEXT),
            color("blood", BLOOD), color("g", "#FFC83D"),
            Placeholder.parsed("logo", LOGO));

    private static final MiniMessage MM = MiniMessage.builder().editTags(b -> b.resolver(PALETTE)).build();

    private Msg() {
    }

    private static TagResolver color(String name, String hex) {
        return TagResolver.resolver(name, (args, ctx) -> Tag.styling(TextColor.fromHexString(hex)));
    }

    public static Component mm(String text) {
        return MM.deserialize(legacy(text));
    }

    public static Component item(String text) {
        return MM.deserialize(legacy(text)).decoration(TextDecoration.ITALIC, false);
    }

    public static void send(CommandSender to, String text) {
        to.sendMessage(MM.deserialize(legacy(prefix + text)));
    }

    private static final java.util.regex.Pattern LEGACY = java.util.regex.Pattern.compile("[&§](#[0-9a-fA-F]{6}|[0-9a-fA-Fk-oK-OrR])");

    /**
     * Farbcodes überall erlauben: &c &l &#ff8800 (auch §) werden in MiniMessage umgewandelt.
     * "Hose & Stiefel" bleibt unverändert, weil nach dem &amp; kein Farbcode steht.
     */
    public static String legacy(String s) {
        if (s == null || (s.indexOf('&') < 0 && s.indexOf('§') < 0)) return s == null ? "" : s;
        java.util.regex.Matcher m = LEGACY.matcher(s);
        if (!m.find()) return s;
        StringBuilder out = new StringBuilder();
        m.reset();
        while (m.find()) {
            String c = m.group(1).toLowerCase();
            String tag = switch (c) {
                case "0" -> "<reset><black>"; case "1" -> "<reset><dark_blue>"; case "2" -> "<reset><dark_green>";
                case "3" -> "<reset><dark_aqua>"; case "4" -> "<reset><dark_red>"; case "5" -> "<reset><dark_purple>";
                case "6" -> "<reset><gold>"; case "7" -> "<reset><gray>"; case "8" -> "<reset><dark_gray>"; case "9" -> "<reset><blue>";
                case "a" -> "<reset><green>"; case "b" -> "<reset><aqua>"; case "c" -> "<reset><red>"; case "d" -> "<reset><light_purple>";
                case "e" -> "<reset><yellow>"; case "f" -> "<reset><white>";
                case "k" -> "<obfuscated>"; case "l" -> "<bold>"; case "m" -> "<strikethrough>"; case "n" -> "<underlined>";
                case "o" -> "<italic>"; case "r" -> "<reset>";
                default -> c.startsWith("#") ? "<reset><" + c + ">" : "";
            };
            m.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(tag));
        }
        m.appendTail(out);
        return out.toString();
    }

    public static String esc(String s) {
        return s == null ? "" : MM.escapeTags(s);
    }

    public static String plain(Component c) {
        return PlainTextComponentSerializer.plainText().serialize(c);
    }

    /** 1234567 → "1.234.567" */
    public static String num(long n) {
        return String.format(java.util.Locale.GERMANY, "%,d", n);
    }

    /** Lebensbalken aus ▌-Zeichen. */
    public static String bar(double value, double max, int len, String full, String empty) {
        int f = max <= 0 ? 0 : (int) Math.round(Math.max(0, Math.min(1, value / max)) * len);
        return "<" + full + ">" + "|".repeat(f) + "</" + full + "><" + empty + ">" + "|".repeat(len - f) + "</" + empty + ">";
    }
}
