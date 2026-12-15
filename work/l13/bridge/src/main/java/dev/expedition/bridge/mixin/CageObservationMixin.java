package dev.expedition.bridge.mixin;

import dev.expedition.bridge.diagnostics.CageWatch;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(value=BaseSpawner.class,remap=false)
public abstract class CageObservationMixin {
    @Inject(method={"isNearPlayer","m_151343_"},at=@At("RETURN"),remap=false)
    private void expedition$cageNear(Level level,BlockPos pos,CallbackInfoReturnable<Boolean> cir) {
        CageWatch.activation(this,level,cir.getReturnValueZ());
    }

    @Inject(method={"getOrCreateNextSpawnData","m_253144_"},at=@At("RETURN"),remap=false)
    private void expedition$cageCurrent(Level level,RandomSource random,BlockPos pos,CallbackInfoReturnable<SpawnData> cir) {
        CageWatch.current(this,level,cir.getReturnValue());
    }

    @Inject(method={"setNextSpawnData","m_142667_"},at=@At("RETURN"),remap=false)
    private void expedition$cageNext(Level level,BlockPos pos,SpawnData data,CallbackInfo ci) {
        CageWatch.current(this,level,data);
    }

    @Inject(method={"serverTick","m_151311_"},at={
            @At(value="INVOKE",target="Lnet/minecraft/world/level/SpawnData;getEntityToSpawn()Lnet/minecraft/nbt/CompoundTag;",ordinal=0),
            @At(value="INVOKE",target="Lnet/minecraft/world/level/SpawnData;m_186567_()Lnet/minecraft/nbt/CompoundTag;",ordinal=0)},
            require=1,allow=1,remap=false)
    private void expedition$cageAttempt(ServerLevel level,BlockPos pos,CallbackInfo ci) {
        CageWatch.attempt(this);
    }

    @Inject(method={"delay","m_151350_"},at=@At("RETURN"),remap=false)
    private void expedition$cageReset(Level level,BlockPos pos,CallbackInfo ci) {
        CageWatch.reset(this);
    }

    @Group(name="expedition$cageCheck",min=1,max=1)
    @Redirect(method="serverTick",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/SpawnPlacements;checkSpawnRules(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/level/ServerLevelAccessor;Lnet/minecraft/world/entity/MobSpawnType;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)Z"),
            require=0,allow=1,remap=false)
    private boolean expedition$cageCheckDev(EntityType<?> type,ServerLevelAccessor level,MobSpawnType reason,
                                           BlockPos pos,RandomSource random) {
        return CageWatch.placement(this,type,level,reason,pos,random);
    }

    @Group(name="expedition$cageCheck",min=1,max=1)
    @Redirect(method="m_151311_",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/SpawnPlacements;m_217074_(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/level/ServerLevelAccessor;Lnet/minecraft/world/entity/MobSpawnType;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)Z"),
            require=0,allow=1,remap=false)
    private boolean expedition$cageCheck(EntityType<?> type,ServerLevelAccessor level,MobSpawnType reason,
                                           BlockPos pos,RandomSource random) {
        return CageWatch.placement(this,type,level,reason,pos,random);
    }
}
