package dev.expedition.exchange.mixin;

import dev.expedition.exchange.PartEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Pseudo
@Mixin(targets="net.silentchaos512.gear.util.GearHelper",remap=false)
abstract class PartWearMixin {
    @ModifyArg(method="onBlockDestroyed",index=1,require=1,remap=false,
        at=@At(value="INVOKE",target="Lnet/silentchaos512/gear/util/GearHelper;attemptDamage(Lnet/minecraft/world/item/ItemStack;ILnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;)V",remap=false))
    private static int exchange$workWear(ItemStack stack,int amount,LivingEntity entity,EquipmentSlot slot) {
        return PartEffects.wear(stack,amount,entity,slot);
    }
}
