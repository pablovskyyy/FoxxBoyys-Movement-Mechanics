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

    private static final Map<Player, double[]> COVER = new WeakHashMap<>();

    private static final float[] REST_BODY = new float[FbaniAnimation.POSE_SIZE];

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

    /** Ticks walked along the wall: up to the left (facing the wall), down to the right. */
    private static double coverTicks(Player player, float age) {
        double[] walked = COVER.computeIfAbsent(player, p -> new double[]{age, 0.0});
        double passed = age - walked[0];
        walked[0] = age;
        MovementPackets.CoverPacket cover = MovementPackets.CoverPacket.of(player);
        if (cover != null && passed > 0.0 && passed < 5.0) {
            var side = cover.wallDirection().getClockWise();
            double step = (player.getX() - player.xo) * side.getStepX()
                    + (player.getZ() - player.zo) * side.getStepZ();
            walked[1] -= passed * step / CoverClient.MOVE_SPEED;
        }
        return walked[1];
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

    /** Eased state of the short wall pose. side runs from 1 (turned right) to -1 (left), enter from 0 to 1. */
    private static final class LowCover {
        float age;
        float enter;
        float side = 1.0F;
        float target = 1.0F;
        float headYaw;

        /** The look, held within what the neck can turn from the way the body faces. */
        float neckYaw() {
            float body = 90.0F * side;
            return body + Math.max(-70.0F, Math.min(70.0F, headYaw - body));
        }
    }

    private static final Map<Player, LowCover> LOW_COVER = new WeakHashMap<>();
    private static final float[] MIRRORED = new float[FbaniAnimation.POSE_SIZE];

    private static LowCover lowCover(Player player, float rawYaw, float age) {
        LowCover state = LOW_COVER.computeIfAbsent(player, p -> new LowCover());
        float yaw = net.minecraft.util.Mth.wrapDegrees(rawYaw);
        float passed = age - state.age;
        boolean fresh = passed > 3.0F || passed < 0.0F;
        state.age = age;
        // Looking back over a shoulder turns the pose to that side
        if (yaw < -20.0F) {
            state.target = -1.0F;
        } else if (yaw > 20.0F) {
            state.target = 1.0F;
        }
        // Straight behind, the head stays on the side it is on
        if (!fresh && Math.abs(yaw) > 150.0F) {
            yaw = Math.copySign(yaw, state.headYaw);
        }
        float headTarget = yaw;
        float ease = fresh ? 0.0F : 1.0F - (float) Math.exp(-passed * 0.4F);
        if (fresh) {
            state.enter = 0.0F;
            state.side = state.target;
            state.headYaw = headTarget;
        }
        state.enter += (1.0F - state.enter) * ease;
        state.side += (state.target - state.side) * ease;
        state.headYaw += (headTarget - state.headYaw) * ease;
        return state;
    }

    private static final Map<Player, double[]> SNEAKED = new WeakHashMap<>();

    /** Ground covered while sneaking, counting down when backing up. */
    private static double sneakTicks(Player player, float age) {
        double ground = groundTicks(player, age, false);
        double[] sneaked = SNEAKED.computeIfAbsent(player, p -> new double[]{ground, 0.0});
        double step = ground - sneaked[0];
        sneaked[0] = ground;
        sneaked[1] += SlideAnimation.backBlend(player) > 0.5F ? -step : step;
        return sneaked[1];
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

        boolean flopping = SlideAnimation.isFlopping(player);
        LowCover low = cover != null && !cover.peeking() && cover.kind() == MovementPackets.CoverPacket.LOW
                ? lowCover(player, headYaw, age) : null;

        float coverYaw = parts[0].yRot;
        boolean hooked = GrappleClient.ropeEnd(player, 1.0F) != null;
        boolean katana = SlideAnimation.holdingKatana(player);
        boolean armsBusy = player.isUsingItem() || player.swinging || katana;
        float free = -1.0F;
        boolean changed = false;

        for (int i = 0; i < FbaniAction.ALL.length; i++) {
            FbaniAction action = FbaniAction.ALL[i];
            FbaniAnimation animation = animation(chosen, action);
            // Peeking out of cover looks like sneaking
            boolean peek = action == FbaniAction.SNEAK && cover != null && cover.peeking();
            if (peek && animation == null) {
                animation = FbaniDefaults.PEEK;
            }
            if (animation == null) {
                continue;
            }
            if (flopping != (action == FbaniAction.DEATH)) {
                continue;
            }
            boolean attack = action == FbaniAction.SLASH;
            boolean coverAction = action == FbaniAction.COVER_LOW_IDLE || action == FbaniAction.COVER_LOW_WALK
                    || action == FbaniAction.COVER_TALL_IDLE || action == FbaniAction.COVER_TALL_WALK;
            if (cover != null && !coverAction && !peek && !flopping) {
                continue;
            }
            if (free < 0.0F) {
                free = free(player, hooked);
            }

            float weight = peek ? 1.0F : weight(action, player, cover, free, limbSwingAmount, age);

            if (action == FbaniAction.COVER_TALL_IDLE && animation(chosen, FbaniAction.COVER_TALL_WALK) == null) {
                weight *= 1.0F - coverMoving(limbSwingAmount);
            }
            if (weight <= 0.001F) {
                continue;
            }
            weight = Math.min(1.0F, weight);

            // Parts the animation never moves are left to whatever posed them before
            int moved = MOVED.computeIfAbsent(animation, FbaniAnimation::movedParts);
            animation.sample(time(action, animation, player, limbSwing, age), POSE);

            // A walk that only moves the legs has to hang them on the idle's body
            if (action == FbaniAction.COVER_TALL_WALK && (moved & 1 << 1) == 0) {
                FbaniAnimation idle = animation(chosen, FbaniAction.COVER_TALL_IDLE);
                if (idle != null) {
                    idle.sample(idle.looped(age * idle.speed), REST_BODY);
                    System.arraycopy(REST_BODY, FbaniAnimation.CHANNELS, POSE,
                            FbaniAnimation.CHANNELS, FbaniAnimation.CHANNELS);
                }
            }
            boolean lowCover = action == FbaniAction.COVER_LOW_IDLE || action == FbaniAction.COVER_LOW_WALK;
            // Turning round blends through facing forward instead of jumping to the other side
            if (lowCover && low != null) {
                float left = (1.0F - low.side) * 0.5F;
                System.arraycopy(POSE, 0, MIRRORED, 0, POSE.length);
                FbaniAnimation.mirror(MIRRORED);
                for (int n = 0; n < POSE.length; n++) {
                    POSE[n] += (MIRRORED[n] - POSE[n]) * left;
                }
            }
            for (int p = 0; p < parts.length; p++) {
                if ((moved & 1 << p) == 0) {
                    continue;
                }
                boolean arm = p == 2 || p == 3;

                // The katana doesn't hold the arms still while moving on foot
                boolean onFoot = action == FbaniAction.SNEAK_WALK || action == FbaniAction.WALK || action == FbaniAction.WALK_BACK
                        || action == FbaniAction.RUN || action == FbaniAction.JUMP || action == FbaniAction.FALL;
                boolean busy = onFoot ? player.isUsingItem() || player.swinging : armsBusy;
                boolean keepAim = arm && !attack && action != FbaniAction.EAT && !flopping && (busy
                        || hooked && p == (GrappleClient.ropeArm(player) == net.minecraft.world.entity.HumanoidArm.RIGHT ? 2 : 3));
                float lookX = 0.0F;
                float lookY = 0.0F;
                if (p == 0 && !flopping) {
                    lookX = headPitch * DEG;
                    lookY = cover != null ? coverYaw : headYaw * DEG;
                }
                FbaniRig.place(parts[p], p, POSE, lookX, lookY);
                // Behind a short wall the head goes exactly where the player looks, whatever the pose does
                if (lowCover && p == 0) {
                    FbaniRig.ANGLES.set(lookX, low == null ? lookY : low.neckYaw() * DEG, 0.0F);
                }
                float[] m = movement(player, age);
                FbaniRig.sway(p, POSE, animation.sway, m[1], m[2]);
                blend(parts[p], lowCover && low != null ? weight * low.enter : weight, !keepAim);
            }

            boolean toolBusy = !attack && action != FbaniAction.EAT && !flopping && (armsBusy || hooked);
            for (int layer = FbaniAnimation.TOOL; layer <= FbaniAnimation.OFF_TOOL; layer++) {
                if ((moved & 1 << layer) != 0) {
                    FbaniTool.blend(player, layer, toolBusy ? REST : POSE, weight);
                }
            }
            changed = true;
        }
        return changed;
    }

    /** An emote takes the whole body, over anything chosen for an action. It loops. */
    private static void applyEmote(Player player, EmotePacket.Playing emote, ModelPart[] parts, float age) {
        if (emote.start < 0.0F || emote.start > age) {
            emote.start = age;
        }
        FbaniAnimation animation = emote.animation;
        int length = animation.lastTick();
        animation.sample(length == 0 ? 0.0F : animation.looped((age - emote.start) * animation.speed), POSE);
        int moved = MOVED.computeIfAbsent(animation, FbaniAnimation::movedParts);
        for (int p = 0; p < parts.length; p++) {
            if ((moved & 1 << p) == 0) {
                continue;
            }
            FbaniRig.place(parts[p], p, POSE, 0.0F, 0.0F);
            blend(parts[p], 1.0F, true);
        }
        for (int layer = FbaniAnimation.TOOL; layer <= FbaniAnimation.OFF_TOOL; layer++) {
            if ((moved & 1 << layer) != 0) {
                FbaniTool.blend(player, layer, POSE, 1.0F);
            }
        }
    }

    private static final Map<FbaniAnimation, Integer> MOVED = new WeakHashMap<>();

    private static final Map<FbaniAnimation, FbaniAnimation> FLIPPED = new WeakHashMap<>();

    private static FbaniAnimation animation(FbaniAnimation[] chosen, FbaniAction action) {
        if (action == FbaniAction.WALL_RIGHT) {
            FbaniAnimation left = animation(chosen, FbaniAction.WALL_LEFT);
            return left == null ? null : FLIPPED.computeIfAbsent(left, FbaniAnimation::mirrored);
        }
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
            case SNEAK_WALK -> player.isCrouching() && player.onGround()
                    ? free * Math.min(1.0F, limbSwingAmount * 5.0F) : 0.0F;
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
            case WALL_LEFT -> SlideAnimation.wallSide(player) < 0
                    ? SlideAnimation.wallBlend(player) * (1.0F - SlideClient.grabFacing(player)) : 0.0F;
            case WALL_RIGHT -> SlideAnimation.wallSide(player) > 0
                    ? SlideAnimation.wallBlend(player) * (1.0F - SlideClient.grabFacing(player)) : 0.0F;
            case SWING -> SlideAnimation.swingBlend(player);
            case DIVE -> SlideAnimation.diveBlend(player);
            case ROLL -> SlideAnimation.rollTuck(player);
            case FLIP -> SlideAnimation.flipTuck(player);
            case LAND -> SlideAnimation.landBlend(player);
            case PICK_CLIMB -> !hooked(player) && SlideClient.isPickClimbing(player) ? 1.0F : 0.0F;
            case CLIMB -> SlideClient.isPickClimbing(player) ? 0.0F
                    : !hooked(player) && BuiltInAnimations.isClimbing(player) ? 1.0F
                    : SlideAnimation.wallBlend(player) * SlideClient.grabFacing(player);
            case EAT -> BuiltInAnimations.isEating(player) ? 1.0F : 0.0F;
            case COVER_LOW_IDLE -> hiding(cover, MovementPackets.CoverPacket.LOW) ? 1.0F : 0.0F;
            case COVER_LOW_WALK -> hiding(cover, MovementPackets.CoverPacket.LOW) ? coverMoving(limbSwingAmount) : 0.0F;
            case COVER_TALL_IDLE -> hiding(cover, MovementPackets.CoverPacket.TALL) ? 1.0F : 0.0F;
            case COVER_TALL_WALK -> hiding(cover, MovementPackets.CoverPacket.TALL) ? coverMoving(limbSwingAmount) : 0.0F;
            case SLASH -> SlideAnimation.holdingKatana(player) ? slashWeight(attack(player, age)) : 0.0F;
            case DEATH -> SlideAnimation.flopLimp(player);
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

        // A wall grab holds the first frame
        if (SlideClient.isGrabbing(player) && (action == FbaniAction.CLIMB
                || action == FbaniAction.WALL_LEFT || action == FbaniAction.WALL_RIGHT)) {
            return 0.0F;
        }

        if (action == FbaniAction.SLASH) {
            return attack(player, age) * length;
        }
        if (action == FbaniAction.ROLL) {
            return Math.min(length, SlideAnimation.rollSeconds(player) * 20.0F * speed);
        }

        if (action == FbaniAction.CLIMB || action == FbaniAction.PICK_CLIMB) {
            float climbed = BuiltInAnimations.climbSeconds(player, age) * 20.0F * speed;
            return animation.cycled(climbed);
        }

        if (action == FbaniAction.CRAWL || action == FbaniAction.GAP_CRAWL) {
            return looping(action, animation, player, limbSwing * 3.6F * speed, age);
        }
        // Crouching covers little ground, so the steps are sped up to match
        if (action == FbaniAction.SNEAK_WALK) {
            return animation.cycled(sneakTicks(player, age) * 2.0 * speed);
        }
        boolean onWall = action == FbaniAction.WALL_LEFT || action == FbaniAction.WALL_RIGHT;
        if (action == FbaniAction.WALK || action == FbaniAction.WALK_BACK || action == FbaniAction.RUN || onWall) {
            return looping(action, animation, player,
                    groundTicks(player, age, action == FbaniAction.RUN || onWall) * speed, age);
        }

        if (action == FbaniAction.COVER_LOW_WALK || action == FbaniAction.COVER_TALL_WALK) {
            // Signed, so walking the other way plays it backwards
            return animation.cycled(coverTicks(player, age) * speed);
        }
        if (action.loops) {
            return looping(action, animation, player, age * speed, age);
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

    /** A looping action. With a loop start set, it counts from when the action began, to play the lead-in. */
    private static float looping(FbaniAction action, FbaniAnimation animation, Player player,
                                 double ticks, float age) {
        if (animation.loopStart() == 0) {
            return animation.looped(ticks);
        }
        Clock clock = CLOCKS.computeIfAbsent(player, p -> new Clock());
        int i = action.ordinal();
        float gap = age - clock.seen[i];
        if (gap > 3.0F || gap < 0.0F) {
            clock.start[i] = (float) ticks;
        }
        clock.seen[i] = age;
        return animation.looped(Math.max(0.0, ticks - clock.start[i]));
    }

    static void blend(ModelPart part, float weight, boolean turn) {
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
