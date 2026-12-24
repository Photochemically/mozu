package dev.expedition.bridge.worldgen;

import com.google.gson.JsonObject;
import dev.expedition.bridge.city.CityPlan;
import dev.expedition.bridge.content.wda.CityFootprint;
import dev.expedition.bridge.domain.NaturalEntryPlan;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.phys.AABB;

/** One loaded chunk and its real references. The settlement exception never applies to manual or roof doors. */
public final class SettlementSite {
    private SettlementSite(){}
    enum Land { VILLAGE,CITY,WILD,BUILDING,OTHER_STRUCTURE,UNRESOLVED }
    record Survey(Land land,CityPlan.Column column,List<BoundingBox> pieces,Long waitFor){
        Survey{pieces=List.copyOf(pieces);}
        boolean possible(){return land==Land.CITY||land==Land.VILLAGE||land==Land.WILD;}
    }
    static Survey survey(ServerLevel level,LevelChunk chunk,CityPlan.Column column){
        var registry=level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        List<BoundingBox> pieces=new ArrayList<>();
        for(var ref:chunk.getAllReferences().entrySet()){
            if(ref.getValue().isEmpty())continue;
            if(!SettlementReserve.village(registry,ref.getKey()))
                return new Survey(Land.OTHER_STRUCTURE,column,List.of(),null);
            for(long packed:ref.getValue()){
                var home=level.getChunkSource().getChunkNow(ChunkPos.getX(packed),ChunkPos.getZ(packed));
                if(home==null)return new Survey(Land.UNRESOLVED,column,List.of(),packed);
                var start=home.getStartForStructure(ref.getKey());
                if(start==null||!start.isValid()||start.getChunkPos().toLong()!=packed
                        ||start.getStructure()!=ref.getKey()||start.getPieces().isEmpty())
                    return new Survey(Land.OTHER_STRUCTURE,column,List.of(),null);
                for(var p:start.getPieces())pieces.add(p.getBoundingBox());
            }
        }
        return new Survey(classify(column,!pieces.isEmpty()),column,pieces,null);
    }
    static Land classify(CityPlan.Column column,boolean village){
        if(column==null)return Land.UNRESOLVED;
        if(column.footprint()!=null)return Land.BUILDING;
        if(village)return Land.VILLAGE;
        return column.city()?Land.CITY:Land.WILD;
    }
    // A real piece must be nearby at ground level. Protect roads and the full footprint of every
    // house and meeting point, even for terrain-matching paths with an approximate bounding Y.
    static boolean villageEdge(List<BoundingBox> pieces,BlockPos feet){
        boolean local=false;
        for(var piece:pieces){
            int dx=Math.max(0,Math.max(piece.minX()-feet.getX(),feet.getX()-piece.maxX()));
            int dz=Math.max(0,Math.max(piece.minZ()-feet.getZ(),feet.getZ()-piece.maxZ()));
            int gap=Math.max(dx,dz);
            if(gap<=3)return false;
            if(gap<=12&&feet.getY()>=piece.minY()-6&&feet.getY()<=piece.maxY()+6)local=true;
        }
        return local;
    }
    static boolean setback(int x,int z){
        // A footway on an edge, never through a junction or in the carriageway.
        return Math.min(x&15,15-(x&15))<=3||Math.min(z&15,15-(z&15))<=3;
    }
    static boolean geometry(Survey survey,BlockPos pos){
        var col=survey.column();
        if(!survey.possible()||col==null||col.footprint()!=null||col.chunkX()!=(pos.getX()>>4)
                ||col.chunkZ()!=(pos.getZ()>>4))return false;
        int x=pos.getX()&15,z=pos.getZ()&15;
        if(x<2||x>13||z<2||z>13)return false;
        if(survey.land()==Land.VILLAGE&&!villageEdge(survey.pieces(),pos))return false;
        if(!col.city())return true;
        if(pos.getY()<col.ground()||pos.getY()>col.ground()+2||col.highwayX()!=null||col.highwayZ()!=null)return false;
        return switch(col.at(pos.getY())){
            case STREET -> setback(x,z);
            case PARK,CITY_OPEN -> col.surface()!=CityPlan.Ground.UNKNOWN;
            default -> false;
        };
    }
    private static boolean utility(net.minecraft.world.level.block.state.BlockState state){
        var b=state.getBlock();
        return state.hasBlockEntity()||state.is(BlockTags.BEDS)||state.is(BlockTags.RAILS)
                ||state.is(BlockTags.DOORS)||state.is(BlockTags.CROPS)||state.is(BlockTags.SAPLINGS)
                ||state.is(Blocks.FARMLAND)||state.is(Blocks.DIRT_PATH)||state.is(Blocks.COMPOSTER)
                ||state.is(Blocks.GRINDSTONE)||state.is(Blocks.SMITHING_TABLE)||state.is(Blocks.FLETCHING_TABLE)
                ||state.is(Blocks.CARTOGRAPHY_TABLE)||state.is(Blocks.STONECUTTER)||state.is(Blocks.LOOM)
                ||state.is(Blocks.CAULDRON)||state.is(Blocks.CRAFTING_TABLE)||state.is(Blocks.COBWEB)
                ||!state.getFluidState().isEmpty()||b instanceof BasePressurePlateBlock||b instanceof ButtonBlock
                ||state.isSignalSource();
    }
    static BlockPos locate(ServerLevel level,LevelChunk chunk,Survey survey,int x,int z){
        if(!survey.possible()||chunk.getPos().x!=(x>>4)||chunk.getPos().z!=(z>>4))return null;
        var pos=new BlockPos(x,chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x&15,z&15)+1,z);
        if(!geometry(survey,pos)||NaturalEntranceSite.terrain(level,pos)!=NaturalEntranceSite.Check.OK)return null;
        // All probes remain in the resident chunk. No clearing vegetation or breaking machines.
        for(int dx=-2;dx<=2;dx++)for(int dz=-2;dz<=2;dz++){
            for(int dy=-1;dy<=2;dy++){
                var p=pos.offset(dx,dy,dz);
                var state=chunk.getBlockState(p);
                if(utility(state))return null;
                if(dy<0&&survey.land()==Land.VILLAGE&&Math.abs(dx)<=1&&Math.abs(dz)<=1
                        &&!state.is(Blocks.GRASS_BLOCK)&&!state.is(Blocks.DIRT)&&!state.is(Blocks.COARSE_DIRT)
                        &&!state.is(Blocks.SAND)&&!state.is(Blocks.SNOW_BLOCK)&&!state.is(Blocks.PODZOL))return null;
            }
        }
        return level.getEntities((net.minecraft.world.entity.Entity)null,new AABB(pos).inflate(1,0,1).expandTowards(0,2,0),
                e->e.isAlive()&&!e.isSpectator()).isEmpty()?pos:null;
    }
    /** Fail closed at the actual write, including stale references or a changed catalog. */
    public static boolean recheck(ServerLevel level,BlockPos pos,NaturalEntryPlan.Candidate c){
        if(!TowerRouting.settlements(level))return false;
        var data=ExpeditionSavedData.existing(level.getServer());
        if(data==null||data.naturalPolicy()==null||!data.naturalPolicy().settlements()
                ||!data.naturalAttempted(c.id())||data.nearby(c.dimension(),c.x(),c.z(),data.naturalPolicy().minDistance()))return false;
        var plan=new NaturalEntryPlan(level.getSeed(),data.naturalPolicy());
        if(plan.chunk(c.chunkX(),c.chunkZ()).stream().noneMatch(base->base.id().equals(c.id())&&plan.surfaceOptions(base).contains(c)))return false;
        var chunk=level.getChunkSource().getChunkNow(c.chunkX(),c.chunkZ());
        if(chunk==null)return false;
        var s=survey(level,chunk,CityFootprint.survey(level,c.chunkX(),c.chunkZ()).column());
        return (s.land()!=Land.WILD||NaturalEntryPlan.wildernessTicket(c))&&pos.equals(locate(level,chunk,s,c.x(),c.z()));
    }

    // Only compare shared references. A village's large enclosing box alone is not a collision.
    private static String overlap(ServerLevel level,LevelChunk chunk,net.minecraft.core.Registry<Structure> registry){
        List<BoundingBox> village=new ArrayList<>(),farm=new ArrayList<>();
        for(var e:chunk.getAllReferences().entrySet()){
            boolean isVillage=SettlementReserve.village(registry,e.getKey());
            if(!isVillage&&!SettlementReserve.FARM.equals(String.valueOf(registry.getKey(e.getKey()))))continue;
            for(long key:e.getValue()){
                var home=level.getChunkSource().getChunkNow(ChunkPos.getX(key),ChunkPos.getZ(key));
                if(home==null)return "UNLOADED";
                var start=home.getStartForStructure(e.getKey());
                if(start==null||!start.isValid()||start.getChunkPos().toLong()!=key||start.getPieces().isEmpty())return "INVALID";
                for(var p:start.getPieces())(isVillage?village:farm).add(p.getBoundingBox());
            }
        }
        return farm.stream().anyMatch(b->FarmSeparation.conflict(b,village))?"CONFLICT":"CLEAR";
    }
    static JsonObject describe(ServerLevel level,LevelChunk chunk){
        var row=new JsonObject();
        var refs=level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        int villages=0,farms=0,others=0;
        for(var entry:chunk.getAllReferences().entrySet()){
            int n=entry.getValue().size();
            if(SettlementReserve.village(refs,entry.getKey()))villages+=n;
            else if(SettlementReserve.FARM.equals(String.valueOf(refs.getKey(entry.getKey()))))farms+=n;
            else others+=n;
        }
        if(villages>0&&farms>0)row.addProperty("overlap",overlap(level,chunk,refs));
        row.addProperty("villages",villages);row.addProperty("farms",farms);row.addProperty("other",others);
        return row;
    }
}
