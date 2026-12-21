package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.NativeTransfers;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(BehaviorUtils.class)
public abstract class HeroGiftReceiptMixin {
    @Group(name="expedition$giftReceipt",min=1,max=1)
    @Redirect(method="throwItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;F)V",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),require=0,allow=1,remap=false)
    private static boolean expedition$giftNamed(Level world,Entity entity,LivingEntity giver,ItemStack stack,Vec3 pos,Vec3 speed,float height){
        boolean ok=world.addFreshEntity(entity);
        NativeTransfers.thrown(world,stack,"gift",entity,ok);
        return ok;
    }

    @Group(name="expedition$giftReceipt",min=1,max=1)
    @Redirect(method="m_217133_(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;F)V",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/Level;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"),require=0,allow=1,remap=false)
    private static boolean expedition$giftSrg(Level world,Entity entity,LivingEntity giver,ItemStack stack,Vec3 pos,Vec3 speed,float height){
        boolean ok=world.addFreshEntity(entity);
        NativeTransfers.thrown(world,stack,"gift",entity,ok);
        return ok;
    }
}
