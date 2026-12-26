package dev.expedition.bridge.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** The C1 exemption follows its real, possibly shifted piece. It is never a
 * chunk-wide sanctuary. Missing references, unloaded starts and disused plots
 * keep vanilla behavior. Neither path acquires a chunk ticket or repairs blocks. */
public final class FarmProtection {
    private static final ResourceLocation FARM=java.util.Objects.requireNonNull(ResourceLocation.tryParse(SettlementReserve.FARM));

    static boolean eligible(MobSpawnType source,MobCategory category){
        return source==MobSpawnType.NATURAL && category==MobCategory.MONSTER;
    }
    static boolean protects(FarmSite site,BlockPos pos,boolean soil,boolean station,boolean water){
        return station&&water&&(soil?site.crop(pos.above()):site.workingArea(pos));
    }
    private static FarmSite find(ServerLevel level,BlockPos pos,boolean soil){
        if(level.dimension()!=Level.OVERWORLD||!TowerRouting.active()||!level.getServer().isSameThread())return null;
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if(chunk==null||chunk.getAllReferences().isEmpty())return null;
        var registry=level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        var structure=registry.get(FARM);
        if(structure==null)return null;
        var refs=chunk.getReferencesForStructure(structure);
        if(refs.isEmpty()||!TowerRouting.settlements(level))return null;
        FarmSite found=null;
        for(long ref:refs){
            var origin=level.getChunkSource().getChunkNow(ChunkPos.getX(ref),ChunkPos.getZ(ref));
            if(origin==null)return null;
            var start=origin.getStartForStructure(structure);
            if(start==null||!start.isValid()||start.getStructure()!=structure||start.getChunkPos().toLong()!=ref
                    ||!FarmSeparation.known(start))return null;
            var piece=(PoolElementStructurePiece)start.getPieces().get(0);
            if(!piece.getBoundingBox().isInside(pos))continue;
            var site=new FarmSite(piece.getPosition(),piece.getRotation());
            var station=FarmWork.loaded(level,site.station());
            var water=FarmWork.loaded(level,site.water());
            if(!protects(site,pos,soil,station!=null&&station.is(Blocks.COMPOSTER),
                    water!=null&&water.getFluidState().is(FluidTags.WATER)))continue;
            if(found!=null&&!found.equals(site))return null;
            found=site;
        }
        return found;
    }
    @SubscribeEvent
    public void trample(BlockEvent.FarmlandTrampleEvent event){
        if(!(event.getLevel() instanceof ServerLevel level))return;
        var site=find(level,event.getPos(),true);
        if(site==null)return;
        // The event can carry the replacement state. Check the live soil.
        var live=FarmWork.loaded(level,event.getPos());
        if(live==null||!live.is(Blocks.FARMLAND))return;
        event.setCanceled(true);
        record(level,site,true);
    }
    @SubscribeEvent(priority=EventPriority.LOW)
    public void position(MobSpawnEvent.PositionCheck event){
        if(event.getResult()==Event.Result.DENY||!(event.getLevel() instanceof ServerLevel level)
                ||!eligible(event.getSpawnType(),event.getEntity().getType().getCategory()))return;
        var site=find(level,BlockPos.containing(event.getX(),event.getY(),event.getZ()),false);
        if(site==null)return;
        event.setResult(Event.Result.DENY);
        record(level,site,false);
    }
    private static void record(ServerLevel level,FarmSite site,boolean soil){
        var audit=TowerRouting.audit(level.getServer());
        if(audit!=null)audit.districts.prevented(site,soil);
    }
}
