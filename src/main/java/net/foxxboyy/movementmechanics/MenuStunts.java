package net.foxxboyy.movementmechanics;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/** A player in your skin running a loop of stunts behind the main menu, using its buttons as walls. */
final class MenuStunts {
    private static final float RIGHT = -70.0F;
    private static final float LEFT = 70.0F;

    /** One move from a to b. Arc is how far it bulges upwards (negative: downwards). */
    private record Move(float seconds, float ax, float ay, float bx, float by, float arc,
                        FbaniAction action, float yaw, float roll, boolean rope) {}

    private final AnimationPreview player = new AnimationPreview();
    private final long start = Util.getMillis();

    private static Move move(float seconds, float ax, float ay, float bx, float by, float arc,
                             FbaniAction action, float yaw, float roll) {
        return new Move(seconds, ax, ay, bx, by, arc, action, yaw, roll, false);
    }

    void draw(GuiGraphics graphics, int width, int height) {
        float h = height * 0.17F;
        float buttonWidth = Math.max(120, (int) (width * 0.43));
        float left = (width - buttonWidth) / 2;
        float right = left + buttonWidth;
        float floor = height - h / 2 - 2;
        float top = height * 0.36F;
        float low = height * 0.70F;
        // Standing beside a wall, and running on it with the feet against it
        float nearL = left - h * 0.22F;
        float nearR = right + h * 0.22F;
        float onL = left - h / 2;
        float onR = right + h / 2;

        Move[] moves = {
                move(1.2F, -h, floor, left * 0.6F, floor, 0, FbaniAction.RUN, RIGHT, 0),
                // Slide
                move(1.1F, left * 0.6F, floor + h * 0.15F, right, floor + h * 0.15F, 0, FbaniAction.FALL, RIGHT, -60),
                move(0.6F, right, floor, onR, low, h * 0.8F, FbaniAction.JUMP, LEFT, 0),
                // Up the right side
                move(0.9F, onR, low, onR, top, 0, FbaniAction.RUN, LEFT, 90),
                move(0.7F, nearR, top, nearR, top + h * 0.1F, 0, FbaniAction.CLIMB, LEFT, 0),
                // Grapple across, dipping behind the buttons
                new Move(1.6F, nearR, top, nearL, low, -height * 0.18F, FbaniAction.FALL, LEFT, 25, true),
                move(0.6F, nearL, low, nearL, low + h * 0.1F, 0, FbaniAction.CLIMB, RIGHT, 0),
                // Up the left side
                move(0.9F, onL, low, onL, top, 0, FbaniAction.RUN, RIGHT, -90),
                move(1.0F, onL, top, left * 0.3F, floor, h * 1.2F, FbaniAction.FLIP, LEFT, 0),
                // Back across, behind the buttons
                move(1.8F, left * 0.3F, floor, width + h, floor, 0, FbaniAction.RUN, RIGHT, 0),
                new Move(2.0F, width + h, low, -h, top, -height * 0.25F, FbaniAction.FALL, LEFT, 20, true),
        };

        float total = 0;
        for (Move move : moves) {
            total += move.seconds;
        }
        float time = (Util.getMillis() - start) / 1000.0F % total;
        int index = 0;
        while (index < moves.length - 1 && time >= moves[index].seconds) {
            time -= moves[index++].seconds;
        }
        Move move = moves[index];
        float t = Math.min(1.0F, time / move.seconds);
        float x = move.ax + (move.bx - move.ax) * t;
        float y = move.ay + (move.by - move.ay) * t - move.arc * 4 * t * (1 - t);

        if (move.rope) {
            // Hooked to a point above the screen
            rope(graphics, x, y - h * 0.3F, (move.ax + move.bx) / 2, -height * 0.4F);
        }

        FbaniAnimation animation = FbaniDefaults.get(move.action);
        float ticks = move.action == FbaniAction.FLIP ? t * animation.lastTick()
                : move.action == FbaniAction.CLIMB ? 0.0F : time * 20.0F * animation.speed;
        player.drawMoving(graphics, animation, ticks, x, y, h / 2, move.yaw, move.roll);
        // So the buttons drawn next are always in front of him
        RenderSystem.clear(256, Minecraft.ON_OSX);
    }

    private static void rope(GuiGraphics graphics, float x, float y, float toX, float toY) {
        float dx = toX - x;
        float dy = toY - y;
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0);
        graphics.pose().mulPose(Axis.ZP.rotation((float) Math.atan2(dy, dx)));
        graphics.fill(0, 0, (int) Math.sqrt(dx * dx + dy * dy), 1, 0xFFE0E0E0);
        graphics.pose().popPose();
    }
}
