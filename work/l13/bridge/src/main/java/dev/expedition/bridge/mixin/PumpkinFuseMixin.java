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
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets={
        "net.mcreator.borninchaosv.procedures.LivingBombKazhdyiTikVoVriemiaEffiektaProcedure"
},remap=false)
public abstract class PumpkinFuseMixin {
    // The first health read is behind the remaining-duration == 10 test. Recheck after Forge callbacks.
    @Inject(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at={@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;m_21223_()F",ordinal=0),
                @At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;getHealth()F",ordinal=0),
                @At(value="INVOKE",target="Lnet/minecraft/world/entity/Entity;m_6128_()Z"),
                @At(value="INVOKE",target="Lnet/minecraft/world/entity/Entity;ignoreExplosion()Z")},
            cancellable=true,require=2,allow=2,remap=false)
    private static void expedition$pumpkinFuse(LevelAccessor world,double x,double y,double z,Entity source,CallbackInfo ci) {
        if(!PumpkinHazardEvents.allowFuse(source))ci.cancel();
    }

    @Group(name="expedition$pumpkinDelayedBlast",min=4,max=4)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;m_254849_(Lnet/minecraft/world/entity/Entity;DDDFLnet/minecraft/world/level/Level$ExplosionInteraction;)Lnet/minecraft/world/level/Explosion;"),
            require=0,allow=4,remap=false)
    private static Explosion expedition$pumpkinDelayedBlast(Level level,Entity cause,double bx,double by,double bz,float power,
            Level.ExplosionInteraction interaction,LevelAccessor world,double x,double y,double z,Entity source) {
        return PumpkinHazardEvents.explode(level,cause,bx,by,bz,power,interaction,source,true);
    }

    @Group(name="expedition$pumpkinDelayedBlast",min=4,max=4)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;explode(Lnet/minecraft/world/entity/Entity;DDDFLnet/minecraft/world/level/Level$ExplosionInteraction;)Lnet/minecraft/world/level/Explosion;"),
            require=0,allow=4,remap=false)
    private static Explosion expedition$pumpkinDelayedBlastDev(Level level,Entity cause,double bx,double by,double bz,float power,
            Level.ExplosionInteraction interaction,LevelAccessor world,double x,double y,double z,Entity source) {
        return PumpkinHazardEvents.explode(level,cause,bx,by,bz,power,interaction,source,true);
    }

    @Group(name="expedition$pumpkinDelayedFlame",min=1,max=1)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;m_7292_(Lnet/minecraft/world/effect/MobEffectInstance;)Z"),
            require=0,allow=1,remap=false)
    private static boolean expedition$pumpkinDelayedFlame(LivingEntity target,MobEffectInstance effect,
            LevelAccessor world,double x,double y,double z,Entity source) {
        return PumpkinHazardEvents.flame(target,effect,source,true);
    }

    @Group(name="expedition$pumpkinDelayedFlame",min=1,max=1)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;)Z"),
            require=0,allow=1,remap=false)
    private static boolean expedition$pumpkinDelayedFlameDev(LivingEntity target,MobEffectInstance effect,
            LevelAccessor world,double x,double y,double z,Entity source) {
        return PumpkinHazardEvents.flame(target,effect,source,true);
    }
}
