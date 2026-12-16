package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.PumpkinHazardEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.Explosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;

@Pseudo
@Mixin(targets={
        "net.mcreator.borninchaosv.procedures.PumpkinBombPriObnovlieniiTikaSushchnostiProcedure"
},remap=false)
public abstract class PumpkinBombMixin {
    @Group(name="expedition$pumpkinBombBlast",min=1,max=1)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;m_254849_(Lnet/minecraft/world/entity/Entity;DDDFLnet/minecraft/world/level/Level$ExplosionInteraction;)Lnet/minecraft/world/level/Explosion;"),
            require=0,allow=1,remap=false)
    private static Explosion expedition$pumpkinBombBlast(Level level,Entity cause,double bx,double by,double bz,float power,
            Level.ExplosionInteraction interaction,LevelAccessor world,double x,double y,double z,Entity source) {
        return PumpkinHazardEvents.explode(level,cause,bx,by,bz,power,interaction,source,false);
    }

    @Group(name="expedition$pumpkinBombBlast",min=1,max=1)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;explode(Lnet/minecraft/world/entity/Entity;DDDFLnet/minecraft/world/level/Level$ExplosionInteraction;)Lnet/minecraft/world/level/Explosion;"),
            require=0,allow=1,remap=false)
    private static Explosion expedition$pumpkinBombBlastDev(Level level,Entity cause,double bx,double by,double bz,float power,
            Level.ExplosionInteraction interaction,LevelAccessor world,double x,double y,double z,Entity source) {
        return PumpkinHazardEvents.explode(level,cause,bx,by,bz,power,interaction,source,false);
    }

    @Group(name="expedition$pumpkinBombFlame",min=1,max=1)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z"),
            require=0,allow=1,remap=false)
    private static boolean expedition$pumpkinBombFlame(LivingEntity target,MobEffectInstance effect,
            LevelAccessor world,double x,double y,double z,Entity source) {
        return PumpkinHazardEvents.flame(target,effect,source,false);
    }

    @Group(name="expedition$pumpkinBombFlame",min=1,max=1)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;)Z"),
            require=0,allow=1,remap=false)
    private static boolean expedition$pumpkinBombFlameDev(LivingEntity target,MobEffectInstance effect,
            LevelAccessor world,double x,double y,double z,Entity source) {
        return PumpkinHazardEvents.flame(target,effect,source,false);
    }
}
