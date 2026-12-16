package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.PumpkinPropertyEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="net.mcreator.borninchaosv.block.FelSoilDestructibleBlock",remap=false)
public abstract class PumpkinSoilTickMixin {
    @Inject(method={"m_213897_(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V",
                    "tick(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V"},
            at=@At("HEAD"),cancellable=true,require=1,allow=1,remap=false)
    private void expedition$pumpkinDecay(BlockState state,ServerLevel level,BlockPos pos,RandomSource rng,CallbackInfo ci) {
        if(PumpkinPropertyEvents.stopDecay(level,pos))ci.cancel();
    }
}
