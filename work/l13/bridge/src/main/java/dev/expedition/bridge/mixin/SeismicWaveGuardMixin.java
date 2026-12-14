package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.EnvironmentProtectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** Deny the native mobGriefing branch, not the entire wave. Bell, fluid and impact
 * feedback remain native. Redstone ore's stepOn runs outside that branch. */
@Mixin(targets="fuzs.mutantmonsters.core.SeismicWave",remap=false)
public abstract class SeismicWaveGuardMixin {
    @Group(name="expedition$waveRule",min=1,max=1)
    @Redirect(method="affectBlocks",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/GameRules;m_46207_(Lnet/minecraft/world/level/GameRules$Key;)Z"),require=0,allow=1,remap=false)
    private boolean expedition$waveRule0(GameRules rules,GameRules.Key<GameRules.BooleanValue> key,Level level,Entity source) {
        return rules.getBoolean(key) && !EnvironmentProtectionEvents.guardWave(level,(BlockPos)(Object)this,source);
    }

    @Group(name="expedition$waveRule",min=1,max=1)
    @Redirect(method="affectBlocks",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/GameRules;getBoolean(Lnet/minecraft/world/level/GameRules$Key;)Z"),require=0,allow=1,remap=false)
    private boolean expedition$waveRule1(GameRules rules,GameRules.Key<GameRules.BooleanValue> key,Level level,Entity source) {
        return rules.getBoolean(key) && !EnvironmentProtectionEvents.guardWave(level,(BlockPos)(Object)this,source);
    }

    @Group(name="expedition$waveOre",min=1,max=1)
    @Redirect(method="affectBlocks",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/block/Block;m_141947_(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/Entity;)V"),require=0,allow=1,remap=false)
    private void expedition$waveOre0(Block block,Level level,BlockPos pos,BlockState state,Entity source) {
        if(!EnvironmentProtectionEvents.guardWave(level,pos,source))block.stepOn(level,pos,state,source);
    }

    @Group(name="expedition$waveOre",min=1,max=1)
    @Redirect(method="affectBlocks",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/block/Block;stepOn(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/Entity;)V"),require=0,allow=1,remap=false)
    private void expedition$waveOre1(Block block,Level level,BlockPos pos,BlockState state,Entity source) {
        if(!EnvironmentProtectionEvents.guardWave(level,pos,source))block.stepOn(level,pos,state,source);
    }
}
