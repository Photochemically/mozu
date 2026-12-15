package dev.expedition.bridge.mixin;

import dev.expedition.bridge.diagnostics.DimensionSpawnWatch;
import dev.expedition.bridge.diagnostics.PocketSpawnWatch;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ServerLevel.class, remap = false)
public abstract class SpawnAdditionObservationMixin {
    @Inject(method = {"addEntity(Lnet/minecraft/world/entity/Entity;)Z", "m_8872_(Lnet/minecraft/world/entity/Entity;)Z"},
            at = @At("RETURN"), remap = false)
    private void expedition$added(Entity entity, CallbackInfoReturnable<Boolean> result) {
        dev.expedition.bridge.portal.InstanceSpawnGuard.summonAdded((ServerLevel)(Object)this,entity,result.getReturnValueZ());
        if(result.getReturnValueZ())dev.expedition.bridge.portal.PocketCensus.admitted((ServerLevel)(Object)this,entity);
        dev.expedition.bridge.diagnostics.CageWatch.addition((ServerLevel)(Object)this,entity,result.getReturnValueZ());
        PocketSpawnWatch.addition((ServerLevel)(Object)this, entity, result.getReturnValueZ());
        DimensionSpawnWatch.addition((ServerLevel)(Object)this, entity, result.getReturnValueZ());
    }
}
