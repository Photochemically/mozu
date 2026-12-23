package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.PumpkinSummons;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Includes fake players that use Forge's player destruction callback. Preserve the real parent return. */
@Pseudo
@Mixin(targets="net.mcreator.borninchaosv.block.InfernalEvilPumpkinSBlock",remap=false)
public abstract class PumpkinBreakMixin extends Block {
    protected PumpkinBreakMixin(Properties properties){super(properties);}

    @Inject(method="onDestroyedByPlayer",at=@At("HEAD"),cancellable=true,require=1,allow=1,remap=false)
    private void expedition$pumpkinBreak(BlockState state,Level world,BlockPos pos,Player player,
            boolean harvest,FluidState fluid,CallbackInfoReturnable<Boolean> cir) {
        if(world instanceof ServerLevel level && PumpkinSummons.managed(level,pos,false))
            cir.setReturnValue(PumpkinSummons.fire(level,pos,state,player,null,
                    ()->super.onDestroyedByPlayer(state,world,pos,player,harvest,fluid)));
    }
}
