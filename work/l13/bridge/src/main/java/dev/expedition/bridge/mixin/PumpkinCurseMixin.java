package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.PumpkinPropertyEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;

@Pseudo
@Mixin(targets={
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadPriRanieniiSushchnostiProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadhitProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadHeadhitProcedure",
        "net.mcreator.borninchaosv.procedures.LordTheHeadlessPriRanieniiSushchnostiProcedure",
        "net.mcreator.borninchaosv.procedures.LordsFelsteedPriRanieniiSushchnostiProcedure"
},remap=false)
public abstract class PumpkinCurseMixin {
    @Group(name="expedition$pumpkinCurse",min=1,max=1)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            slice=@Slice(from=@At(value="FIELD",target="Lnet/mcreator/borninchaosv/init/BornInChaosV1ModMobEffects;CURSEOFTHE_BOAT:Lnet/minecraftforge/registries/RegistryObject;")),
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z"),
            require=0,allow=1,remap=false)
    private static boolean expedition$pumpkinCurse(LivingEntity player,MobEffectInstance effect,
            LevelAccessor context,double x,double y,double z,Entity source) {
        return PumpkinPropertyEvents.curse(player,effect,source);
    }

    @Group(name="expedition$pumpkinCurse",min=1,max=1)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            slice=@Slice(from=@At(value="FIELD",target="Lnet/mcreator/borninchaosv/init/BornInChaosV1ModMobEffects;CURSEOFTHE_BOAT:Lnet/minecraftforge/registries/RegistryObject;")),
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;)Z"),
            require=0,allow=1,remap=false)
    private static boolean expedition$pumpkinCurseDev(LivingEntity player,MobEffectInstance effect,
            LevelAccessor context,double x,double y,double z,Entity source) {
        return PumpkinPropertyEvents.curse(player,effect,source);
    }
}
