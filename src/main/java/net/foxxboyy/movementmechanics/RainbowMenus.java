package net.foxxboyy.movementmechanics;

import java.util.ArrayList;
import java.util.List;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;
import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.PlainTextButton;

/** Rainbow buttons, and a rain of sparkles and particles in menus. Both go under text. */
public final class RainbowMenus {
    private static final int MAX = 120;
    private static final int BAND = 16;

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
        // A few smooth bands, all sent to the GPU at once: a fill per pixel column is a draw call each
        VertexConsumer buffer = graphics.bufferSource().getBuffer(RenderType.gui());
        Matrix4f pose = graphics.pose().last().pose();
        int top = w.getY();
        int bottom = w.getY() + w.getHeight();
        int end = w.getX() + w.getWidth();
        for (int x = w.getX(); x < end; x += BAND) {
            int next = Math.min(end, x + BAND);
            int from = Rainbow.hue(x / 200.0F);
            int to = Rainbow.hue(next / 200.0F);
            band(buffer, pose, x, next, top, bottom, 0x50000000 | from, 0x50000000 | to);
            band(buffer, pose, x, next, top, top + 1, 0xFF000000 | from, 0xFF000000 | to);
            band(buffer, pose, x, next, bottom - 1, bottom, 0xFF000000 | from, 0xFF000000 | to);
        }
        graphics.flush();
    }

    private static void band(VertexConsumer buffer, Matrix4f pose, int left, int right, int top, int bottom,
                             int from, int to) {
        buffer.addVertex(pose, left, top, 0).setColor(from);
        buffer.addVertex(pose, left, bottom, 0).setColor(from);
        buffer.addVertex(pose, right, bottom, 0).setColor(to);
        buffer.addVertex(pose, right, top, 0).setColor(to);
    }

    /** Centered text, a different hue per letter in rainbow mode. */
    public static void splash(GuiGraphics graphics, Font font, String text, int x, int y, int color) {
        if (!Rainbow.on()) {
            graphics.drawCenteredString(font, text, x, y, color);
            return;
        }
        graphics.drawManaged(() -> letters(graphics, font, text, x, y, color));
    }

    private static void letters(GuiGraphics graphics, Font font, String text, int x, int y, int color) {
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
        graphics.drawManaged(() -> drawDrops(graphics, now));
    }

    private static void drawDrops(GuiGraphics graphics, long now) {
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
