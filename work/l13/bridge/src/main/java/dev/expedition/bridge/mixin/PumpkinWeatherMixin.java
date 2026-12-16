package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.PumpkinHazardEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.storage.LevelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;

@Pseudo
@Mixin(targets={
        "net.mcreator.borninchaosv.procedures.SerPumpkinheadGProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadPriObnovlieniiTikaSushchnostiProcedure",
        "net.mcreator.borninchaosv.procedures.PumpkinheadKoghdaSushchnostUmiraietProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadDedProcedure"
},remap=false)
public abstract class PumpkinWeatherMixin {
    @Group(name="expedition$pumpkinWeather",min=1,max=1)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/level/storage/LevelData;m_5565_(Z)V"),
            require=0,allow=1,remap=false)
    private static void expedition$pumpkinWeather(LevelData data,boolean rain,
            LevelAccessor world,double x,double y,double z,Entity source) {
        PumpkinHazardEvents.weather(data,rain,source);
    }

    @Group(name="expedition$pumpkinWeather",min=1,max=1)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/level/storage/LevelData;setRaining(Z)V"),
            require=0,allow=1,remap=false)
    private static void expedition$pumpkinWeatherDev(LevelData data,boolean rain,
            LevelAccessor world,double x,double y,double z,Entity source) {
        PumpkinHazardEvents.weather(data,rain,source);
    }
}
