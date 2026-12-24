package dev.expedition.bridge.mixin;

import dev.expedition.bridge.worldgen.FarmSite;
import dev.expedition.bridge.worldgen.FarmWork;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.HarvestFarmland;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observe actual changes during this farmer's tick, leaving vanilla drops, planting and Forge rules untouched. */
@Mixin(value=HarvestFarmland.class,remap=false)
public abstract class FarmWorkMixin {
    @Shadow(aliases={"f_23159_"},remap=false) private BlockPos aboveFarmlandPos;
    @Unique private BlockPos expedition$crop;
    @Unique private BlockState expedition$priorCrop;
    @Inject(method={"tick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/npc/Villager;J)V",
            "m_6725_(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/npc/Villager;J)V"},
            at=@At("HEAD"),require=1,allow=1,remap=false)
    private void expedition$workStart(ServerLevel level,Villager farmer,long time,CallbackInfo ci){
        expedition$crop=null;expedition$priorCrop=null;
        if(aboveFarmlandPos==null||level.dimension()!=Level.OVERWORLD||!farmer.getTags().contains(FarmSite.FARMER))return;
        var site=FarmSite.read(farmer.getPersistentData());
        if(site!=null&&site.crop(aboveFarmlandPos)){
            expedition$crop=aboveFarmlandPos.immutable();
            expedition$priorCrop=FarmWork.loaded(level,expedition$crop);
        }
    }
    @Inject(method={"tick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/npc/Villager;J)V",
            "m_6725_(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/npc/Villager;J)V"},
            at=@At("RETURN"),require=1,remap=false)
    private void expedition$workEnd(ServerLevel level,Villager farmer,long time,CallbackInfo ci){
        if(expedition$priorCrop!=null)FarmWork.observe(farmer,expedition$priorCrop,FarmWork.loaded(level,expedition$crop),level.getGameTime());
        expedition$crop=null;expedition$priorCrop=null;
    }
}
