package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.PumpkinFollowers;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;

/** Only the two Sir hits, three Lord hits and the Bruiser death procedure. */
@Pseudo
@Mixin(targets={
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadHeadhitProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadPriRanieniiSushchnostiProcedure",
        "net.mcreator.borninchaosv.procedures.LordPumpkinheadhitProcedure",
        "net.mcreator.borninchaosv.procedures.PumpkinBruiserDeathTimeIsReachedProcedure",
        "net.mcreator.borninchaosv.procedures.SerPumpkinheadPiProcedure",
        "net.mcreator.borninchaosv.procedures.SerPumpkinheadWTelProcedure"
},remap=false)
public abstract class PumpkinFollowersMixin {
    @Group(name="expedition$followers",min=1,max=7)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/EntityType;m_262496_(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/MobSpawnType;)Lnet/minecraft/world/entity/Entity;"),
            require=0,allow=7,remap=false)
    private static Entity expedition$summonFollower(EntityType<?> type,ServerLevel level,BlockPos pos,MobSpawnType reason,
                                                 LevelAccessor world,double x,double y,double z,Entity parent) {
        return PumpkinFollowers.spawn(type,level,pos,reason,parent);
    }

    @Group(name="expedition$followers",min=1,max=7)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/EntityType;spawn(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/MobSpawnType;)Lnet/minecraft/world/entity/Entity;"),
            require=0,allow=7,remap=false)
    private static Entity expedition$summonFollowerDev(EntityType<?> type,ServerLevel level,BlockPos pos,MobSpawnType reason,
                                                    LevelAccessor world,double x,double y,double z,Entity parent) {
        return PumpkinFollowers.spawn(type,level,pos,reason,parent);
    }
}
