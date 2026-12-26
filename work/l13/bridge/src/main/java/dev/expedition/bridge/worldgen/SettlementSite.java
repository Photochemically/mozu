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
        boolean settled(){return land==Land.CITY||land==Land.VILLAGE;}
        boolean possible(){return settled()||land==Land.WILD;}
    }
    static boolean foreign(ServerLevel level,LevelChunk chunk){
        if(chunk.getAllReferences().isEmpty())return false;
        var registry=level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for(var ref:chunk.getAllReferences().entrySet())
            if(!ref.getValue().isEmpty()&&!SettlementReserve.village(registry,ref.getKey()))return true;
        return false;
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
        var land=classify(column,!pieces.isEmpty());
        // A village reference still excludes wilderness when none of its pieces
        // are in range. Only trim the work done per pad, never change its land.
        if(land==Land.VILLAGE)pieces.removeIf(box->!inRange(chunk.getPos(),box));
        return new Survey(land,column,pieces,null);
    }
    static boolean inRange(ChunkPos at,BoundingBox box){
        int x=at.getMinBlockX(),z=at.getMinBlockZ();
        return box.intersects(x+2-12,z+2-12,x+13+12,z+13+12);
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
        int sides=0;
        for(var piece:pieces){
            int dx=Math.max(0,Math.max(piece.minX()-feet.getX(),feet.getX()-piece.maxX()));
            int dz=Math.max(0,Math.max(piece.minZ()-feet.getZ(),feet.getZ()-piece.maxZ()));
            int gap=Math.max(dx,dz);
            if(gap<=3)return false;
            if(gap<=12&&feet.getY()>=piece.minY()-6&&feet.getY()<=piece.maxY()+6){
                local=true;
                // Leave narrow passages between opposite houses or paths untouched.
                if(gap<=6){
                    if(dz<=1)sides|=feet.getX()<piece.minX()?1:2;
                    if(dx<=1)sides|=feet.getZ()<piece.minZ()?4:8;
                    if((sides&3)==3||(sides&12)==12)return false;
                }
            }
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
        return state.hasBlockEntity()||net.minecraft.world.entity.ai.village.poi.PoiTypes.hasPoi(state)
                ||state.is(BlockTags.FIRE)||state.is(BlockTags.FENCES)||state.is(BlockTags.WALLS)||state.is(BlockTags.FENCE_GATES)
                ||state.is(Blocks.SWEET_BERRY_BUSH)||state.is(Blocks.WITHER_ROSE)||state.is(Blocks.POINTED_DRIPSTONE)
                ||state.is(Blocks.IRON_BARS)||state.is(Blocks.POWDER_SNOW)||state.is(Blocks.CACTUS)
                ||state.is(Blocks.MAGMA_BLOCK)||b instanceof CampfireBlock||state.is(Blocks.REDSTONE_WIRE)||state.is(BlockTags.BEDS)||state.is(BlockTags.RAILS)
                ||state.is(BlockTags.DOORS)||state.is(BlockTags.CROPS)||state.is(BlockTags.SAPLINGS)
                ||state.is(Blocks.FARMLAND)||state.is(Blocks.DIRT_PATH)||state.is(Blocks.COMPOSTER)
                ||state.is(Blocks.GRINDSTONE)||state.is(Blocks.SMITHING_TABLE)||state.is(Blocks.FLETCHING_TABLE)
                ||state.is(Blocks.CARTOGRAPHY_TABLE)||state.is(Blocks.STONECUTTER)||state.is(Blocks.LOOM)
                ||state.is(Blocks.CAULDRON)||state.is(Blocks.CRAFTING_TABLE)||state.is(Blocks.COBWEB)
                ||!state.getFluidState().isEmpty()||b instanceof BasePressurePlateBlock||b instanceof ButtonBlock
                ||state.isSignalSource();
    }
    static boolean lane(int dx,int dz,int facing){
        return (facing&1)==0?dx==0:dz==0;
    }
    static boolean clear(boolean center,boolean settlement,boolean air,boolean grass){
        return air||(!center&&settlement&&grass);
    }
    enum Rejection { GEOMETRY,HEIGHT,BORDER,FLOOR,RIM,VILLAGE_FLOOR,UTILITY,SPACE,LANE,OCCUPIED,NEARBY,RESERVED,WAIT,OK }
    // Per synchronous selection only. Adjacent pads may share 20 of their 25 columns.
    // Do not retain level, blocks or players in the session or reuse samples at write time.
    record Tile(boolean solid,boolean natural,boolean utility,boolean air,boolean walkable){}
    static Rejection inspect(Tile value,Land land,int dx,int dz,int facing){
        boolean inner=Math.abs(dx)<=1&&Math.abs(dz)<=1;
        if(value.utility())return Rejection.UTILITY;
        if(!value.solid())return inner?Rejection.FLOOR:Rejection.RIM;
        if(inner&&land==Land.VILLAGE&&!value.natural())return Rejection.VILLAGE_FLOOR;
        // Villagers need two side lanes around the door, whichever way it opens.
        boolean crossing=land==Land.VILLAGE&&(Math.abs(dx)<=1||Math.abs(dz)<=1);
        if((inner||crossing||lane(dx,dz,facing))&&!clear(dx==0&&dz==0,
                land==Land.VILLAGE||land==Land.CITY||land==Land.WILD,value.air(),value.walkable()))
            return inner?Rejection.SPACE:Rejection.LANE;
        return Rejection.OK;
    }
    // Reject only positions whose X/Z makes villageEdge impossible at ANY
    // elevation. A positive bit never replaces the Y, junction or floor checks.
    static final class VillageMask {
        private final int[] rows=new int[16];
        private final int x,z;
        private final boolean empty;
        VillageMask(ChunkPos chunk,List<BoundingBox> pieces){
            x=chunk.getMinBlockX();z=chunk.getMinBlockZ();
            for(var piece:pieces)fill(piece,12,true);
            for(var piece:pieces)fill(piece,3,false);
            int any=0;
            for(int row:rows)any|=row;
            empty=any==0;
        }
        private void fill(BoundingBox piece,int radius,boolean include){
            int left=Math.max(2,piece.minX()-x-radius),right=Math.min(13,piece.maxX()-x+radius);
            if(left>right)return;
            int mask=(2<<right)-(1<<left);
            int end=Math.min(13,piece.maxZ()-z+radius);
            for(int i=Math.max(2,piece.minZ()-z-radius);i<=end;i++)
                rows[i]=include?rows[i]|mask:rows[i]&~mask;
        }
        boolean possible(int px,int pz){
            int dx=px-x,dz=pz-z;
            return dx>=2&&dx<=13&&dz>=2&&dz<=13&&(rows[dz]&(1<<dx))!=0;
        }
        boolean empty(){return empty;}
    }
    enum Step { CHECK, SKIP, STOP }
    static final class Infill {
        int tried,clipped;
        boolean capped;
        Step next(boolean extra,boolean possible){
            if(extra&&tried>=NaturalEntryPlan.INFILL_CHECKS){capped=true;return Step.STOP;}
            if(!possible){
                if(extra)clipped++;
                return Step.SKIP;
            }
            if(extra)tried++;
            return Step.CHECK;
        }
    }
    static final class Probe {
        private final ServerLevel level;
        private final LevelChunk chunk;
        private final Survey survey;
        private final Tile[] tiles=new Tile[256];
        private final EnumMap<Rejection,Integer> attempts=new EnumMap<>(Rejection.class);
        private final int[] sampledY=new int[256];
        private int reads,hits,clipped;
        private VillageMask mask;
        // Lazy: a successful primary site and the independent write recheck
        // never pay to prepare alternatives.
        boolean alternatives(){
            if(survey.land()!=Land.VILLAGE)return true;
            if(mask==null)mask=new VillageMask(chunk.getPos(),survey.pieces());
            return !mask.empty();
        }
        private final Infill infill=new Infill();
        Step next(NaturalEntryPlan.Candidate base,NaturalEntryPlan.Candidate candidate){
            var step=infill.next(NaturalEntryPlan.infill(base,candidate),
                    mask==null||mask.possible(candidate.x(),candidate.z()));
            if(step==Step.SKIP){clipped++;note(Rejection.GEOMETRY);}
            return step;
        }
        Probe(ServerLevel level,LevelChunk chunk,Survey survey){
            this.level=level;this.chunk=chunk;this.survey=survey;
        }
        void note(Rejection reason){attempts.merge(reason,1,Integer::sum);}
        Evidence evidence(){return new Evidence(Map.copyOf(attempts),reads,hits,clipped,mask!=null&&mask.empty(),
                infill.tried,infill.clipped,infill.capped);}
        private Tile tile(BlockPos pos){
            int key=((pos.getX()&15)<<4)|(pos.getZ()&15);
            if(tiles[key]!=null&&sampledY[key]==pos.getY()){hits++;return tiles[key];}
            sampledY[key]=pos.getY();
            reads++;
            var below=pos.below();
            var floor=chunk.getBlockState(below);
            boolean solid=!(floor.getBlock() instanceof FallingBlock)&&!floor.is(BlockTags.LEAVES)
                    &&floor.isFaceSturdy(level,below,net.minecraft.core.Direction.UP)&&floor.isCollisionShapeFullBlock(level,below);
            boolean natural=floor.is(Blocks.GRASS_BLOCK)||floor.is(Blocks.DIRT)||floor.is(Blocks.COARSE_DIRT)
                    ||floor.is(Blocks.SNOW_BLOCK)||floor.is(Blocks.PODZOL);
            boolean blocked=utility(floor),empty=true,walkable=true;
            for(int dy=0;dy<3;dy++){
                var state=chunk.getBlockState(pos.above(dy));
                if(state.isAir())continue;
                blocked|=utility(state);
                empty=false;
                walkable&=state.is(Blocks.GRASS)||state.is(Blocks.TALL_GRASS)||state.is(Blocks.FERN);
            }
            return tiles[key]=new Tile(solid,natural,blocked,empty,walkable);
        }
        BlockPos locate(NaturalEntryPlan.Candidate c){
            int x=c.x(),z=c.z();
            if(!survey.possible()||chunk.getPos().x!=c.chunkX()||chunk.getPos().z!=c.chunkZ())return refuse(Rejection.GEOMETRY);
            var pos=new BlockPos(x,chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x&15,z&15)+1,z);
            if(!geometry(survey,pos))return refuse(Rejection.GEOMETRY);
            if(pos.getY()<=level.getMinBuildHeight()||pos.getY()+2>=level.getMaxBuildHeight())return refuse(Rejection.HEIGHT);
            if(!level.getWorldBorder().isWithinBounds(pos.offset(-2,0,-2))
                    ||!level.getWorldBorder().isWithinBounds(pos.offset(2,0,2)))return refuse(Rejection.BORDER);
            // Reject a bad footing or occupied doorway before scanning the outer ring.
            for(int ring=0;ring<=2;ring++)for(int dx=-ring;dx<=ring;dx++)for(int dz=-ring;dz<=ring;dz++){
                if(Math.max(Math.abs(dx),Math.abs(dz))!=ring)continue;
                var value=tile(pos.offset(dx,0,dz));
                var reason=inspect(value,survey.land(),dx,dz,c.facing());
                if(reason!=Rejection.OK)return refuse(reason);
            }
            int rx=(c.facing()&1)==1?2:1,rz=3-rx;
            var bounds=new AABB(pos).inflate(rx,0,rz).expandTowards(0,2,0);
            if(!level.getEntities((net.minecraft.world.entity.Entity)null,bounds,e->e.isAlive()&&!e.isSpectator()).isEmpty())
                return refuse(Rejection.OCCUPIED);
            return pos;
        }
        private BlockPos refuse(Rejection why){note(why);return null;}
    }
    record Evidence(Map<Rejection,Integer> attempts,int reads,int hits,int clipped,boolean sealed,int extraTried,int extraClipped,boolean capped){
        Evidence(Map<Rejection,Integer> attempts,int reads,int hits){this(attempts,reads,hits,0,false,0,0,false);}
    }
    static boolean belongs(NaturalEntryPlan plan,Survey district,NaturalEntryPlan.Candidate base,NaturalEntryPlan.Candidate actual){
        if(!district.possible()||!base.id().equals(actual.id())
                ||!district.settled()&&!NaturalEntryPlan.wildernessTicket(base))return false;
        return plan.surfaceOptions(base).contains(actual)
                ||(district.settled()?plan.settlementPads(base):plan.wildernessPads(base)).contains(actual);
    }
    /** Fail closed at the actual write, including stale references or a changed catalog. */
    public static boolean recheck(ServerLevel level,BlockPos pos,NaturalEntryPlan.Candidate c){
        if(!TowerRouting.settlements(level))return false;
        var data=ExpeditionSavedData.existing(level.getServer());
        if(data==null||data.naturalPolicy()==null||!data.naturalPolicy().settlements()
                ||!data.naturalAttempted(c.id())||data.nearby(c.dimension(),c.x(),c.z(),data.naturalPolicy().minDistance()))return false;
        var plan=new NaturalEntryPlan(level.getSeed(),data.naturalPolicy());
        var priority=new dev.expedition.bridge.city.RoofPriority();
        if(priority.check(c.x(),c.z(),plan.policy().minDistance(),data.roofs(),data.roofCoverage()::seen)
                !=dev.expedition.bridge.city.RoofPriority.Result.CLEAR)return false;
        var chunk=level.getChunkSource().getChunkNow(c.chunkX(),c.chunkZ());
        if(chunk==null)return false;
        var s=survey(level,chunk,CityFootprint.survey(level,c.chunkX(),c.chunkZ()).column());
        return s.possible()&&(s.settled()||NaturalEntryPlan.wildernessTicket(c))
                &&plan.chunk(c.chunkX(),c.chunkZ()).stream().anyMatch(base->belongs(plan,s,base,c))
                &&pos.equals(new Probe(level,chunk,s).locate(c));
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
                for(var p:start.getPieces())(isVillage?village:farm).add(isVillage?FarmSeparation.protectedBox(p):p.getBoundingBox());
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
