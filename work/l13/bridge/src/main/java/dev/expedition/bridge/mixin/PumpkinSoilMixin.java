package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.PumpkinPropertyEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;

@Pseudo
@Mixin(targets={
        "net.mcreator.borninchaosv.procedures.SerPumpkinheadGProcedure",
        "net.mcreator.borninchaosv.procedures.WithoutHorsePProcedure",
        "net.mcreator.borninchaosv.procedures.FelsteedParProcedure",
        "net.mcreator.borninchaosv.procedures.HeadlesPProcedure",
        "net.mcreator.borninchaosv.procedures.PumpkinheadPriObnovlieniiTaktaSushchnostiProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadPriObnovlieniiTikaSushchnostiProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadTicProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadHeadPriObnovlieniiTikaSushchnostiProcedure",
        "net.mcreator.borninchaosv.procedures.PumpkinBombPriObnovlieniiTikaSushchnostiProcedure"
},remap=false)
public abstract class PumpkinSoilMixin {
    @Group(name="expedition$pumpkinSoil",min=1,max=1)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/level/LevelAccessor;m_7731_(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require=0,allow=1,remap=false)
    private static boolean expedition$pumpkinSoil(LevelAccessor world,BlockPos pos,BlockState state,int flags,
            LevelAccessor context,double x,double y,double z,Entity source) {
        return PumpkinPropertyEvents.soil(world,pos,state,flags,source);
    }

    @Group(name="expedition$pumpkinSoil",min=1,max=1)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/level/LevelAccessor;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require=0,allow=1,remap=false)
    private static boolean expedition$pumpkinSoilDev(LevelAccessor world,BlockPos pos,BlockState state,int flags,
            LevelAccessor context,double x,double y,double z,Entity source) {
        return PumpkinPropertyEvents.soil(world,pos,state,flags,source);
    }
}
