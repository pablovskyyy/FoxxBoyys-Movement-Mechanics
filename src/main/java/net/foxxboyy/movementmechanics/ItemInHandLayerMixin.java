package net.foxxboyy.movementmechanics.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.foxxboyy.movementmechanics.FbaniTool;
import net.foxxboyy.movementmechanics.GunCompat;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandLayer.class)
public class ItemInHandLayerMixin {
    @Inject(method = "renderArmWithItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/model/ArmedModel;translateToHand(Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;)V",
            shift = At.Shift.AFTER))
    private void moveTool(LivingEntity entity, ItemStack item, ItemDisplayContext context, HumanoidArm arm,
                          PoseStack stack, MultiBufferSource buffer, int light, CallbackInfo ci) {
        if (entity instanceof Player player && !GunCompat.isGun(item)) {
            if (arm == player.getMainArm()) {
                FbaniTool.apply(player, arm == HumanoidArm.LEFT, stack);
            } else {
                FbaniTool.applyOff(player, arm == HumanoidArm.LEFT, stack);
            }
        }
    }
}
