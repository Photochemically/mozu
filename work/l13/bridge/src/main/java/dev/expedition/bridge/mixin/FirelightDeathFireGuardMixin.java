package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.SpecialMobEvents;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * P3 firelight death-fire guard (SPECIAL_MOB_COMPAT.md): the death-time procedure writes a
 * FIRE block at the entity cell when the block below is air. That direct setBlock bypasses
 * the entity-griefing, explosion and living-destroy guards entirely. A managed pocket root
 * keeps the native FLAME particles but skips the fire write; natural firelights in other
 * dimensions keep the native death effect.
 */
@Pseudo
@Mixin(targets = "net.mcreator.borninchaosv.entity.FirelightEntity", remap = false)
public abstract class FirelightDeathFireGuardMixin {
    @Inject(method = "m_6153_", at = @At(value = "INVOKE",
            target = "Lnet/mcreator/borninchaosv/procedures/FirelightDeathTimeIsReachedProcedure;execute(Lnet/minecraft/world/level/LevelAccessor;DDD)V"),
            cancellable = true, require = 1, allow = 1, remap = false)
    private void expedition$deathFire(CallbackInfo ci) {
        var self=(Entity)(Object)this;
        if(SpecialMobEvents.firelightDeath(self.level(),self,self.getX(),self.getY(),self.getZ()))ci.cancel();
    }
}
