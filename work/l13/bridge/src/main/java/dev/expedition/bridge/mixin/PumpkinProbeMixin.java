package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.PumpkinIsolationEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;

/** Bound the native destination and summon probes before the hit callback can load an adjacent chunk. */
@Pseudo
@Mixin(targets={
        "net.mcreator.borninchaosv.procedures.SerPumpkinheadPiProcedure",
        "net.mcreator.borninchaosv.procedures.SerPumpkinheadWTelProcedure",
        "net.mcreator.borninchaosv.procedures.PumpkinheadTelProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadPriRanieniiSushchnostiProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadhitProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadHeadhitProcedure"
},remap=false)
public abstract class PumpkinProbeMixin {
    @Group(name="expedition$pumpkinProbe",min=3,max=14)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/level/LevelAccessor;m_8055_(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"),
            require=0,allow=14,remap=false)
    private static BlockState expedition$pumpkinProbe(LevelAccessor world,BlockPos pos,
            LevelAccessor context,double x,double y,double z,Entity source) {
        return PumpkinIsolationEvents.probe(world,pos,source);
    }

    @Group(name="expedition$pumpkinProbe",min=3,max=14)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/level/LevelAccessor;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"),
            require=0,allow=14,remap=false)
    private static BlockState expedition$pumpkinProbeDev(LevelAccessor world,BlockPos pos,
            LevelAccessor context,double x,double y,double z,Entity source) {
        return PumpkinIsolationEvents.probe(world,pos,source);
    }
}
