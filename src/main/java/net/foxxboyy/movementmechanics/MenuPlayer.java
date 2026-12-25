package net.foxxboyy.movementmechanics;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.function.Supplier;

/**
 * A MenuActor drawn with someone's skin. There is no world in a menu, so no player entity: this builds
 * the pose in the same order as HumanoidModelMixin, FbaniPlayback and SlideAnimation do for a real one.
 */
final class MenuPlayer {
    private static final float DEG = (float) (Math.PI / 180.0);
    /** Model units (16 pixels) in a block, for a player drawn at 0.9375 size. */
    static final float UNITS = 1.0F / 0.9375F;
    private static final float HIP = 0.7F;
    private static final float FADE_TICKS = 4.0F;
    private static final int ROPE_ARM = 2;

    final MenuActor actor;
    private final Supplier<PlayerSkin> skin;
    private final Supplier<FbaniAnimation[]> chosen;

    private PlayerSkin shown;
    private PlayerModel<LivingEntity> model;
    private ModelPart[] parts;

    private final float[] pose = new float[FbaniAnimation.POSE_SIZE];
    private final float[] starts = new float[FbaniAction.ALL.length];
    private final float[] seen = new float[FbaniAction.ALL.length];
    private final float[][] last = new float[6][7];
    private float[][] from;
    private int state = -1;
    private float changed;

    private float age;
    private float limbSwing;
    private float limbAmount;
    private double walked;
    private double ran;
    private float yaw;

    private FbaniAnimation wallLeft;
    private FbaniAnimation wallRight;

    MenuPlayer(MenuActor actor, Supplier<PlayerSkin> skin, Supplier<FbaniAnimation[]> chosen) {
        this.actor = actor;
        this.skin = skin;
        this.chosen = chosen;
        this.yaw = actor.facing > 0 ? -70.0F : 70.0F;
        java.util.Arrays.fill(seen, -1000.0F);
    }

    void update(float dt, MenuActor.Stage stage) {
        actor.update(dt, stage);
        float ticks = dt * 20.0F;
        age += ticks;
        float speed = Math.abs(actor.vx) / 20.0F;
        boolean onGround = actor.mode == MenuActor.Mode.GROUND;
        limbAmount += ((onGround ? Math.min(1.0F, speed * 4.0F) : 0.0F) - limbAmount)
                * (1.0F - (float) Math.pow(0.6, ticks));
        limbSwing += limbAmount * ticks;
        walked += ticks * Math.min(4.0F, speed / FbaniPlayback.WALK_SPEED);
        ran += ticks * Math.min(4.0F, speed / FbaniPlayback.RUN_SPEED);
        float facing = actor.facing > 0 ? -70.0F : 70.0F;
        // Turned a bit more to the front while standing
        if (actor.action == MenuActor.Action.IDLE) {
            facing *= 0.5F;
        }
        yaw += (facing - yaw) * (1.0F - (float) Math.exp(-15.0F * dt));
    }

    private void bake() {
        PlayerSkin now = skin.get();
        if (now.equals(shown)) {
            return;
        }
        shown = now;
        boolean slim = now.model() == PlayerSkin.Model.SLIM;
        model = new PlayerModel<>(Minecraft.getInstance().getEntityModels()
                .bakeLayer(slim ? ModelLayers.PLAYER_SLIM : ModelLayers.PLAYER), slim);
        model.young = false;
        parts = new ModelPart[]{model.head, model.body, model.rightArm, model.leftArm,
                model.rightLeg, model.leftLeg};
    }

    private void pose() {
        rest();
        builtIn();
        chosenPose();
        crossfade();
        model.hat.copyFrom(model.head);
        model.jacket.copyFrom(model.body);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightPants.copyFrom(model.rightLeg);
        model.leftPants.copyFrom(model.leftLeg);
    }

    /** What the game's own model does before any of the mod's poses. */
    private void rest() {
        for (int i = 0; i < parts.length; i++) {
            PartPose start = parts[i].getInitialPose();
            parts[i].x = start.x;
            parts[i].y = i == 2 || i == 3 ? 2.0F : start.y;
            parts[i].z = start.z;
            parts[i].xRot = 0.0F;
            parts[i].yRot = 0.0F;
            parts[i].zRot = 0.0F;
        }
        float swing = limbSwing * 0.6662F;
        model.rightArm.xRot = (float) Math.cos(swing + Math.PI) * limbAmount;
        model.leftArm.xRot = (float) Math.cos(swing) * limbAmount;
        model.rightLeg.xRot = (float) Math.cos(swing) * 1.4F * limbAmount;
        model.leftLeg.xRot = (float) Math.cos(swing + Math.PI) * 1.4F * limbAmount;
        float bob = (float) Math.cos(age * 0.09F) * 0.05F + 0.05F;
        float nod = (float) Math.sin(age * 0.067F) * 0.05F;
        model.rightArm.zRot += bob;
        model.leftArm.zRot -= bob;
        model.rightArm.xRot += nod;
        model.leftArm.xRot -= nod;

        if (actor.crouching) {
            model.body.xRot = 0.5F;
            model.rightArm.xRot += 0.4F;
            model.leftArm.xRot += 0.4F;
            model.rightLeg.z = 4.0F;
            model.leftLeg.z = 4.0F;
            model.rightLeg.y = 12.2F;
            model.leftLeg.y = 12.2F;
            model.head.y = 4.2F;
            model.body.y = 3.2F;
            model.rightArm.y = 5.2F;
            model.leftArm.y = 5.2F;
        }
    }

    /** How much of the body is free for moves on foot and in the air. */
    private float free() {
        if (actor.mode == MenuActor.Mode.ROPE) {
            return 0.0F;
        }
        return (1.0F - Math.min(1.0F, actor.slide)) * (1.0F - actor.wall) * (1.0F - actor.flipTuck())
                * (1.0F - MenuActor.smooth(actor.dive)) * (1.0F - actor.rollTuck()) * (1.0F - actor.swing)
                * (1.0F - actor.landBlend());
    }

    private void builtIn() {
        float slideWeight = Math.min(1.0F, actor.slide) * (1.0F - MenuActor.smooth(actor.dive))
                * (1.0F - actor.rollTuck());
        if (slideWeight > 0.001F) {
            play(BuiltInAnimations.SLIDE, age / 20.0F, slideWeight, false);
        }
        if (actor.swing > 0.0F) {
            swingPose(actor.swing);
        }
        if (actor.mode == MenuActor.Mode.ROPE) {
            aimAtRope();
        }
        boolean hooked = actor.mode == MenuActor.Mode.ROPE;
        float free = free();
        float ground = free * actor.run * (1.0F - actor.back) * Math.min(1.0F, limbAmount * 1.5F);
        if (ground > 0.001F) {
            BuiltInAnimations.Clip clip = actor.sprinting ? BuiltInAnimations.RUN : BuiltInAnimations.WALK;
            double pace = (actor.sprinting ? ran : walked) / 20.0;
            play(clip, (float) (pace % clip.length()), ground, hooked);
        }
        if (free * actor.jump > 0.001F) {
            play(BuiltInAnimations.JUMP, age / 20.0F, free * actor.jump, hooked);
        }
        if (free * actor.fall > 0.001F) {
            play(BuiltInAnimations.FALL, age / 20.0F, free * actor.fall, hooked);
        }
        float climb = actor.wall * actor.grab;
        if (climb > 0.001F) {
            play(BuiltInAnimations.CLIMB, 0.0F, climb, false);
        }
    }

    private void play(BuiltInAnimations.Clip clip, float seconds, float weight, boolean keepArms) {
        Quaternionf rotation = new Quaternionf();
        Vector3f move = new Vector3f();
        for (int i = 0; i < parts.length; i++) {
            boolean busy = keepArms && (i == 2 || i == 3);
            if (busy || !clip.sample(i, seconds, rotation, move)) {
                continue;
            }
            ModelPart part = parts[i];
            PartPose start = part.getInitialPose();
            part.x += (start.x + move.x - part.x) * weight;
            part.y += (start.y + move.y - part.y) * weight;
            part.z += (start.z + move.z - part.z) * weight;
            Vector3f angles = Angles.zyx(new Quaternionf().rotationZYX(part.zRot, part.yRot, part.xRot)
                    .slerp(rotation, weight), new Vector3f());
            part.xRot = angles.x;
            part.yRot = angles.y;
            part.zRot = angles.z;
        }
    }

    private void swingPose(float swing) {
        float back = Math.max(-1.1F, Math.min(1.1F, actor.swayForward * 1.4F));
        float kick = (float) Math.sin(age * 0.3F) * 0.06F;
        turn(model.leftArm, swing, back * 1.1F + 0.15F - kick, 0.0F, -0.7F);
        turn(model.rightLeg, swing, back + 0.08F + kick, 0.0F, 0.06F);
        turn(model.leftLeg, swing, back - 0.08F - kick, 0.0F, -0.06F);
    }

    private static void turn(ModelPart part, float weight, float x, float y, float z) {
        part.xRot += (x - part.xRot) * weight;
        part.yRot += (y - part.yRot) * weight;
        part.zRot += (z - part.zRot) * weight;
    }

    private void aimAtRope() {
        float ahead = (actor.anchorX - actor.x) * actor.facing;
        float above = actor.anchorY - actor.y - 1.4F;
        float length = Math.max(0.01F, (float) Math.hypot(ahead, above));
        ahead /= length;
        above /= length;
        float body = actor.bodyPitch();
        float z = -(ahead * (float) Math.cos(body) - above * (float) Math.sin(body));
        float y = -(ahead * (float) Math.sin(body) + above * (float) Math.cos(body));
        z = Math.min(z, 0.0F);
        model.rightArm.xRot = -(float) Math.acos(Math.max(-1.0F, Math.min(1.0F, y)));
        model.rightArm.yRot = (float) Math.atan2(0.0F, -z);
        model.rightArm.zRot = 0.0F;
    }

    private FbaniAnimation animation(FbaniAnimation[] own, FbaniAction action) {
        if (action == FbaniAction.WALL_RIGHT) {
            FbaniAnimation left = animation(own, FbaniAction.WALL_LEFT);
            if (left != wallLeft) {
                wallLeft = left;
                wallRight = left == null ? null : left.mirrored();
            }
            return wallRight;
        }
        FbaniAnimation picked = own == null ? null : own[action.ordinal()];
        return picked != null ? picked : FbaniDefaults.get(action);
    }

    private float weight(FbaniAction action) {
        boolean onGround = actor.mode == MenuActor.Mode.GROUND || actor.mode == MenuActor.Mode.SLIDE;
        float free = free();
        float upright = actor.crouching ? 0.0F : free;
        float moving = onGround ? Math.min(1.0F, limbAmount * 1.5F) : 0.0F;
        return switch (action) {
            case IDLE -> onGround ? upright * (1.0F - Math.min(1.0F, limbAmount * 4.0F)) : 0.0F;
            case SNEAK -> actor.crouching ? free : 0.0F;
            case SNEAK_WALK -> actor.crouching ? free * moving : 0.0F;
            case WALK -> actor.sprinting ? 0.0F : upright * moving * (1.0F - actor.back);
            case WALK_BACK -> upright * moving * actor.back;
            case RUN -> actor.sprinting ? upright * moving * (1.0F - actor.back) : 0.0F;
            case JUMP -> free * actor.jump;
            case FALL -> free * actor.fall;
            case SLIDE -> actor.slide;
            case WALL_LEFT -> actor.wallSide < 0 ? actor.wall * (1.0F - actor.grab) : 0.0F;
            case WALL_RIGHT -> actor.wallSide > 0 ? actor.wall * (1.0F - actor.grab) : 0.0F;
            case SWING -> actor.swing;
            case DIVE -> MenuActor.smooth(actor.dive);
            case ROLL -> actor.rollTuck();
            case FLIP -> actor.flipTuck();
            case LAND -> actor.landBlend();
            case CLIMB -> actor.wall * actor.grab;
            default -> 0.0F;
        };
    }

    private float time(FbaniAction action, FbaniAnimation animation) {
        int length = animation.lastTick();
        if (length == 0 || action == FbaniAction.CLIMB) {
            return 0.0F;
        }
        float speed = animation.speed;
        if (action == FbaniAction.ROLL) {
            return Math.min(length, Math.max(0.0F, actor.rollTime) * 10.0F * speed);
        }
        boolean onWall = action == FbaniAction.WALL_LEFT || action == FbaniAction.WALL_RIGHT;
        double ticks = action == FbaniAction.RUN || onWall ? ran * speed
                : action == FbaniAction.WALK || action == FbaniAction.WALK_BACK ? walked * speed
                : age * speed;
        if (action.loops && animation.loopStart() == 0) {
            return animation.looped(ticks);
        }
        // Counted from when the action began
        int i = action.ordinal();
        if (age - seen[i] > 3.0F) {
            starts[i] = (float) ticks;
        }
        seen[i] = age;
        double since = Math.max(0.0, ticks - starts[i]);
        return action.loops ? animation.looped(since) : (float) Math.min(length, since);
    }

    private void chosenPose() {
        FbaniAnimation[] own = chosen.get();
        for (FbaniAction action : FbaniAction.ALL) {
            float weight = weight(action);
            if (weight <= 0.001F) {
                continue;
            }
            FbaniAnimation animation = animation(own, action);
            if (animation == null) {
                continue;
            }
            weight = Math.min(1.0F, weight);
            int moved = animation.movedParts();
            animation.sample(time(action, animation), pose);
            for (int p = 0; p < parts.length; p++) {
                if ((moved & 1 << p) == 0) {
                    continue;
                }
                FbaniRig.place(parts[p], p, pose, 0.0F, 0.0F);
                FbaniRig.sway(p, pose, animation.sway,
                        sway(actor.swayForward), sway(actor.swayRight));
                boolean holdingRope = p == ROPE_ARM && actor.mode == MenuActor.Mode.ROPE;
                FbaniPlayback.blend(parts[p], weight, !holdingRope);
            }
        }
    }

    private static float sway(float blocksPerTick) {
        return Math.max(-2.0F, Math.min(2.0F, blocksPerTick / FbaniPlayback.RUN_SPEED));
    }

    /** A short blend from the last pose whenever what the player is doing changes. */
    private void crossfade() {
        int now = actor.mode.ordinal() | (actor.sprinting ? 1 << 3 : 0) | (actor.crouching ? 1 << 4 : 0)
                | (actor.back > 0.5F ? 1 << 5 : 0) | (limbAmount > 0.05F ? 1 << 6 : 0);
        if (now != state) {
            if (state >= 0) {
                from = new float[last.length][];
                for (int i = 0; i < last.length; i++) {
                    from[i] = last[i].clone();
                }
                changed = age;
            }
            state = now;
        }
        float t = (age - changed) / FADE_TICKS;
        if (t >= 1.0F) {
            from = null;
        }
        for (int i = 0; i < parts.length; i++) {
            ModelPart part = parts[i];
            if (from != null) {
                float f = MenuActor.smooth(MenuActor.clamp(t));
                float[] old = from[i];
                part.x = old[0] + (part.x - old[0]) * f;
                part.y = old[1] + (part.y - old[1]) * f;
                part.z = old[2] + (part.z - old[2]) * f;
                Vector3f angles = Angles.zyx(new Quaternionf(old[3], old[4], old[5], old[6])
                        .slerp(new Quaternionf().rotationZYX(part.zRot, part.yRot, part.xRot), f), new Vector3f());
                part.xRot = angles.x;
                part.yRot = angles.y;
                part.zRot = angles.z;
            }
            Quaternionf turn = new Quaternionf().rotationZYX(part.zRot, part.yRot, part.xRot);
            float[] out = last[i];
            out[0] = part.x;
            out[1] = part.y;
            out[2] = part.z;
            out[3] = turn.x;
            out[4] = turn.y;
            out[5] = turn.z;
            out[6] = turn.w;
        }
    }

    /** Draws with the feet at x, y. A block is scale * UNITS pixels. */
    void draw(GuiGraphics graphics, float x, float y, float scale) {
        bake();
        pose();
        graphics.flush();
        PoseStack stack = graphics.pose();
        stack.pushPose();
        stack.translate(x, y, 100.0F);
        stack.scale(scale, scale, -scale);
        stack.mulPose(Axis.YP.rotationDegrees(yaw));
        tip(stack);
        // The feet are 1.5 units below the model's origin
        stack.translate(0.0F, -1.5F, 0.0F);
        Lighting.setupForEntityInInventory();
        model.renderToBuffer(stack, graphics.bufferSource().getBuffer(RenderType.entityTranslucent(shown.texture())),
                0xF000F0, OverlayTexture.NO_OVERLAY);
        graphics.flush();
        Lighting.setupFor3DItems();
        stack.popPose();
        // So the next player, and the buttons, are drawn in front
        RenderSystem.clear(256, Minecraft.ON_OSX);
    }

    /**
     * The whole body's lean, as SlideAnimation applies it to a real player. Here the feet are at 0 and
     * up is negative, which also flips the direction of a sideways tilt.
     */
    private void tip(PoseStack stack) {
        FbaniAnimation[] own = chosen.get();
        FbaniAnimation slideChoice = own == null ? null : own[FbaniAction.SLIDE.ordinal()];
        boolean leans = slideChoice != null && !slideChoice.ownLean;
        float lean = leans ? 30.0F : 0.0F;
        float fullDrop = leans ? 0.55F : 0.0F;

        float legs = 0.9F * actor.landBlend();
        if (legs > 0.0F) {
            stack.translate(0.0F, HIP * (1.0F - (float) Math.cos(legs)) * UNITS, 0.0F);
        }
        float slide = actor.slide;
        boolean rolling = actor.rollTime >= 0.0F;
        float pitch = actor.bodyPitch();
        if (Math.abs(pitch) > 0.001F && slide <= 0.0F && !rolling) {
            around(stack, HIP, HIP, Axis.XP.rotation(pitch));
        }
        if (actor.wall > 0.0F && slide <= 0.0F && !rolling) {
            around(stack, HIP, HIP, Axis.ZP.rotationDegrees(
                    actor.wallSide * 25.0F * actor.wall * (1.0F - actor.grab)));
        }
        float dive = MenuActor.smooth(actor.dive);
        if (slide > 0.0F || actor.dive > 0.0F || rolling) {
            float angle = -lean * slide + (55.0F + lean * slide) * dive;
            float drop = fullDrop * slide * (1.0F - dive);
            float pivot = HIP;
            float height = HIP - drop;
            if (rolling) {
                float t = MenuActor.smooth(actor.rollTime);
                angle = actor.rollFrom + (360.0F - lean * slide - actor.rollFrom) * t;
                float tuck = actor.rollTuck();
                pivot = HIP + (1.0F - HIP) * tuck;
                height += (SlideAnimation.rollContact(angle) - height) * tuck;
            }
            around(stack, height, pivot, Axis.XP.rotationDegrees(angle));
        }
    }

    /** Turns around a point this high on the body, which ends up at the given height. */
    private static void around(PoseStack stack, float height, float pivot, Quaternionf turn) {
        stack.translate(0.0F, -height * UNITS, 0.0F);
        stack.mulPose(turn);
        stack.translate(0.0F, pivot * UNITS, 0.0F);
    }
}
