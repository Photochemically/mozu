package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.BlockBounds;
import dev.expedition.bridge.domain.TerrainLevels;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.CarvedPumpkinBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Native template placement with a stable pre-building heightmap, even across separate ticks/chunk reloads. */
final class IslandPlacementRegion extends WorldGenRegion {
    private final ServerLevel target;
    private final BlockBounds reservation;
    private final BoundingBox clip;
    private final TerrainLevels levels;
    private final long instanceSeed;
    private final boolean voidTerrain;
    private final Consumer<Entity> afterAdded;
    private final Predicate<Entity> entityFilter;
    private ResidentPlacement residents;
    void residents(ResidentPlacement value){residents=value;}
    KayraSlices kayraSlices;
    private KayraRun kayra;
    void kayra(KayraRun run){kayra=run;kayraSlices=run.slices;}
    private SkyRun sky;
    void sky(SkyRun run){sky=run;}
    private AviaryRun aviary;
    AviarySlices aviarySlices;
    void aviary(AviaryRun run){aviary=run;aviarySlices=run.slices;}
    boolean pubFrames;
    boolean hasGallery(){return aviary!=null;}
    private boolean mineTracks;
    void mineTracks(){mineTracks=true;}
    private TechSupplyPilot supplies;
    private WdaLootRepair lootRepair;
    void observeContainers(TechSupplyPilot supplies,WdaLootRepair lootRepair){
        this.supplies=supplies;
        this.lootRepair=lootRepair;
    }
    IslandPlacementRegion(ServerLevel target,ChunkAccess center,BlockBounds reservation,BoundingBox clip,TerrainLevels levels,long seed,boolean voidTerrain,Consumer<Entity> afterAdded) {
        this(target,center,reservation,clip,levels,seed,voidTerrain,afterAdded,null);
    }
    IslandPlacementRegion(ServerLevel target,ChunkAccess center,BlockBounds reservation,BoundingBox clip,TerrainLevels levels,long seed,boolean voidTerrain,Consumer<Entity> afterAdded,Predicate<Entity> entityFilter) {
        super(target,List.of(center),ChunkStatus.FEATURES,0);
        this.afterAdded=afterAdded;
        this.entityFilter=entityFilter;
        this.target=target;this.reservation=reservation;this.clip=clip;this.levels=levels;this.instanceSeed=seed;this.voidTerrain=voidTerrain;
    }
    @Override public int getHeight(Heightmap.Types type,int x,int z) { return TerrainHeightmap.height(levels,type,voidTerrain,target.getMinBuildHeight()); }
    @Override public int getSeaLevel() { return voidTerrain?target.getMinBuildHeight():levels.waterDepth()>0?levels.firstFreeY():super.getSeaLevel(); }
    @Override public long getSeed() { return instanceSeed; }
    // Rule processors inspect complete templates before chunk clipping. Reads may cross the current chunk.
    @Override public ChunkAccess getChunk(int x,int z,ChunkStatus status,boolean create) {
        return target.getChunkSource().getChunk(x,z,ChunkStatus.FULL,create);
    }
    @Override public boolean hasChunk(int x,int z) { return target.hasChunk(x,z); }
    @Override public boolean ensureCanWrite(BlockPos pos) {
        if(!reservation.contains(pos.getX(),pos.getY(),pos.getZ()))
            throw new IllegalStateException("Native template write escaped reserved space at "+pos);
        return clip.isInside(pos);
    }
    @Override public boolean setBlock(BlockPos pos,BlockState state,int flags,int recursion) {
        if(mineTracks)state=MineRails.convert(state);
        if(!ensureCanWrite(pos))return false;
        if(sky!=null){
            if(sky.preserve(pos,state))return true;
            state=sky.convert(pos,state);
        }
        if(kayra!=null)state=kayra.convert(pos,state);
        if(aviary!=null)state=aviary.convert(pos,state);
        if(state.getBlock() instanceof CarvedPumpkinBlock){
            var decor=state;
            if(!TemplateDecor.place(target,pos,decor,()->target.setBlock(pos,decor,flags,recursion)))return false;
        }else if(!target.setBlock(pos,state,flags,recursion))return false;
        if(residents!=null)residents.wrote(pos,state);
        if(supplies!=null && supplies.materials!=null)supplies.materials.wrote(pos,state.getBlock());
        if(supplies!=null && supplies.stock!=null && (state.is(net.minecraft.world.level.block.Blocks.BREWING_STAND)
                || state.is(net.minecraft.world.level.block.Blocks.TRAPPED_CHEST)))supplies.placed(pos);
        if((supplies!=null || lootRepair!=null) && (state.is(net.minecraft.world.level.block.Blocks.CHEST)
                || state.is(net.minecraft.world.level.block.Blocks.BARREL))) {
            if(supplies!=null)supplies.placed(pos);
            if(lootRepair!=null)lootRepair.placed(pos);
        }
        return true;
    }
    @Override public boolean removeBlock(BlockPos pos,boolean moving) {
        if(!ensureCanWrite(pos) || !target.removeBlock(pos,moving))return false;
        if(residents!=null)residents.wrote(pos,null);
        if(supplies!=null && supplies.materials!=null)supplies.materials.wrote(pos,null);
        return true;
    }
    @Override public boolean destroyBlock(BlockPos pos,boolean drops,Entity entity,int recursion) {
        if(!ensureCanWrite(pos) || !target.destroyBlock(pos,drops,entity,recursion))return false;
        if(residents!=null)residents.wrote(pos,null);
        if(supplies!=null && supplies.materials!=null)supplies.materials.wrote(pos,null);
        return true;
    }
    private boolean entityInClip(Entity entity){
        if(kayra!=null && entity instanceof net.minecraft.world.entity.decoration.Painting painting)
            return ensureCanWrite(kayra.anchor(painting));
        if(aviary!=null && entity instanceof net.minecraft.world.entity.decoration.Painting painting)
            return ensureCanWrite(aviary.anchor(painting));
        return ensureCanWrite(entity.blockPosition());
    }
    @Override public boolean addFreshEntity(Entity entity) {
        if(!entityInClip(entity))return false;
        if(entityFilter!=null && !entityFilter.test(entity)){entity.discard();return true;}
        if(supplies!=null && supplies.materials!=null && supplies.materials.defer(entity,afterAdded))return true;
        if(!target.addFreshEntity(entity))return false;
        if(residents!=null)residents.accepted(entity);
        if(afterAdded!=null)afterAdded.accept(entity);
        if(supplies!=null && supplies.materials!=null)supplies.materials.accepted(entity);
        return true;
    }
    @Override public void addFreshEntityWithPassengers(Entity entity) {
        if(!entityInClip(entity))throw new IllegalStateException("Template entity outside placement chunk");
        // Passengers may cross a chunk edge with their vehicle; do not silently drop those riders.
        entity.getSelfAndPassengers().forEach(part->{
            var p=part.blockPosition();
            if(!reservation.contains(p.getX(),p.getY(),p.getZ()))
                throw new IllegalStateException("Template passenger escaped reserved space at "+p);
        });
        if(afterAdded==null && entityFilter==null && (supplies==null || supplies.materials==null)){
            target.addFreshEntityWithPassengers(entity);return;
        }
        var parts=entity.getSelfAndPassengers().toList();
        var kept=entityFilter==null?parts:parts.stream().filter(entityFilter).toList();
        if(entityFilter!=null) {
            // Removing a vehicle detaches its riders. Decide the entire group before changing it.
            var surviving=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Entity,Boolean>());
            surviving.addAll(kept);
            for(var part:parts)if(!surviving.contains(part))part.discard();
        }
        kept.forEach(part -> {
            if(supplies!=null && supplies.materials!=null && supplies.materials.defer(part,afterAdded))return;
            if(!target.addFreshEntity(part))throw new IllegalStateException("Server rejected a template entity");
            if(residents!=null)residents.accepted(part);
            if(afterAdded!=null)afterAdded.accept(part);
            if(supplies!=null && supplies.materials!=null)supplies.materials.accepted(part);
        });
    }
}
