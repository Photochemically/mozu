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

@Pseudo
@Mixin(targets="dev.shadowsoffire.apotheosis.spawn.spawner.ApothSpawnerTile$SpawnerLogicExt",remap=false)
public abstract class ApothCageObservationMixin {
    @Inject(method="isActivated",at=@At("RETURN"),remap=false)
    private void expedition$cageActive(Level level,BlockPos pos,CallbackInfoReturnable<Boolean> cir) {
        CageWatch.activation(this,level,cir.getReturnValueZ());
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
    @Redirect(method="checkSpawnRules",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/SpawnPlacements;checkSpawnRules(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/level/ServerLevelAccessor;Lnet/minecraft/world/entity/MobSpawnType;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)Z"),
            require=0,allow=1,remap=false)
    private boolean expedition$cageCheckDev(EntityType<?> type,ServerLevelAccessor level,MobSpawnType reason,
                                           BlockPos pos,RandomSource random) {
        return CageWatch.placement(this,type,level,reason,pos,random);
    }

    @Group(name="expedition$cageCheck",min=1,max=1)
    @Redirect(method="checkSpawnRules",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/SpawnPlacements;m_217074_(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/level/ServerLevelAccessor;Lnet/minecraft/world/entity/MobSpawnType;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)Z"),
            require=0,allow=1,remap=false)
    private boolean expedition$cageCheck(EntityType<?> type,ServerLevelAccessor level,MobSpawnType reason,
                                           BlockPos pos,RandomSource random) {
        return CageWatch.placement(this,type,level,reason,pos,random);
    }

    @Inject(method="checkSpawnPositionSpawner",at=@At("RETURN"),remap=false)
    private void expedition$cagePosition(Mob mob,ServerLevelAccessor level,MobSpawnType reason,
                                         SpawnData data,BaseSpawner source,CallbackInfoReturnable<Boolean> cir) {
        CageWatch.position(source,mob,reason,cir.getReturnValueZ());
    }
}
