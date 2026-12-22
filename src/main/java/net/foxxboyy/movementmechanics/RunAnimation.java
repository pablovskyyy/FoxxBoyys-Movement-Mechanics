package net.foxxboyy.movementmechanics;

import net.foxxboyy.movementmechanics.LimbAnimations.Cycle;
import net.foxxboyy.movementmechanics.LimbAnimations.Limb;
import net.foxxboyy.movementmechanics.LimbAnimations.Offset;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Running with limbs that come off the body: feet lift clear as they swing forward, fists punch
 * out ahead and the head bobs. Every client works it out for every player it can see,
 * using the running state the mod already syncs.
 * Distances are in pixels (16 = 1 block).
 */
@EventBusSubscriber(modid = "foxxboyysmovementmechanics", value = Dist.CLIENT)
public class RunAnimation {

    private static final float LEG_STRIDE = 2.0F;
    private static final float FOOT_LIFT = 3.0F;
    private static final float ARM_REACH = 3.0F;
    private static final float ARM_GAP = 1.5F;
    private static final float BOB = 1.5F;

    private static final Cycle HEAD = new Cycle(
            p -> new Offset(0, BOB * Math.abs(Mth.cos(p)), 0),
            SlideAnimation::runBlend);
    private static final Cycle RIGHT_LEG = new Cycle(
            p -> new Offset(0, FOOT_LIFT * Math.max(0, -Mth.cos(p)), -LEG_STRIDE * Mth.sin(p)),
            SlideAnimation::runBlend);
    private static final Cycle LEFT_LEG = new Cycle(
            p -> new Offset(0, FOOT_LIFT * Math.max(0, Mth.cos(p)), LEG_STRIDE * Mth.sin(p)),
            SlideAnimation::runBlend);
    private static final Cycle RIGHT_ARM = new Cycle(
            p -> new Offset(ARM_GAP, Math.abs(Mth.cos(p)), ARM_REACH * Mth.sin(p)),
            RunAnimation::armWeight);
    private static final Cycle LEFT_ARM = new Cycle(
            p -> new Offset(-ARM_GAP, Math.abs(Mth.cos(p)), -ARM_REACH * Mth.sin(p)),
            RunAnimation::armWeight);

    /** Arms stay attached while they are doing something else. */
    private static float armWeight(Player player) {
        return player.isUsingItem() || player.swinging ? 0.0F : SlideAnimation.runBlend(player);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        for (Player player : mc.level.players()) {
            LimbAnimations.cycle(player, Limb.HEAD, HEAD);
            LimbAnimations.cycle(player, Limb.RIGHT_LEG, RIGHT_LEG);
            LimbAnimations.cycle(player, Limb.LEFT_LEG, LEFT_LEG);
            LimbAnimations.cycle(player, Limb.RIGHT_ARM, RIGHT_ARM);
            LimbAnimations.cycle(player, Limb.LEFT_ARM, LEFT_ARM);
        }
    }
}
