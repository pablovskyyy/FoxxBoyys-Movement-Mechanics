package net.foxxboyy.movementmechanics;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** What is on the emote wheel, and playing and cancelling your own emote. */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public final class Emotes {
    static final int MAX = 12;

    /** A wheel spot. The animation is null when its file can't be loaded. */
    record Slot(String choice, FbaniAnimation animation) {}

    static final List<Slot> SLOTS = new ArrayList<>();

    private Emotes() {}

    private static Path file() {
        return AnimationEditorScreen.saveFolder().resolve("emotewheel.txt");
    }

    static void load() {
        SLOTS.clear();
        if (!Files.exists(file())) {
            return;
        }
        try {
            for (String line : Files.readAllLines(file(), StandardCharsets.UTF_8)) {
                String choice = line.strip();
                if (SLOTS.size() < MAX && FbaniChoices.valid(choice)) {
                    FbaniAnimation animation = FbaniChoices.load(choice);
                    if (!onWheel(choice, animation)) {
                        SLOTS.add(new Slot(choice, animation));
                    }
                }
            }
        } catch (IOException e) {
            FoxxBoyysMovementMechanics.LOGGER.error("Could not read the emote wheel", e);
        }
    }

    /** The same file, or the same movement under another name, such as a saved copy of an import. */
    private static boolean onWheel(String choice, FbaniAnimation animation) {
        String movement = animation == null ? null : animation.write();
        for (Slot slot : SLOTS) {
            if (slot.choice().equalsIgnoreCase(choice)
                    || movement != null && slot.animation() != null && movement.equals(slot.animation().write())) {
                return true;
            }
        }
        return false;
    }

    static boolean has(FbaniAnimation animation) {
        return onWheel("", animation);
    }

    /** Returns why it couldn't be added, or null. */
    static String add(String choice) {
        FbaniAnimation animation = FbaniChoices.load(choice);
        if (animation == null) {
            return "Can't use that animation, see the log";
        }
        if (onWheel(choice, animation)) {
            return "That animation is already on the wheel";
        }
        if (SLOTS.size() < MAX) {
            SLOTS.add(new Slot(choice, animation));
        }
        return save();
    }

    static String remove(int index) {
        SLOTS.remove(index);
        return save();
    }

    private static String save() {
        try {
            Files.createDirectories(file().getParent());
            Files.write(file(), SLOTS.stream().map(Slot::choice).toList(), StandardCharsets.UTF_8);
            return null;
        } catch (IOException e) {
            return "Could not save the emote wheel";
        }
    }

    /** Standing still on the ground with nothing else animating. */
    static boolean canEmote(Player player) {
        return canEmote(player, false);
    }

    /** With moving true, walking, sprinting and jumping are allowed. */
    static boolean canEmote(Player player, boolean moving) {
        // Slime keeps a standing player hopping very slightly, which still counts as standing
        boolean onSlime = Math.abs(player.getY() - player.yo) < 0.1
                && player.level().getBlockState(net.minecraft.core.BlockPos.containing(
                        player.getX(), player.getY() - 0.2, player.getZ()))
                .is(net.minecraft.world.level.block.Blocks.SLIME_BLOCK);
        boolean standing = player.isAlive() && player.getPose() == Pose.STANDING
                && !player.isPassenger() && !player.isInWater() && !player.getAbilities().flying
                && (moving || (player.onGround() || onSlime) && !player.isSprinting()
                && Math.abs(player.getX() - player.xo) < 0.01 && Math.abs(player.getZ() - player.zo) < 0.01);
        if (!standing || player.isUsingItem() || player.swinging || GunCompat.holdingGun(player)) {
            return false;
        }
        for (LimbAnimations.Animation limb : LimbAnimations.active(player).values()) {
            if (limb.progress(player.tickCount) >= 0.0F) {
                return false;
            }
        }
        float busy = Math.max(SlideAnimation.blend(player), SlideAnimation.proneBlend(player));
        busy = Math.max(busy, Math.max(SlideAnimation.wallBlend(player), SlideAnimation.swingBlend(player)));
        busy = Math.max(busy, Math.max(SlideAnimation.diveBlend(player), SlideAnimation.rollTuck(player)));
        busy = Math.max(busy, SlideAnimation.flipTuck(player));
        if (!moving && !onSlime) {
            busy = Math.max(busy, Math.max(SlideAnimation.jumpBlend(player), SlideAnimation.fallBlend(player)));
            busy = Math.max(busy, SlideAnimation.landBlend(player));
        }
        return busy < 0.05F && !SlideAnimation.isSliding(player) && !SlideAnimation.isFlopping(player)
                && MovementPackets.CoverPacket.of(player) == null
                && MovementPackets.VaultPacket.of(player) == null
                && GrappleClient.ropeEnd(player, 1.0F) == null;
    }

    static void refuse() {
        Minecraft.getInstance().player.displayClientMessage(
                Component.literal("You can only emote while standing still"), true);
    }

    static void play(FbaniAnimation animation) {
        Player player = Minecraft.getInstance().player;
        if (!canEmote(player, animation.canMove)) {
            refuse();
            return;
        }
        EmotePacket.set(player.getUUID(), animation);
        PacketDistributor.sendToServer(new EmotePacket(player.getUUID(), animation.write()));
    }

    private static void stop(Player player) {
        EmotePacket.set(player.getUUID(), null);
        PacketDistributor.sendToServer(new EmotePacket(player.getUUID(), ""));
    }

    /** Blocks per tick while moving with a walkable emote. */
    private static final double EMOTE_SPEED = 0.08;

    private static boolean walkingEmote(Player player) {
        EmotePacket.Playing playing = player == null ? null : EmotePacket.playing(player.getUUID());
        return playing != null && playing.animation.canMove;
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public static void onInput(MovementInputUpdateEvent event) {
        if (walkingEmote(event.getEntity())) {
            event.getInput().forwardImpulse *= 0.3F;
            event.getInput().leftImpulse *= 0.3F;
            event.getEntity().setSprinting(false);
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        EmotePacket.Playing playing = EmotePacket.playing(mc.player.getUUID());
        if (playing != null && !canEmote(mc.player, playing.animation.canMove)) {
            stop(mc.player);
        }
        // The movement modes have their own physics, so the speed is capped as well
        if (walkingEmote(mc.player)) {
            net.minecraft.world.phys.Vec3 d = mc.player.getDeltaMovement();
            double speed = d.horizontalDistance();
            if (speed > EMOTE_SPEED) {
                mc.player.setDeltaMovement(d.x * EMOTE_SPEED / speed, d.y, d.z * EMOTE_SPEED / speed);
            }
        }
        while (Keys.EMOTE.consumeClick()) {
            if (mc.screen != null) {
                continue;
            }
            if (canEmote(mc.player, true)) {
                load();
                mc.setScreen(new EmoteWheelScreen());
            } else {
                refuse();
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        EmotePacket.clearClient();
    }
}
