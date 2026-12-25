package net.foxxboyy.movementmechanics;

import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;

import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/** Up to twelve players doing whatever they like behind the main menu, using its buttons as walls. */
final class MenuStunts {
    private record Look(Supplier<PlayerSkin> skin, Supplier<FbaniAnimation[]> animations) {}

    private final int count;
    private final Random random = new Random();
    private final List<Look> looks;
    private final List<MenuPlayer> players = new ArrayList<>();
    private long last = Util.getMillis();

    private static final class Speck {
        float x, y, vx, vy, life;
        int color;
    }

    private final List<Speck> specks = new ArrayList<>();

    MenuStunts(int count) {
        this.count = count;
        this.looks = looks(count);
    }

    int count() {
        return count;
    }

    /**
     * With others on the server: random ones of them, then yourself if there aren't enough. Alone: yourself
     * and then different default skins.
     */
    private static List<Look> looks(int count) {
        Minecraft mc = Minecraft.getInstance();
        UUID self = mc.player != null ? mc.player.getUUID() : mc.getGameProfile().getId();
        List<Look> looks = new ArrayList<>();
        Set<ResourceLocation> used = new HashSet<>();
        ClientPacketListener connection = mc.getConnection();
        if (connection != null) {
            List<PlayerInfo> others = new ArrayList<>(connection.getOnlinePlayers());
            others.removeIf(info -> info.getProfile().getId().equals(self));
            Collections.shuffle(others);
            for (PlayerInfo info : others) {
                if (!used.add(info.getSkin().texture())) {
                    continue;
                }
                UUID id = info.getProfile().getId();
                looks.add(new Look(info::getSkin, () -> FbaniPacket.remote(id)));
            }
        }
        if (used.add(mc.getSkinManager().getInsecureSkin(mc.getGameProfile()).texture())) {
            looks.add(new Look(() -> mc.getSkinManager().getInsecureSkin(mc.getGameProfile()), FbaniChoices::own));
        }
        while (looks.size() < count) {
            PlayerSkin skin = DefaultPlayerSkin.get(UUID.randomUUID());
            if (used.add(skin.texture())) {
                looks.add(new Look(() -> skin, () -> null));
            }
        }
        return looks.subList(0, count);
    }

    /** A shower of particles from a clicked spot. */
    void burst(float x, float y) {
        if (ClientConfig.MENU_PARTICLES.get()) {
            for (int i = 0; i < 16; i++) {
                speck(x, y, (random.nextFloat() - 0.5F) * 160, (random.nextFloat() - 0.6F) * 120, color(0xFFE080));
            }
        }
    }

    /** The given color, or a moving rainbow one in rainbow mode. */
    private int color(int normal) {
        if (!ClientConfig.MENU_RAINBOW.get()) {
            return normal;
        }
        float hue = (Util.getMillis() % 2000) / 2000.0F + random.nextFloat() * 0.3F;
        return Mth.hsvToRgb(hue % 1.0F, 0.9F, 1.0F) & 0xFFFFFF;
    }

    /** Jagged sparks crackling around a sliding player. */
    private void lightning(GuiGraphics graphics, float x, float y, float block) {
        for (int bolt = 0; bolt < 2; bolt++) {
            float fromX = x + (random.nextFloat() - 0.5F) * block;
            float fromY = y - random.nextFloat() * block * 0.4F;
            int color = 0xFF000000 | color(0x80D0FF);
            for (int i = 0; i < 3; i++) {
                float toX = fromX + (random.nextFloat() - 0.5F) * block;
                float toY = Math.min(y, fromY + (random.nextFloat() - 0.6F) * block * 0.7F);
                rope(graphics, fromX, fromY, toX, toY, color);
                fromX = toX;
                fromY = toY;
            }
        }
    }

    void draw(GuiGraphics graphics, int width, int height) {
        float scale = height * 0.13F / 2;
        float block = scale * MenuPlayer.UNITS;
        float floor = height - 2;
        float buttonWidth = Math.max(120, (int) (width * 0.43));
        float left = (width - buttonWidth) / 2;
        MenuActor.Stage stage = new MenuActor.Stage(width / block, floor / block,
                left / block, (left + buttonWidth) / block,
                (floor - height * 0.73F) / block, (floor - height * 0.307F) / block,
                ledges(width, height, floor, block, left, buttonWidth));

        while (players.size() < looks.size()) {
            Look look = looks.get(players.size());
            players.add(new MenuPlayer(new MenuActor(new Random(random.nextLong()), stage),
                    look.skin(), look.animations()));
        }
        List<MenuActor> actors = players.stream().map(p -> p.actor).toList();
        actors.forEach(a -> a.others = actors);

        long now = Util.getMillis();
        float passed = Math.min(0.1F, (now - last) / 1000.0F);
        last = now;

        for (MenuPlayer player : players) {
            if (passed > 0.0F) {
                player.update(passed, stage);
            }
            MenuActor actor = player.actor;
            float x = actor.x * block;
            float y = floor - actor.y * block;
            react(actor, x, y, block);
            if (actor.mode == MenuActor.Mode.ROPE) {
                rope(graphics, x, y - 1.4F * block, actor.anchorX * block, floor - actor.anchorY * block,
                        0xFF000000 | color(0xE0E0E0));
            }
            if (actor.tied != null) {
                rope(graphics, x, y - 1.4F * block, actor.tied.x * block, floor - (actor.tied.y + 1.0F) * block,
                        0xFF000000 | color(0xE0E0E0));
            }
            if (actor.ropeTime > 0.0F) {
                rope(graphics, x, y - 1.4F * block, actor.ropeX * block, floor - actor.ropeY * block,
                        0xFF000000 | color(0xE0E0E0));
            }
            player.draw(graphics, x, y, scale);
            if (actor.mode == MenuActor.Mode.SLIDE && ClientConfig.MENU_RAINBOW.get()
                    && ClientConfig.MENU_PARTICLES.get()) {
                lightning(graphics, x, y, block);
            }
        }
        drawSpecks(graphics, passed);
    }

    private void react(MenuActor actor, float x, float y, float block) {
        int events = actor.events;
        actor.events = 0;
        if (ClientConfig.MENU_SOUNDS.get()) {
            if ((events & MenuActor.JUMPED) != 0) {
                sound(SoundEvents.WOOL_PLACE, 1.3F);
            }
            if ((events & MenuActor.LANDED) != 0) {
                sound(SoundEvents.WOOL_FALL, 1.0F);
            }
            if ((events & MenuActor.ROPED) != 0) {
                sound(SoundEvents.FISHING_BOBBER_THROW, 1.2F);
            }
            if ((events & MenuActor.GRABBED) != 0) {
                sound(SoundEvents.LADDER_STEP, 1.0F);
            }
        }
        if (!ClientConfig.MENU_PARTICLES.get()) {
            return;
        }
        if ((events & (MenuActor.JUMPED | MenuActor.LANDED | MenuActor.GRABBED)) != 0) {
            for (int i = 0; i < 6; i++) {
                speck(x, y, (random.nextFloat() - 0.5F) * 3 * block, -random.nextFloat() * block, color(0xC0C0C0));
            }
        }
        if (actor.mode == MenuActor.Mode.SLIDE && random.nextInt(3) == 0) {
            speck(x, y, -actor.vx * 0.2F * block, -random.nextFloat() * block, color(0xA0A0A0));
        }
        if ((events & MenuActor.ROPED) != 0 && actor.ropeTime > 0) {
            for (int i = 0; i < 6; i++) {
                speck(actor.ropeX * block, (float) Minecraft.getInstance().getWindow().getGuiScaledHeight() - 2
                        - actor.ropeY * block, (random.nextFloat() - 0.5F) * 3 * block,
                        (random.nextFloat() - 0.5F) * 3 * block, color(0xFFE080));
            }
        }
    }

    private static void sound(SoundEvent sound, float pitch) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, 0.25F));
    }

    private void speck(float x, float y, float vx, float vy, int color) {
        Speck speck = new Speck();
        speck.x = x;
        speck.y = y;
        speck.vx = vx;
        speck.vy = vy;
        speck.life = 0.5F;
        speck.color = color;
        specks.add(speck);
    }

    private void drawSpecks(GuiGraphics graphics, float passed) {
        if (!ClientConfig.MENU_PARTICLES.get()) {
            specks.clear();
        }
        specks.removeIf(speck -> (speck.life -= passed) <= 0);
        for (Speck speck : specks) {
            speck.x += speck.vx * passed;
            speck.y += speck.vy * passed;
            int alpha = Math.max(16, (int) (speck.life * 2 * 255));
            graphics.fill((int) speck.x, (int) speck.y, (int) speck.x + 2, (int) speck.y + 2,
                    alpha << 24 | speck.color);
        }
    }

    /** The tops of the main menu buttons, lowest first. Matches MovementSettingsScreen. */
    private static List<MenuActor.Ledge> ledges(int width, int height, float floor, float block,
            float left, float buttonWidth) {
        float done = Math.max(70, (int) (width * 0.22));
        List<MenuActor.Ledge> ledges = new ArrayList<>();
        ledges.add(new MenuActor.Ledge((width - done) / 2 / block, (width + done) / 2 / block,
                (floor - (int) (height * 0.75)) / block));
        for (int i = 2; i >= 0; i--) {
            ledges.add(new MenuActor.Ledge(left / block, (left + buttonWidth) / block,
                    (floor - (int) (height * (0.307 + i * 0.145))) / block));
        }
        return ledges;
    }

    private static void rope(GuiGraphics graphics, float x, float y, float toX, float toY, int color) {
        float dx = toX - x;
        float dy = toY - y;
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0);
        graphics.pose().mulPose(Axis.ZP.rotation((float) Math.atan2(dy, dx)));
        graphics.fill(0, 0, (int) Math.sqrt(dx * dx + dy * dy), 1, color);
        graphics.pose().popPose();
    }
}
