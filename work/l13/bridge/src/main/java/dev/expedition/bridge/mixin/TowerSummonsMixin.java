package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.TowerSummons;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;

@Pseudo
@Mixin(targets={
        "net.mcreator.borninchaosv.procedures.BonecallerSupRanProcedure",
        "net.mcreator.borninchaosv.procedures.BonecallProcedure",
        "net.mcreator.borninchaosv.procedures.BonescallerKoghdaSushchnostRanienaProcedure"
},remap=false)
public abstract class TowerSummonsMixin {
    @Group(name="expedition$towerSummons",min=2,max=3)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/EntityType;m_262496_(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/MobSpawnType;)Lnet/minecraft/world/entity/Entity;"),
            require=0,allow=3,remap=false)
    private static Entity expedition$towerChild(EntityType<?> type,ServerLevel level,BlockPos pos,MobSpawnType reason,
                                                LevelAccessor world,double x,double y,double z,Entity parent) {
        return TowerSummons.spawn(type,level,pos,reason,parent);
    }

    @Group(name="expedition$towerSummons",min=2,max=3)
    @Redirect(method="execute(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/EntityType;spawn(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/MobSpawnType;)Lnet/minecraft/world/entity/Entity;"),
            require=0,allow=3,remap=false)
    private static Entity expedition$towerChildDev(EntityType<?> type,ServerLevel level,BlockPos pos,MobSpawnType reason,
                                                LevelAccessor world,double x,double y,double z,Entity parent) {
        return TowerSummons.spawn(type,level,pos,reason,parent);
    }
}
