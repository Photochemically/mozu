package dev.expedition.exchange.mixin;

import blusunrize.immersiveengineering.api.energy.GeneratorFuel;
import dev.expedition.exchange.DieselClock;
import java.util.function.BiFunction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;
import org.spongepowered.asm.mixin.*;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.multiblocks.logic.DieselGeneratorLogic$State",remap=false)
abstract class DieselStateMixin implements DieselClock {
    @Shadow(remap=false) private int consumeTick;
    @Shadow(remap=false) @Final private BiFunction<Level,Fluid,GeneratorFuel> recipeGetter;

    @Override public int exchange$countdown(){return consumeTick;}
    @Override public int exchange$burnTime(Level level,Fluid fluid){
        GeneratorFuel fuel=recipeGetter.apply(level,fluid);
        return fuel==null?0:fuel.getBurnTime();
    }
}
