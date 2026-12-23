package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;

/** After the last placement clip and before signing boxes. Only the start shaft and surveyed sites are writable. */
final class FoundryRoute {
    private final FoundryLayout layout;
    private final ServerLevel level;
    private final PortalRecord portal;
    private final BlockBounds bounds,hub;
    private final InteriorBlockProbe probe;
    private final List<Cell> exits=new ArrayList<>();
    private final List<List<Cell>> paths=new ArrayList<>();
    private final FoundryBudget.Stock kept;
    private int debris,blocks,ore,feature;
    private FoundryWalk walk;
    private int shaft=2;
    FoundryRoute(FoundryLayout layout,ServerLevel level,PortalRecord portal,IslandPlan island){
        this.layout=layout;this.level=level;this.portal=portal;bounds=island.building();
        var center=layout.at(15,0,15);
        hub=new BlockBounds(center.getX()-15,center.getY(),center.getZ()-15,
                center.getX()+15,center.getY()+47,center.getZ()+15);
        if(!bounds.contains(hub))throw new IllegalStateException("Foundry hub escaped");
        probe=new InteriorBlockProbe(level);
        kept=FoundrySite.keep(portal.effectiveTier(),layout.stock);
    }
    private static BlockPos pos(Cell p){return new BlockPos(p.x(),p.y(),p.z());}
    private Cell local(int x,int y,int z){
        var p=layout.at(x,y,z);
        return new Cell(p.getX(),p.getY(),p.getZ());
    }
    private boolean hazard(Cell p){
        if(!bounds.contains(p.x(),p.y(),p.z()))return true;
        var s=level.getBlockState(pos(p));
        return !s.getFluidState().isEmpty()||s.is(Blocks.MAGMA_BLOCK)||s.is(Blocks.FIRE)||s.is(Blocks.SOUL_FIRE)
                ||s.is(Blocks.CAMPFIRE)||s.is(Blocks.SOUL_CAMPFIRE)||s.is(Blocks.SPAWNER)||s.is(Blocks.DISPENSER);
    }
    private void feature(FoundryLayout.Feature f){
        var p=f.pos();
        var state=level.getBlockState(p);
        switch(f.kind()){
            case "box" -> {
                if(!state.is(Blocks.CHEST)||!(level.getBlockEntity(p) instanceof ChestBlockEntity c)
                        ||!f.id().equals(c.saveWithoutMetadata().getString("LootTable")))
                    throw new IllegalStateException("Missing original foundry chest "+p);
            }
            case "cage" -> {
                if(!(level.getBlockEntity(p) instanceof SpawnerBlockEntity cage))
                    throw new IllegalStateException("Missing foundry cage "+p);
                var data=cage.saveWithId();
                var spawn=data.getCompound("SpawnData");
                if(!spawn.getCompound("entity").getString("id").equals(f.id())||spawn.contains("custom_spawn_rules"))
                    throw new IllegalStateException("Changed foundry spawner "+p);
                var n=new CompoundTag();
                n.putUUID("Portal",portal.id());n.putLong("Source",p.asLong());n.putString("Initial",f.id());
                cage.getPersistentData().put(FleetCages.KEY,n);
                cage.setChanged();
            }
            case "block" -> {
                if(!f.id().equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString()))
                    throw new IllegalStateException("Foundry feature changed at "+p);
                boolean trim=switch(f.id()){
                    case "minecraft:gold_block" -> ++blocks>kept.goldBlocks();
                    case "minecraft:gold_ore" -> ++ore>kept.goldOre();
                    case "minecraft:ancient_debris" -> ++debris>kept.debris();
                    default -> false;
                };
                if(trim)write(p,Blocks.POLISHED_BLACKSTONE.defaultBlockState());
            }
            default -> throw new IllegalStateException("Unknown foundry feature");
        }
    }
    private void write(BlockPos p,BlockState state){
        if(!bounds.contains(p.getX(),p.getY(),p.getZ())||!level.setBlock(p,state,Block.UPDATE_CLIENTS)
                ||!level.getBlockState(p).equals(state))throw new IllegalStateException("Rejected foundry edit "+p);
    }
    // Reuse one dry service chase. Its single red cap becomes the floor above lava.
    private void segment(int y){
        var p=layout.at(6,y,13);
        if(!(y==31?level.getBlockState(p).is(Blocks.RED_TERRACOTTA):level.getBlockState(p).isAir()))
            throw new IllegalStateException("Occupied shaft at "+p);
        if(y<28)for(int dx=-1;dx<=1;dx++){
            var back=dx==0?layout.at(7,y,13):layout.at(6,y,13+dx);
            if(!level.getBlockState(back).isAir())throw new IllegalStateException("Shaft lining occupied "+back);
            write(back,Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState());
        }
        if(y==2)write(p,Blocks.RED_TERRACOTTA.defaultBlockState());
        else {
            var ladder=Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING,layout.rotation.rotate(Direction.WEST));
            if(!ladder.canSurvive(level,p))throw new IllegalStateException("Unsupported foundry ladder "+p);
            write(p,ladder);
        }
    }
    boolean step(int limit,long nanos){
        long start=System.nanoTime();
        for(int n=0;n<limit&&(n==0||System.nanoTime()-start<nanos);n++){
            if(feature<layout.features.size()){feature(layout.features.get(feature++));continue;}
            if(shaft<=31){segment(shaft++);continue;}
            if(exits.isEmpty()){
                if(!new FoundryBudget.Stock(debris,blocks,ore).equals(layout.stock))
                    throw new IllegalStateException("Foundry inventory mismatch");
                var entry=local(3,32,13);
                if(!FoundryWalk.safe(entry,probe,this::hazard))throw new IllegalStateException("Unsafe foundry entry");
                exits.add(entry);
            }
            if(walk==null)walk=new FoundryWalk(bounds,hub,local(5,exits.size()==1?32:3,13),probe,this::hazard,exits);
            if(walk.step()){
                paths.add(walk.route());
                exits.add(walk.result());
                walk=null;
                if(exits.size()==3){verify();return true;}
            }
        }
        return false;
    }
    void report(dev.expedition.bridge.diagnostics.WdaBuildReport report){
        report.foundry(FoundryReceipt.from(layout).snapshot(portal.effectiveTier()),layout.rotation.name(),
                local(6,3,13),paths.get(0).size()-1,paths.get(1).size()-1,sites());
    }
    void verify(){
        for(var path:paths){
            Cell previous=null;
            for(var step:path){
                if(!FoundryWalk.passable(previous,step,probe))
                    throw new IllegalStateException("Foundry route changed at "+step);
                previous=step;
            }
        }
        if(exits.size()!=3||!level.getBlockState(layout.at(6,2,13)).is(Blocks.RED_TERRACOTTA))
            throw new IllegalStateException("Incomplete foundry access");
        for(var p:exits)if(!FoundryWalk.safe(p,probe,this::hazard))
            throw new IllegalStateException("Unsafe foundry exit "+p);
        for(int y=3;y<=31;y++){
            var p=layout.at(6,y,13);
            var state=level.getBlockState(p);
            if(!state.is(Blocks.LADDER)||!state.getFluidState().isEmpty()||!state.canSurvive(level,p)
                    ||state.getValue(LadderBlock.FACING)!=layout.rotation.rotate(Direction.WEST))
                throw new IllegalStateException("Broken foundry shaft");
        }
        for(int y:new int[]{3,32})for(int x=4;x<=(y==32?6:5);x++){
            var p=local(x,y,13);
            if(probe.at(p)!=InteriorBlockRules.Type.AIR||probe.at(p.move(0,1,0))!=InteriorBlockRules.Type.AIR
                    ||(x!=6&&probe.at(p.move(0,-1,0))!=InteriorBlockRules.Type.SUPPORT))
                throw new IllegalStateException("Blocked shaft landing");
        }
    }
    List<PortalRecord.Site> sites(){
        return exits.stream().map(p->new PortalRecord.Site(level.dimension().location().toString(),p.x(),p.y(),p.z())).toList();
    }
}
