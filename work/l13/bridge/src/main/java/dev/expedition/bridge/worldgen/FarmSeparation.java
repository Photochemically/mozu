package dev.expedition.bridge.worldgen;

import java.util.*;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

/** STRUCTURE_STARTS neighbors cannot be read here. Derive nearby village draws from this
 * generator's placement grid and seed. Generate only in-memory plans, never place or register them. */
public final class FarmSeparation {
    private FarmSeparation(){}
    private static final ThreadLocal<Boolean> PREVIEW=new ThreadLocal<>();
    public static boolean previewing(){return Boolean.TRUE.equals(PREVIEW.get());}
    public static boolean isFarm(StructureSet.StructureSelectionEntry entry){
        return entry.structure().unwrapKey().map(id->SettlementReserve.FARM.equals(id.location().toString())).orElse(false);
    }
    // Vanilla villages use a center offset, 80 block max range, and terrain-matching paths.
    // No shifted C1 references beyond the generator's eight-chunk search.
    static final int SEARCH=5, LIMIT=24, VILLAGE_REACH=9;
    static boolean fits(ChunkPos home,BoundingBox b){
        return (b.minX()>>4)>=home.x-8&&(b.maxX()>>4)<=home.x+8
                &&(b.minZ()>>4)>=home.z-8&&(b.maxZ()>>4)<=home.z+8;
    }
    // Terrain-matching village roads are projected per column, so the stored
    // start height cannot exclude a path on a steep slope. Never mutate a live box.
    static BoundingBox projection(BoundingBox box,boolean terrain){
        return terrain?new BoundingBox(box.minX(),-1_000_000,box.minZ(),box.maxX(),1_000_000,box.maxZ()):box;
    }
    static BoundingBox protectedBox(StructurePiece piece){
        return projection(piece.getBoundingBox(),piece instanceof PoolElementStructurePiece p
                &&p.getElement().getProjection()==net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool.Projection.TERRAIN_MATCHING);
    }
    static boolean conflict(BoundingBox farm,List<BoundingBox> pieces){
        for(var p:pieces)if(p.intersects(farm.minX()-2,farm.minZ()-2,farm.maxX()+2,farm.maxZ()+2)
                &&farm.minY()<=p.maxY()+6&&p.minY()<=farm.maxY()+6)return true;
        return false;
    }
    private static final List<ChunkPos> OFFSETS=offsets();
    private static List<ChunkPos> offsets(){
        var out=new ArrayList<ChunkPos>();
        for(int dx=-SEARCH;dx<=SEARCH;dx++)for(int dz=-SEARCH;dz<=SEARCH;dz++)
            if(dx!=0||dz!=0)out.add(new ChunkPos(dx,dz));
        out.sort(Comparator.comparingInt(p->p.x*p.x+p.z*p.z));
        return List.copyOf(out);
    }
    static List<ChunkPos> alternatives(ChunkPos origin){
        return new AbstractList<>(){
            public int size(){return OFFSETS.size();}
            public ChunkPos get(int index){
                var offset=OFFSETS.get(index);
                return new ChunkPos(origin.x+offset.x,origin.z+offset.z);
            }
        };
    }
    // Exact index for the 3x3 anchor prefilter. Test the rotated footprint again
    // after planning. Negative coordinates use floor division, never truncation.
    static final class Anchors {
        private static final int SIDE=2*SEARCH+1;
        private final int firstX,firstZ;
        private final BitSet busy=new BitSet(SIDE*SIDE);
        Anchors(ChunkPos home,List<BoundingBox> pieces){
            firstX=home.x-SEARCH;firstZ=home.z-SEARCH;
            for(var p:pieces){
                int x0=Math.max(0,((p.minX()+14)>>4)-firstX),x1=Math.min(SIDE-1,((p.maxX()+1)>>4)-firstX);
                int z0=Math.max(0,((p.minZ()+14)>>4)-firstZ),z1=Math.min(SIDE-1,((p.maxZ()+1)>>4)-firstZ);
                if(z0>z1)continue;
                for(int x=x0;x<=x1;x++)busy.set(x*SIDE+z0,x*SIDE+z1+1);
            }
        }
        boolean occupied(ChunkPos candidate){
            int x=candidate.x-firstX,z=candidate.z-firstZ;
            return x<0||z<0||x>=SIDE||z>=SIDE||busy.get(x*SIDE+z);
        }
    }
    static int range(ChunkPos a,ChunkPos b){
        return Math.max(Math.abs(a.x-b.x),Math.abs(a.z-b.z));
    }
    // The original C1 grid can have two valid starts only seven chunks apart. Reserve
    // disjoint search areas even if both villages force relocation concurrently.
    static boolean owns(ChunkPos home,ChunkPos target,List<ChunkPos> others){
        for(var other:others)if(range(home,target)+3>range(other,target))return false;
        return true;
    }
    static List<ChunkPos> neighbors(ChunkGeneratorStructureState state,ChunkPos pos,long seed){
        int radius=2*SEARCH+3;
        var homes=new ArrayList<ChunkPos>();
        for(var holder:state.possibleStructureSets()){
            if(holder.unwrapKey().filter(k->SettlementReserve.FARM.equals(k.location().toString())).isEmpty()
                    ||!(holder.value().placement() instanceof RandomSpreadStructurePlacement grid)||grid.spacing()<16)continue;
            int size=grid.spacing();
            for(int x=Math.floorDiv(pos.x-radius,size);x<=Math.floorDiv(pos.x+radius,size);x++)
                for(int z=Math.floorDiv(pos.z-radius,size);z<=Math.floorDiv(pos.z+radius,size);z++){
                    var home=grid.getPotentialStructureChunk(seed,x*size,z*size);
                    if(!pos.equals(home)&&range(pos,home)<=radius)homes.add(home);
                }
        }
        return homes;
    }
    private static boolean known(StructureStart start){
        if(!(start.getStructure() instanceof JigsawStructure)||start.getPieces().size()!=1
                ||!(start.getPieces().get(0) instanceof PoolElementStructurePiece p)
                ||!(p.getElement() instanceof CareerPiece c)||!"born_in_chaos_v1:mini_ferma".equals(c.expedition$templateKey()))return false;
        var b=p.getBoundingBox();
        return b.getYSpan()==10&&Math.min(b.getXSpan(),b.getZSpan())==13&&Math.max(b.getXSpan(),b.getZSpan())==18;
    }
    private record Context(ChunkGenerator generator,RegistryAccess registry,RandomState random,
                           StructureTemplateManager templates,long seed,ChunkAccess chunk,VillagePreviews previews){
        StructureStart plan(Structure structure,ChunkPos target){
            return structure.generate(registry,generator,generator.getBiomeSource(),random,templates,seed,
                    target,0,chunk,structure.biomes()::contains);
        }
        List<BoundingBox> preview(StructureSet set,ChunkPos home){
            var boxes=new ArrayList<BoundingBox>();
            // A union also covers biome boundaries where two center templates are legal.
            for(var e:set.structures()){
                var key=e.structure().unwrapKey().orElse(null);
                if(key==null||!key.location().getNamespace().equals("minecraft")
                        ||!key.location().getPath().startsWith("village_")
                        ||!(e.structure().value() instanceof JigsawStructure village))continue;
                var start=plan(village,home);
                if(start.isValid())for(var piece:start.getPieces())boxes.add(protectedBox(piece));
            }
            return boxes;
        }
        List<BoundingBox> villages(ChunkGeneratorStructureState state,ChunkPos pos,int inner,int radius){
            var boxes=new ArrayList<BoundingBox>();
            for(var holder:state.possibleStructureSets()){
                if(!holder.is(BuiltinStructureSets.VILLAGES))continue;
                var set=holder.value();
                if(!(set.placement() instanceof RandomSpreadStructurePlacement grid)||grid.spacing()<24)continue;
                int size=grid.spacing();
                for(int x=Math.floorDiv(pos.x-radius,size);x<=Math.floorDiv(pos.x+radius,size);x++)
                    for(int z=Math.floorDiv(pos.z-radius,size);z<=Math.floorDiv(pos.z+radius,size);z++){
                        var home=grid.getPotentialStructureChunk(seed,x*size,z*size);
                        int range=Math.max(Math.abs(home.x-pos.x),Math.abs(home.z-pos.z));
                        if(range<=inner||range>radius||!grid.isStructureChunk(state,home.x,home.z))continue;
                        var plans=previews==null?preview(set,home):previews.nearby(home.toLong(),()->preview(set,home));
                        boxes.addAll(plans);
                    }
            }
            return boxes;
        }
    }
    public static StructureStart fit(ServerLevel level,ChunkGenerator generator,RegistryAccess registry,RandomState random,
            StructureTemplateManager templates,long seed,ChunkAccess chunk,ChunkPos pos,StructureStart farm){
        if(previewing()||!known(farm)||level.getSeed()!=seed||level.getChunkSource().getGenerator()!=generator
                ||!pos.equals(farm.getChunkPos())||!pos.equals(chunk.getPos()))return farm;
        var context=new Context(generator,registry,random,templates,seed,chunk,TowerRouting.previews(level.getServer()));
        var audit=TowerRouting.audit(level.getServer());
        PREVIEW.set(true);
        try{
            var state=level.getChunkSource().getGeneratorState();
            var pieces=context.villages(state,pos,-1,VILLAGE_REACH);
            if(!conflict(farm.getPieces().get(0).getBoundingBox(),pieces))return farm;
            pieces.addAll(context.villages(state,pos,VILLAGE_REACH,VILLAGE_REACH+SEARCH));
            var otherFarms=neighbors(state,pos,seed);
            var occupied=new Anchors(pos,pieces);
            int tries=0;
            for(var alt:alternatives(pos)){
                if(!owns(pos,alt,otherFarms))continue;
                // Skip sites embedded in development before spending another biome/terrain query.
                if(occupied.occupied(alt))continue;
                if(tries>=LIMIT)break;
                tries++;
                var moved=context.plan(farm.getStructure(),alt);
                if(!moved.isValid()||!known(moved)||!fits(pos,moved.getBoundingBox())
                        ||conflict(moved.getPieces().get(0).getBoundingBox(),pieces))continue;
                if(audit!=null)audit.districts.farm(pos,alt,tries);
                // Keep exactly one start at its original random-spread address, with the complete
                // alternative plan (including its own surface projection and orientation).
                return new StructureStart(farm.getStructure(),pos,farm.getReferences(),new PiecesContainer(moved.getPieces()));
            }
            // Never install a phantom reference or cut away the village to squeeze a farm in.
            if(audit!=null)audit.districts.farm(pos,null,tries);
            return StructureStart.INVALID_START;
        } finally {PREVIEW.remove();}
    }
}
