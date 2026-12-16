package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.PumpkinPropertyEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;

@Pseudo
@Mixin(targets={
        "net.mcreator.borninchaosv.procedures.SerPumpkinheadPiProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadPriRanieniiSushchnostiProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadhitProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadHeadhitProcedure",
        "net.mcreator.borninchaosv.procedures.LordTheHeadlessPriRanieniiSushchnostiProcedure",
        "net.mcreator.borninchaosv.procedures.LordsFelsteedPriRanieniiSushchnostiProcedure"
},remap=false)
public abstract class PumpkinBoatMixin {
    @Group(name="expedition$pumpkinBoat",min=1,max=1)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/Entity;m_146870_()V"),
            require=0,allow=1,remap=false)
    private static void expedition$pumpkinBoat(Entity boat,
            LevelAccessor context,double x,double y,double z,Entity source) {
        PumpkinPropertyEvents.discardBoat(boat,source);
    }

    @Group(name="expedition$pumpkinBoat",min=1,max=1)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/Entity;discard()V"),
            require=0,allow=1,remap=false)
    private static void expedition$pumpkinBoatDev(Entity boat,
            LevelAccessor context,double x,double y,double z,Entity source) {
        PumpkinPropertyEvents.discardBoat(boat,source);
    }
}
