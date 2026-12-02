package net.camacraft.camafy.gametest.screen;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.screen.ScreenDef;
import net.camacraft.camafy.screen.ScreenText;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

/**
 * Rich text and pictures in server screens (0.1.139): {@link ScreenText}'s markup, a screen's {@code markdown} switch
 * (texts of a screen without it stay as they were), the client's second reading of what the server sent (nothing
 * read twice), and the checks of a picture's link.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class ScreenTextGameTests {

    /** Each run of the component with its style: "text|bold italic underlined strikethrough color click". */
    private static List<String> runs(Component c) {
        List<String> out = new ArrayList<>();
        c.visit((Style s, String text) -> {
            if (text.isEmpty()) return java.util.Optional.empty();
            StringBuilder b = new StringBuilder(text.replace("\n", "\\n")).append('|');
            if (s.isBold()) b.append('B');
            if (s.isItalic()) b.append('I');
            if (s.isUnderlined()) b.append('U');
            if (s.isStrikethrough()) b.append('S');
            TextColor col = s.getColor();
            if (col != null) b.append(' ').append(col.serialize());
            ClickEvent click = s.getClickEvent();
            if (click != null) b.append(" ->").append(click.getValue());
            out.add(b.toString());
            return java.util.Optional.empty();
        }, Style.EMPTY);
        return out;
    }

    private static void expect(GameTestHelper h, List<String> problems, String what, List<String> got, List<String> want) {
        if (!got.equals(want)) problems.add(what + ": " + got + " (wanted " + want + ")");
    }

    @GameTest(template = "weather_floor", batch = "camafy_screen_text")
    public static void markupBecomesStyledParts(GameTestHelper h) {
        List<String> p = new ArrayList<>();
        expect(h, p, "emphasis", runs(ScreenText.parse("a **b** *c* __d__ ~~e~~ `*f*`")),
                List.of("a |", "b|B", " |", "c|I", " |", "d|U", " |", "e|S", " |", "*f*| #B8BCC8"));
        expect(h, p, "colours", runs(ScreenText.parse("&6gold &#FF8800hex <aqua>tag</aqua> back &rplain")),
                List.of("gold | gold", "hex | #FF8800", "tag| aqua", " back | #FF8800", "plain|"));
        expect(h, p, "game start's literal", runs(ScreenText.parse("§7Gold: §e**5**")),
                List.of("Gold: | gray", "5|B yellow"));
        expect(h, p, "link", runs(ScreenText.parse("see [our site](https://example.com) now")),
                List.of("see |", "our site|U #7FC8FF ->https://example.com", " now|"));
        expect(h, p, "lines", runs(ScreenText.parse("# Head\n- one\n  - two\n1. first\n> said\n---")),
                List.of("Head|BU", "\\n• one|", "\\n  ◦ two|", "\\n1. first|", "\\n|", "┃ said|I gray", "\\n|", "────────────────────| gray"));
        // a sign with no partner, a word with underscores, an escape: as they are
        expect(h, p, "left as is", runs(ScreenText.parse("5 * 3, Cool_Guy_99, \\*not\\*, AT&T, Rock & Roll")),
                List.of("5 * 3, Cool_Guy_99, *not*, AT&T, Rock & Roll|"));
        if (!p.isEmpty()) h.fail(String.join("; ", p));
        else h.succeed();
    }

    @GameTest(template = "weather_floor", batch = "camafy_screen_text")
    public static void theScreenSwitchDecidesAndNothingIsReadTwice(GameTestHelper h) {
        String body = "\"body\": [\"**plain** stays\", {\"type\": \"text\", \"id\": \"t\", \"text\": {\"text\": \"§6**gold**\"}},"
                + " {\"type\": \"button\", \"id\": \"b\", \"label\": \"*go*\", \"tooltip\": \"__tip__\"},"
                + " {\"type\": \"text\", \"id\": \"off\", \"markdown\": false, \"text\": \"**raw**\"}]";
        try {
            ScreenDef plain = ScreenDef.parse("{\"id\": \"s\", " + body + "}");
            ScreenDef rich = ScreenDef.parse("{\"id\": \"s\", \"markdown\": true, \"title\": \"**T**\", " + body + "}");
            String plainText = plain.root().elements().iterator().next().json().get("text").toString();
            if (!plainText.equals("\"**plain** stays\"")) {
                h.fail("a screen without markdown changed its text: " + plainText);
                return;
            }
            JsonObject sent = rich.json();
            // the client reads what the server sent with the same reader: the same definition comes out
            ScreenDef again = ScreenDef.parse(JsonParser.parseString(sent.toString()).getAsJsonObject());
            if (!again.json().equals(sent)) {
                h.fail("the client's reading differs from the server's:\n" + sent + "\n" + again.json());
                return;
            }
            Component title = Component.Serializer.fromJson(sent.get("title"));
            Component gold = Component.Serializer.fromJson(rich.root().element("t").json().get("text"));
            Component label = Component.Serializer.fromJson(rich.root().element("b").json().get("label"));
            Component tip = Component.Serializer.fromJson(rich.root().element("b").json().get("tooltip"));
            String off = rich.root().element("off").json().get("text").toString();
            List<String> p = new ArrayList<>();
            expect(h, p, "title", runs(title), List.of("T|B"));
            expect(h, p, "game start's text", runs(gold), List.of("gold|B gold"));
            expect(h, p, "label", runs(label), List.of("go|I"));
            expect(h, p, "tooltip", runs(tip), List.of("tip|U"));
            if (!off.equals("\"**raw**\"")) p.add("an element with markdown false changed: " + off);
            if (!p.isEmpty()) h.fail(String.join("; ", p));
            else h.succeed();
        } catch (ScreenDef.Invalid e) {
            h.fail("not read: " + e.getMessage());
        }
    }

    @GameTest(template = "weather_floor", batch = "camafy_screen_text")
    public static void picturesTakeHttpsLinksOnly(GameTestHelper h) {
        List<String> p = new ArrayList<>();
        if (!ScreenDef.imageLink("https://example.com/a.png")) p.add("https refused");
        if (ScreenDef.imageLink("http://example.com/a.png")) p.add("http taken");
        if (ScreenDef.imageLink("https://example.com/a b.png")) p.add("a space taken");
        if (ScreenDef.imageLink("file:///C:/a.png")) p.add("a file taken");
        if (ScreenDef.imageLink("https://" + "x".repeat(520))) p.add("an overlong link taken");
        try {
            ScreenDef d = ScreenDef.parse("{\"id\": \"s\", \"body\": [{\"type\": \"image\", \"id\": \"i\", \"url\": \"https://example.com/a.png\"},"
                    + " {\"type\": \"button\", \"id\": \"b\", \"label\": \"Go\", \"icon\": {\"url\": \"https://example.com/b.png\", \"fit\": \"cover\"}},"
                    + " {\"type\": \"button\", \"id\": \"t\", \"label\": \"Go\", \"icon\": {\"texture\": \"minecraft:textures/item/emerald.png\"}}]}");
            JsonObject img = d.root().element("i").json();
            if (img.get("width").getAsInt() != 32 || img.get("height").getAsInt() != 32) p.add("a link picture without a size is not 32 by 32: " + img);
            if (!"contain".equals(img.get("fit").getAsString())) p.add("the default fit is not contain: " + img);
            if (!"cover".equals(d.root().element("b").json().getAsJsonObject("icon").get("fit").getAsString())) p.add("the icon's fit was lost");
        } catch (ScreenDef.Invalid e) {
            p.add("pictures not read: " + e.getMessage());
        }
        try {
            ScreenDef.parse("{\"id\": \"s\", \"body\": [{\"type\": \"image\", \"url\": \"http://example.com/a.png\"}]}");
            p.add("an http picture was taken");
        } catch (ScreenDef.Invalid expected) {
            // refused, as it should be
        }
        if (!p.isEmpty()) h.fail(String.join("; ", p));
        else h.succeed();
    }
}
