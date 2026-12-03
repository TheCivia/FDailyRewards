package com.fretka46.fDailyRewards.Utils;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Hover zpráv v rámečku z resource packu (SPEC-chat-zpravy, majitel 2026-11-03).
 * Klient kreslí show_text hover vždy vanilla, proto se text hoveru přesune do itemu (nosiče)
 * s tooltip_style minecraft:thecivia/menu: první řádek = název, zbytek = lore. Ostatní hovery (show_item,
 * show_entity) zůstávají. Stejný soubor je ve všech vlastních pluginech, zdroj
 * TheCivia-navrhy/skripty/MenuHover.java.txt.
 */
public final class MenuHover {

    public static final Key STYL = Key.key("minecraft", "thecivia/menu");
    private static final TextColor KOSTENA = TextColor.color(0xF4EBDD);
    /** dědí se barva, stín, dekorace a font, ne kliky ani hovery */
    private static final Set<Style.Merge> DEDI = EnumSet.complementOf(EnumSet.of(Style.Merge.EVENTS, Style.Merge.INSERTION));

    private MenuHover() {}

    /** Projde zprávu a každý show_text hover nahradí itemem se stylem menu. */
    public static Component apply(Component c) {
        if (org.bukkit.Bukkit.getServer() == null) return c; // test bez serveru, ItemStack by nešel vytvořit
        HoverEvent<?> h = c.hoverEvent();
        if (h != null && h.action() == HoverEvent.Action.SHOW_TEXT) {
            c = c.hoverEvent(item((Component) h.value()));
        }
        List<Component> children = c.children();
        if (children.isEmpty()) return c;
        List<Component> out = new ArrayList<>(children.size());
        boolean zmena = false;
        for (Component ch : children) {
            Component n = apply(ch);
            zmena |= n != ch;
            out.add(n);
        }
        return zmena ? c.children(out) : c;
    }

    /** Hover v rámečku menu z hotového textu (řádky oddělené \n nebo &lt;newline&gt;). */
    public static HoverEvent<?> item(Component text) {
        List<Component> radky = lines(text);
        ItemStack nosic = ItemStack.of(Material.PAPER);
        nosic.setData(DataComponentTypes.CUSTOM_NAME, zaklad(radky.get(0)));
        List<Component> lore = new ArrayList<>(radky.size());
        for (int i = 1; i < radky.size(); i++) lore.add(zaklad(radky.get(i)));
        nosic.setData(DataComponentTypes.LORE, ItemLore.lore(lore));
        nosic.setData(DataComponentTypes.TOOLTIP_STYLE, STYL);
        return nosic.asHoverEvent();
    }

    private static Component zaklad(Component c) {
        return c.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE).colorIfAbsent(KOSTENA);
    }

    /** Rozdělí komponentu na řádky; každý kus si nese zděděný styl rodičů. */
    static List<Component> lines(Component root) {
        List<Component> out = new ArrayList<>();
        List<Component> cur = new ArrayList<>();
        walk(root, Style.empty(), out, cur);
        out.add(join(cur));
        return out;
    }

    private static void walk(Component c, Style rodic, List<Component> out, List<Component> cur) {
        Style st = c.style().merge(rodic, Style.Merge.Strategy.IF_ABSENT_ON_TARGET, DEDI);
        if (c instanceof TextComponent t) {
            String s = t.content();
            int i;
            while ((i = s.indexOf('\n')) >= 0) {
                if (i > 0) cur.add(Component.text(s.substring(0, i), st));
                out.add(join(cur));
                cur.clear();
                s = s.substring(i + 1);
            }
            if (!s.isEmpty()) cur.add(Component.text(s, st));
        } else {
            cur.add(c.children(List.of()).style(st));
        }
        for (Component ch : c.children()) walk(ch, st, out, cur);
    }

    private static Component join(List<Component> kusy) {
        return kusy.isEmpty() ? Component.empty() : Component.textOfChildren(kusy.toArray(new ComponentLike[0]));
    }
}
