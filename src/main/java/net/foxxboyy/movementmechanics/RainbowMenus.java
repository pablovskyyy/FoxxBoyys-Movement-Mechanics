package net.foxxboyy.movementmechanics;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.PlainTextButton;

/** Rainbow buttons, and a rain of sparkles and particles in menus. Both go under text. */
public final class RainbowMenus {
    private static final int MAX = 120;

    private static final class Drop {
        float x, y, speed, hue;
        boolean sparkle;
    }

    private static final List<Drop> DROPS = new ArrayList<>();
    private static long last;

    private RainbowMenus() {}

    /** Call after a button's background and before whatever goes on it. */
    public static void paint(GuiGraphics graphics, AbstractWidget w) {
        // Plain text links, like the copyright line, aren't really buttons
        if (!Rainbow.on() || w instanceof PlainTextButton) {
            return;
        }
        for (int i = 0; i < w.getWidth(); i++) {
            int x = w.getX() + i;
            int rgb = Rainbow.hue(x / 200.0F);
            graphics.fill(x, w.getY(), x + 1, w.getY() + w.getHeight(), 0x50000000 | rgb);
            graphics.fill(x, w.getY(), x + 1, w.getY() + 1, 0xFF000000 | rgb);
            graphics.fill(x, w.getY() + w.getHeight() - 1, x + 1, w.getY() + w.getHeight(), 0xFF000000 | rgb);
        }
    }

    /** Centered text, a different hue per letter in rainbow mode. */
    public static void splash(GuiGraphics graphics, Font font, String text, int x, int y, int color) {
        if (!Rainbow.on()) {
            graphics.drawCenteredString(font, text, x, y, color);
            return;
        }
        int left = x - font.width(text) / 2;
        for (int i = 0; i < text.length();) {
            int size = Character.charCount(text.codePointAt(i));
            String letter = text.substring(i, i + size);
            graphics.drawString(font, letter, left, y, color & 0xFF000000 | Rainbow.hue(left / 100.0F));
            left += font.width(letter);
            i += size;
        }
    }

    public static void rain(GuiGraphics graphics, int width, int height) {
        if (!Rainbow.on()) {
            DROPS.clear();
            return;
        }
        long now = Util.getMillis();
        float passed = Math.min(0.1F, (now - last) / 1000.0F);
        last = now;
        if (DROPS.size() < MAX && Math.random() < passed * 60) {
            Drop drop = new Drop();
            drop.x = (float) Math.random() * width;
            drop.speed = 30 + (float) Math.random() * 70;
            drop.hue = (float) Math.random();
            drop.sparkle = Math.random() < 0.4;
            DROPS.add(drop);
        }
        DROPS.removeIf(d -> (d.y += d.speed * passed) > height);
        for (Drop d : DROPS) {
            int color = d.sparkle ? 0xFFFFFFFF : 0xFF000000 | Rainbow.hue(d.hue);
            int x = (int) d.x;
            int y = (int) d.y;
            if (d.sparkle) {
                int r = 1 + (int) (1.5 + 1.5 * Math.sin(now / 120.0 + d.hue * 20));
                graphics.fill(x - r, y, x + r + 1, y + 1, color);
                graphics.fill(x, y - r, x + 1, y + r + 1, color);
            } else {
                graphics.fill(x, y, x + 2, y + 2, color);
            }
        }
    }
}
