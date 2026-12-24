package dev.expedition.bridge.worldgen;

import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.tags.StructureTags;
import java.util.function.BiPredicate;

/** Read the worker's supplied region only. Never query the live chunk cache or cache a region in LC. */
public final class SettlementReserve {
    private SettlementReserve(){}
    static final String FARM="born_in_chaos_v1:farm";
    static boolean village(net.minecraft.core.Registry<Structure> registry,Structure s){
        return registry.getResourceKey(s).flatMap(registry::getHolder)
                .map(h->h.is(StructureTags.VILLAGE)).orElse(false);
    }
    static boolean protects(String id,boolean village){
        return village||FARM.equals(id);
    }
    static boolean near(int x,int z,BiPredicate<Integer,Integer> occupied){
        for(int i=-1;i<=1;i++)for(int j=-1;j<=1;j++)
            if((i!=0||j!=0)&&occupied.test(x+i,z+j))return true;
        return false;
    }
    private static String protection(WorldGenRegion region,ChunkAccess chunk){
        if(chunk==null||chunk.getAllReferences().isEmpty())return null;
        var registry=region.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for(var ref:chunk.getAllReferences().entrySet()){
            if(ref.getValue().isEmpty())continue;
            var id=registry.getKey(ref.getKey());
            if(id!=null&&protects(id.toString(),village(registry,ref.getKey())))return id.toString();
        }
        return null;
    }
    private static ChunkAccess existing(WorldGenRegion region,int x,int z){
        return region.getChunk(x,z,ChunkStatus.STRUCTURE_REFERENCES,false);
    }
    public static boolean buffer(WorldGenRegion region,ChunkAccess chunk){
        if(chunk==null||!TowerRouting.settlements(region.getLevel()))return false;
        if(protection(region,chunk)!=null)return true;
        var at=chunk.getPos();
        return near(at.x,at.z,(x,z)->{
            var id=protection(region,existing(region,x,z));
            if(id==null)return false;
            var audit=TowerRouting.audit(region.getLevel().getServer());
            if(audit!=null)audit.districts.buffer(at.toLong(),x,z,id);
            return true;
        });
    }
    public static boolean direct(WorldGenRegion region){
        var world=region.getLevel();
        if(!TowerRouting.settlements(world))return false;
        var at=region.getCenter();
        var id=protection(region,existing(region,at.x,at.z));
        if(id==null)return false;
        var audit=TowerRouting.audit(world.getServer());
        if(audit!=null)audit.districts.preserved(at.toLong(),id);
        return true;
    }
}
