package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.PumpkinPhases;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Let BiC evaluate its own threshold. Preserve the rest of its transition once both slots are admitted. */
@Pseudo
@Mixin(targets={
        "net.mcreator.borninchaosv.procedures.SerPumpkinheadGProcedure",
        "net.mcreator.borninchaosv.procedures.WithoutHorsePProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadPriObnovlieniiTikaSushchnostiProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadTicProcedure"
},remap=false)
public abstract class PumpkinPhasesMixin {
    @Inject(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at={@At(value="INVOKE",target="Lnet/minecraft/world/entity/Entity;m_146870_()V"),
                @At(value="INVOKE",target="Lnet/minecraft/world/entity/Entity;discard()V")},
            cancellable=true,require=1,allow=1,remap=false)
    private static void expedition$prepareSplit(LevelAccessor world,double x,double y,double z,Entity parent,CallbackInfo ci) {
        if(!PumpkinPhases.allowDiscard(parent))ci.cancel();
    }

    @Group(name="expedition$pumpkinPair",min=2,max=2)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/EntityType;m_262496_(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/MobSpawnType;)Lnet/minecraft/world/entity/Entity;"),
            require=0,allow=2,remap=false)
    private static Entity expedition$splitChild(EntityType<?> type,ServerLevel level,BlockPos pos,MobSpawnType reason,
                                                 LevelAccessor world,double x,double y,double z,Entity parent) {
        return PumpkinPhases.nativeResult(type,level,pos,reason,parent);
    }

    @Group(name="expedition$pumpkinPair",min=2,max=2)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/EntityType;spawn(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/MobSpawnType;)Lnet/minecraft/world/entity/Entity;"),
            require=0,allow=2,remap=false)
    private static Entity expedition$splitChildDev(EntityType<?> type,ServerLevel level,BlockPos pos,MobSpawnType reason,
                                                    LevelAccessor world,double x,double y,double z,Entity parent) {
        return PumpkinPhases.nativeResult(type,level,pos,reason,parent);
    }
}
