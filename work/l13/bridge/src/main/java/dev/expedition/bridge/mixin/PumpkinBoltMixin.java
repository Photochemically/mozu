package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.PumpkinHazardEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;

@Pseudo
@Mixin(targets={
        "net.mcreator.borninchaosv.procedures.SerPumpkinheadGProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadPriObnovlieniiTikaSushchnostiProcedure"
},remap=false)
public abstract class PumpkinBoltMixin {
    @Group(name="expedition$pumpkinBolt",min=1,max=3)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerLevel;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"),
            require=0,allow=3,remap=false)
    private static boolean expedition$pumpkinBolt(ServerLevel level,Entity bolt,
            LevelAccessor world,double x,double y,double z,Entity source) {
        return PumpkinHazardEvents.addBolt(level,bolt,source);
    }

    @Group(name="expedition$pumpkinBolt",min=1,max=3)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerLevel;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require=0,allow=3,remap=false)
    private static boolean expedition$pumpkinBoltDev(ServerLevel level,Entity bolt,
            LevelAccessor world,double x,double y,double z,Entity source) {
        return PumpkinHazardEvents.addBolt(level,bolt,source);
    }
}
