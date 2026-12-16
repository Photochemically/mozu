package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.PumpkinIsolationEvents;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;

/** Native hit teleports and in-wall / lava escape moves, including the two shared mount/body paths. */
@Pseudo
@Mixin(targets={
        "net.mcreator.borninchaosv.procedures.SerPumpkinheadPiProcedure",
        "net.mcreator.borninchaosv.procedures.SerPumpkinheadGProcedure",
        "net.mcreator.borninchaosv.procedures.SerPumpkinheadWTelProcedure",
        "net.mcreator.borninchaosv.procedures.WithoutHorsePProcedure",
        "net.mcreator.borninchaosv.procedures.HeadlesPProcedure",
        "net.mcreator.borninchaosv.procedures.PumpkinheadTelProcedure",
        "net.mcreator.borninchaosv.procedures.PumpkinheadPriObnovlieniiTaktaSushchnostiProcedure",
        "net.mcreator.borninchaosv.procedures.FelsteedParProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadPriRanieniiSushchnostiProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadPriObnovlieniiTikaSushchnostiProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadhitProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadTicProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadHeadhitProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadHeadPriObnovlieniiTikaSushchnostiProcedure"
},remap=false)
public abstract class PumpkinMovementMixin {
    @Group(name="expedition$pumpkinMove",min=1,max=4)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/Entity;m_6021_(DDD)V"),
            require=0,allow=4,remap=false)
    private static void expedition$pumpkinMove(Entity entity,double x,double y,double z) {
        PumpkinIsolationEvents.move(entity,x,y,z);
    }

    @Group(name="expedition$pumpkinMove",min=1,max=4)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/Entity;teleportTo(DDD)V"),
            require=0,allow=4,remap=false)
    private static void expedition$pumpkinMoveDev(Entity entity,double x,double y,double z) {
        PumpkinIsolationEvents.move(entity,x,y,z);
    }
}
