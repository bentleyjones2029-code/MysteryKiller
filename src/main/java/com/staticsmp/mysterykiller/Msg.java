package com.staticsmp.mysterykiller;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.entity.Player;

final class Msg {
    private Msg() {}

    static Component gold(String s) { return Component.text(s, NamedTextColor.GOLD); }
    static Component purple(String s) { return Component.text(s, NamedTextColor.DARK_PURPLE); }

    static Component item(String s) { return gold(s).decoration(TextDecoration.ITALIC, false); }

    static Component prefixed(String s) {
        return purple("[Mystery Killer] ").decorate(TextDecoration.BOLD)
                .append(gold(s).decoration(TextDecoration.BOLD, false));
    }

    static void send(Player p, String s) { p.sendMessage(prefixed(s)); }

    /** Sound by key, so it works across server versions. */
    static void sound(Player p, String key, float pitch) {
        p.playSound(Sound.sound(Key.key(key), Sound.Source.MASTER, 1f, pitch), Sound.Emitter.self());
    }
}
