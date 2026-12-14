package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.SpecialMobEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;

/** Both BiC firelight variants share this procedure. Preserve its particles and branch conditions. */
@Pseudo
@Mixin(targets="net.mcreator.borninchaosv.procedures.FirelightDeathTimeIsReachedProcedure",remap=false)
public abstract class FirelightDeathFireGuardMixin {
    @Group(name="expedition$fire",min=1,max=1)
    @Redirect(method="execute",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/LevelAccessor;m_7731_(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require=0,allow=1,remap=false)
    private static boolean expedition$deathFire(LevelAccessor world,BlockPos pos,BlockState state,int flags) {
        return SpecialMobEvents.firelightWrite(world,pos,state,flags);
    }

    @Group(name="expedition$fire",min=1,max=1)
    @Redirect(method="execute",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/LevelAccessor;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require=0,allow=1,remap=false)
    private static boolean expedition$deathFireDev(LevelAccessor world,BlockPos pos,BlockState state,int flags) {
        return SpecialMobEvents.firelightWrite(world,pos,state,flags);
    }
}
