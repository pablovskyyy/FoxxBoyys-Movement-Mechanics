package net.foxxboyy.movementmechanics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Map;
import java.util.WeakHashMap;

public final class FbaniPlayback {
    private static final float DEG = (float) (Math.PI / 180.0);

    private static final class Clock {
        final float[] start = new float[FbaniAction.ALL.length];
        final float[] seen = new float[FbaniAction.ALL.length];

        Clock() {
            java.util.Arrays.fill(seen, -1000.0F);
        }
    }

    private static final Map<Player, Clock> CLOCKS = new WeakHashMap<>();

    private static final float[] POSE = new float[FbaniAnimation.POSE_SIZE];
    private static final float[] REST = new float[FbaniAnimation.POSE_SIZE];
    private static final Quaternionf FROM = new Quaternionf();
    private static final Quaternionf TO = new Quaternionf();
    private static final Vector3f EULER = new Vector3f();

    public static final float WALK_SPEED = 4.317F / 20.0F;
    public static final float RUN_SPEED = 5.612F / 20.0F;
    private static final float MAX_RATE = 4.0F;

    private static final Map<Player, double[]> GROUND = new WeakHashMap<>();

    private static final float MAX_SWAY = 2.0F;

    private static final Map<Player, float[]> SWAY = new WeakHashMap<>();

    private FbaniPlayback() {}

    private static float[] movement(Player player, float age) {
        float[] m = SWAY.computeIfAbsent(player, p -> new float[]{age, 0.0F, 0.0F});
        float passed = age - m[0];
        if (passed <= 0.0F) {
            return m;
        }
        m[0] = age;
        double x = player.getX() - player.xo;
        double z = player.getZ() - player.zo;
        double yaw = player.yBodyRot * DEG;
        double forward = (z * Math.cos(yaw) - x * Math.sin(yaw)) / RUN_SPEED;
        double right = (-x * Math.cos(yaw) - z * Math.sin(yaw)) / RUN_SPEED;
        float blend = 1.0F - (float) Math.pow(0.7, Math.min(passed, 20.0F));
        m[1] += (Math.max(-MAX_SWAY, Math.min(MAX_SWAY, (float) forward)) - m[1]) * blend;
        m[2] += (Math.max(-MAX_SWAY, Math.min(MAX_SWAY, (float) right)) - m[2]) * blend;
        return m;
    }

    public static double groundTicks(Player player, float age, boolean running) {
        double[] ground = GROUND.computeIfAbsent(player, p -> new double[]{age, 0.0, 0.0});
        double passed = age - ground[0];
        ground[0] = age;
        if (passed > 0.0 && passed < 5.0) {
            double x = player.getX() - player.xo;
            double z = player.getZ() - player.zo;
            double speed = Math.sqrt(x * x + z * z);
            ground[1] += passed * Math.min(MAX_RATE, speed / WALK_SPEED);
            ground[2] += passed * Math.min(MAX_RATE, speed / RUN_SPEED);
        }
        return ground[running ? 2 : 1];
    }

    private static FbaniAnimation[] chosen(Player player) {
        return player == Minecraft.getInstance().player
                ? FbaniChoices.own() : FbaniPacket.remote(player.getUUID());
    }

    public static boolean hasChosen(Player player, FbaniAction action) {
        FbaniAnimation[] chosen = chosen(player);
        return chosen != null && chosen[action.ordinal()] != null;
    }

    static boolean leansSlide(Player player) {
        FbaniAnimation[] chosen = chosen(player);
        FbaniAnimation slide = chosen == null ? null : chosen[FbaniAction.SLIDE.ordinal()];
        return slide != null && !slide.ownLean;
    }

    public static boolean apply(Player player, ModelPart[] parts, float limbSwing, float limbSwingAmount,
                                float age, float headYaw, float headPitch) {
        FbaniAnimation[] chosen = chosen(player);
        MovementPackets.CoverPacket cover = MovementPackets.CoverPacket.of(player);
        FbaniTool.reset(player);

        EmotePacket.Playing emote = EmotePacket.playing(player.getUUID());
        if (emote != null) {
            applyEmote(player, emote, parts, age);
            return true;
        }

        boolean shortWall = cover != null && !cover.peeking() && cover.kind() == MovementPackets.CoverPacket.LOW;
        FbaniAnimation held = HeldAnimations.find(player, chosen);
        if (chosen == null && !shortWall && held == null) {
            return false;
        }
        boolean flopping = SlideAnimation.isFlopping(player);

        float coverYaw = parts[0].yRot;
        boolean hooked = GrappleClient.ropeEnd(player, 1.0F) != null;
        boolean katana = SlideAnimation.holdingKatana(player);
        boolean armsBusy = player.isUsingItem() || player.swinging || katana;
        float free = -1.0F;
        boolean changed = false;

        for (int i = 0; i < FbaniAction.ALL.length; i++) {
            FbaniAction action = FbaniAction.ALL[i];
            if (action.isHold()) {
                continue;
            }
            FbaniAnimation animation = animation(chosen, action);
            if (animation == null) {
                continue;
            }
            if (flopping != (action == FbaniAction.DEATH)) {
                continue;
            }
            boolean attack = action == FbaniAction.AXE || action == FbaniAction.SLASH;
            boolean coverAction = action == FbaniAction.COVER_LOW_IDLE || action == FbaniAction.COVER_LOW_WALK
                    || action == FbaniAction.COVER_TALL_IDLE || action == FbaniAction.COVER_TALL_WALK;
            if (cover != null && !coverAction && !flopping) {
                continue;
            }
            if (free < 0.0F) {
                free = free(player, hooked);
            }

            float weight = weight(action, player, cover, free, limbSwingAmount, age);

            if (action == FbaniAction.COVER_TALL_IDLE && animation(chosen, FbaniAction.COVER_TALL_WALK) == null) {
                weight *= 1.0F - coverMoving(limbSwingAmount);
            }
            if (weight <= 0.001F) {
                continue;
            }
            weight = Math.min(1.0F, weight);

            animation.sample(time(action, animation, player, limbSwing, age), POSE);
            for (int p = 0; p < parts.length; p++) {
                boolean arm = p == 2 || p == 3;

                boolean keepAim = arm && !attack && action != FbaniAction.EAT && !flopping && (armsBusy
                        || hooked && p == (GrappleClient.ropeArm(player) == net.minecraft.world.entity.HumanoidArm.RIGHT ? 2 : 3));
                float lookX = 0.0F;
                float lookY = 0.0F;
                if (p == 0 && !flopping) {
                    lookX = headPitch * DEG;
                    lookY = cover != null ? coverYaw : headYaw * DEG;
                }
                FbaniRig.place(parts[p], p, POSE, lookX, lookY);
                float[] m = movement(player, age);
                FbaniRig.sway(p, POSE, animation.sway, m[1], m[2]);
                blend(parts[p], weight, !keepAim);
            }

            boolean toolBusy = !attack && action != FbaniAction.EAT && !flopping && (armsBusy || hooked);
            if (toolBusy) {
                FbaniTool.blend(player, REST, weight);
            } else {
                FbaniTool.blend(player, POSE, weight);
            }
            changed = true;
        }
        if (held != null && cover == null && !flopping) {
            changed |= applyHeld(player, held, parts, age, headYaw, headPitch, hooked);
        }
        return changed;
    }

    /** An emote takes the whole body, over anything chosen for an action or a held item. It loops. */
    private static void applyEmote(Player player, EmotePacket.Playing emote, ModelPart[] parts, float age) {
        if (emote.start < 0.0F || emote.start > age) {
            emote.start = age;
        }
        FbaniAnimation animation = emote.animation;
        int length = animation.lastTick();
        animation.sample(length == 0 ? 0.0F : (age - emote.start) * animation.speed % length, POSE);
        for (int p = 0; p < parts.length; p++) {
            FbaniRig.place(parts[p], p, POSE, 0.0F, 0.0F);
            blend(parts[p], 1.0F, true);
        }
        FbaniTool.blend(player, POSE, 1.0F);
    }

    private static final Map<FbaniAnimation, Integer> MOVED = new WeakHashMap<>();

    private static final float[] SWAY_AMOUNTS = new float[FbaniAnimation.PARTS.length];

    private static boolean applyHeld(Player player, FbaniAnimation animation, ModelPart[] parts,
                                     float age, float headYaw, float headPitch, boolean hooked) {
        float weight = holdWeight(player);
        int moved = MOVED.computeIfAbsent(animation, FbaniAnimation::movedParts);
        if (weight <= 0.001F || moved == 0) {
            return false;
        }
        int length = animation.lastTick();
        animation.sample(length == 0 ? 0.0F : age * animation.speed % length, POSE);
        System.arraycopy(animation.sway, 0, SWAY_AMOUNTS, 0, SWAY_AMOUNTS.length);
        boolean left = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT;

        boolean toolBusy = player.isUsingItem() || player.swinging || hooked
                || BuiltInAnimations.axeSwingTime(player, age) >= 0.0F;
        if ((moved & 1 << FbaniAnimation.TOOL) != 0 && !toolBusy) {
            FbaniTool.blend(player, POSE, weight);
        }
        if (left) {
            FbaniAnimation.mirror(POSE);
            for (int p = 0; p < parts.length; p++) {
                int other = FbaniAnimation.partner(p);
                if (other >= 0) {
                    SWAY_AMOUNTS[p] = animation.sway[other];
                }
            }

            moved = (moved & 0b000011) | ((moved & 0b010100) << 1) | ((moved & 0b101000) >> 1);
        }

        boolean armsBusy = player.isUsingItem() || player.swinging
                || BuiltInAnimations.axeSwingTime(player, age) >= 0.0F;
        boolean bodyMoved = (moved & 0b10) != 0;
        boolean changed = false;
        for (int p = 0; p < parts.length; p++) {
            boolean arm = p == 2 || p == 3;
            if ((moved & 1 << p) == 0 || arm && (armsBusy || hooked && p == (GrappleClient.ropeArm(player)
                    == net.minecraft.world.entity.HumanoidArm.LEFT ? 3 : 2))) {
                continue;
            }
            ModelPart part = parts[p];
            float x = part.x;
            float y = part.y;
            float z = part.z;
            FbaniRig.place(part, p, POSE, p == 0 ? headPitch * DEG : 0.0F, p == 0 ? headYaw * DEG : 0.0F);
            float[] m = movement(player, age);
            FbaniRig.sway(p, POSE, SWAY_AMOUNTS, m[1], m[2]);
            if (!bodyMoved) {
                int base = p * FbaniAnimation.CHANNELS;
                FbaniRig.POSITION.set(x - POSE[base + 3], y - POSE[base + 4], z - POSE[base + 5]);
            }
            blend(part, weight, true);
            changed = true;
        }
        return changed;
    }

    private static float holdWeight(Player player) {
        if (player.isFallFlying() || player.getPose() == Pose.SWIMMING || BuiltInAnimations.isClimbing(player)
                || SlideAnimation.proneBlend(player) > 0.0F) {
            return 0.0F;
        }
        return Math.max(0.0F, Math.min(1.0F, upright(player)));
    }

    private static FbaniAnimation animation(FbaniAnimation[] chosen, FbaniAction action) {
        FbaniAnimation picked = chosen == null ? null : chosen[action.ordinal()];
        return picked != null ? picked : FbaniDefaults.get(action);
    }

    private static float coverMoving(float limbSwingAmount) {
        return Math.min(1.0F, limbSwingAmount * 4.0F);
    }

    private static boolean hiding(MovementPackets.CoverPacket cover, int kind) {
        return cover != null && !cover.peeking() && cover.kind() == kind;
    }

    private static float free(Player player, boolean hooked) {
        if (hooked || player.isPassenger() || player.isFallFlying() || player.getAbilities().flying
                || player.isInWater() || BuiltInAnimations.isClimbing(player) || SlideAnimation.proneBlend(player) > 0.0F) {
            return 0.0F;
        }
        return upright(player) * (1.0F - SlideAnimation.landBlend(player));
    }

    private static float upright(Player player) {
        return (1.0F - Math.min(1.0F, SlideAnimation.blend(player)))
                * (1.0F - SlideAnimation.wallBlend(player)) * (1.0F - SlideAnimation.flipTuck(player))
                * (1.0F - SlideAnimation.diveBlend(player)) * (1.0F - SlideAnimation.rollTuck(player))
                * (1.0F - SlideAnimation.swingBlend(player));
    }

    private static float weight(FbaniAction action, Player player, MovementPackets.CoverPacket cover, float free,
                                float limbSwingAmount, float age) {
        float moving = player.onGround() ? Math.min(1.0F, limbSwingAmount * 1.5F) : 0.0F;
        float upright = player.isCrouching() ? 0.0F : free;
        return switch (action) {
            case IDLE -> player.onGround() ? upright * (1.0F - Math.min(1.0F, limbSwingAmount * 4.0F)) : 0.0F;
            case SNEAK -> player.isCrouching() ? free : 0.0F;
            case WALK -> player.isSprinting() ? 0.0F
                    : upright * moving * (1.0F - SlideAnimation.backBlend(player));
            case WALK_BACK -> upright * moving * SlideAnimation.backBlend(player);
            case RUN -> player.isSprinting()
                    ? upright * moving * (1.0F - SlideAnimation.backBlend(player)) : 0.0F;
            case JUMP -> free * SlideAnimation.jumpBlend(player);
            case FALL -> free * SlideAnimation.fallBlend(player);
            case SWIM -> player.isInWater() && player.getPose() == Pose.SWIMMING ? 1.0F : 0.0F;
            case CRAWL -> SlideAnimation.proneBlend(player) * (1.0F - SlideAnimation.foursBlend(player));
            case GAP_CRAWL -> SlideAnimation.proneBlend(player) * SlideAnimation.foursBlend(player);
            case SLIDE -> SlideAnimation.proneBlend(player) > 0.0F ? 0.0F : SlideAnimation.blend(player);
            case WALL_LEFT -> SlideAnimation.wallSide(player) < 0 ? SlideAnimation.wallBlend(player) : 0.0F;
            case WALL_RIGHT -> SlideAnimation.wallSide(player) > 0 ? SlideAnimation.wallBlend(player) : 0.0F;
            case SWING -> SlideAnimation.swingBlend(player);
            case DIVE -> SlideAnimation.diveBlend(player);
            case ROLL -> SlideAnimation.rollTuck(player);
            case FLIP -> SlideAnimation.flipTuck(player);
            case LAND -> SlideAnimation.landBlend(player);
            case CLIMB -> !hooked(player) && BuiltInAnimations.isClimbing(player) ? 1.0F : 0.0F;
            case EAT -> BuiltInAnimations.isEating(player) ? 1.0F : 0.0F;
            case COVER_LOW_IDLE -> hiding(cover, MovementPackets.CoverPacket.LOW) ? 1.0F : 0.0F;
            case COVER_LOW_WALK -> hiding(cover, MovementPackets.CoverPacket.LOW) ? coverMoving(limbSwingAmount) : 0.0F;
            case COVER_TALL_IDLE -> hiding(cover, MovementPackets.CoverPacket.TALL) ? 1.0F : 0.0F;
            case COVER_TALL_WALK -> hiding(cover, MovementPackets.CoverPacket.TALL) ? coverMoving(limbSwingAmount) : 0.0F;
            case AXE -> BuiltInAnimations.axeSwingTime(player, age) >= 0.0F ? 1.0F : 0.0F;
            case SLASH -> SlideAnimation.holdingKatana(player) ? slashWeight(attack(player, age)) : 0.0F;
            case DEATH -> SlideAnimation.flopLimp(player);

            case HOLD_SWORD, HOLD_PICKAXE, HOLD_AXE, HOLD_SHOVEL, HOLD_HOE, HOLD_KATANA -> 0.0F;
        };
    }

    private static boolean hooked(Player player) {
        return GrappleClient.ropeEnd(player, 1.0F) != null;
    }

    private static float attack(Player player, float age) {
        return player.getAttackAnim(age - player.tickCount);
    }

    private static float slashWeight(float t) {
        return t <= 0.0F ? 0.0F : Math.min(1.0F, Math.min(t * 6.0F, (1.0F - t) * 4.0F));
    }

    private static float time(FbaniAction action, FbaniAnimation animation, Player player,
                              float limbSwing, float age) {
        int length = animation.lastTick();
        if (length == 0) {
            return 0.0F;
        }
        float speed = animation.speed;

        if (action == FbaniAction.SLASH) {
            return attack(player, age) * length;
        }
        if (action == FbaniAction.AXE) {
            return BuiltInAnimations.axeSwingTime(player, age) / BuiltInAnimations.AXE_SWING.length() * length;
        }

        if (action == FbaniAction.CLIMB) {
            float climbed = BuiltInAnimations.climbSeconds(player, age) * 20.0F * speed;
            return ((climbed % length) + length) % length;
        }

        if (action == FbaniAction.CRAWL || action == FbaniAction.GAP_CRAWL) {
            return (limbSwing * 3.6F * speed) % length;
        }
        if (action == FbaniAction.WALK || action == FbaniAction.WALK_BACK || action == FbaniAction.RUN) {
            return (float) (groundTicks(player, age, action == FbaniAction.RUN) * speed % length);
        }

        if (action == FbaniAction.COVER_LOW_WALK || action == FbaniAction.COVER_TALL_WALK) {
            double ticks = groundTicks(player, age, false) * WALK_SPEED / CoverClient.MOVE_SPEED;
            return (float) (ticks * speed % length);
        }
        if (action.loops) {
            return age * speed % length;
        }
        Clock clock = CLOCKS.computeIfAbsent(player, p -> new Clock());
        int i = action.ordinal();
        float gap = age - clock.seen[i];
        if (gap > 3.0F || gap < 0.0F) {
            clock.start[i] = age;
        }
        clock.seen[i] = age;
        return Math.min(length, (age - clock.start[i]) * speed);
    }

    private static void blend(ModelPart part, float weight, boolean turn) {
        part.x += (FbaniRig.POSITION.x - part.x) * weight;
        part.y += (FbaniRig.POSITION.y - part.y) * weight;
        part.z += (FbaniRig.POSITION.z - part.z) * weight;
        if (!turn) {
            return;
        }
        float x = FbaniRig.ANGLES.x;
        float y = FbaniRig.ANGLES.y;
        float z = FbaniRig.ANGLES.z;
        if (weight < 1.0F) {
            Angles.zyx(FROM.rotationZYX(part.zRot, part.yRot, part.xRot)
                    .slerp(TO.rotationZYX(z, y, x), weight), EULER);
            x = EULER.x;
            y = EULER.y;
            z = EULER.z;
        }
        part.xRot = x;
        part.yRot = y;
        part.zRot = z;
    }
}
