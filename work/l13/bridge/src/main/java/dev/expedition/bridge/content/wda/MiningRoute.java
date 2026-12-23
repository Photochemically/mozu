package dev.expedition.bridge.content.wda;

import com.google.gson.Gson;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.diagnostics.WdaBuildReport;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RailShape;

/** Two paced passes. Trim and sign only on the first, re-read the entire live route after fluid release. */
final class MiningRoute {
    private final MiningLayout layout;
    private final PortalRecord portal;
    private final ServerLevel level;
    private final MiningSite.Supplies stock;
    private final InteriorBlockProbe probe;
    private MiningWalk walk;
    private MiningWalk.Result route;
    private int index,iron,coal;
    private boolean sealed;
    MiningRoute(MiningLayout layout,PortalRecord portal,ServerLevel level){
        this.layout=layout;this.portal=portal;this.level=level;
        stock=layout.receipt.supplies(portal.effectiveTier());
        probe=new InteriorBlockProbe(level);
    }
    private void require(BlockPos p,boolean ok){
        if(!ok)throw new IllegalStateException("Mine feature missing or changed at "+p);
    }
    private void track(MiningLayout.Feature f,BlockState live,boolean verify){
        var pos=f.pos();
        boolean drive=f.kind().equals("powered_rail");
        require(pos,MineRails.matches(live,drive)&&live.canSurvive(level,pos)&&live.getFluidState().isEmpty());
        var shape=drive?PoweredRailBlock.SHAPE:RailBlock.SHAPE;
        // Vanilla temporarily recalculates the shape at the open edge of every placement clip.
        // Recover only geometry after the last neighbouring clip, preserving actual power.
        var desired=live.setValue(shape,RailShape.valueOf(f.shape().toUpperCase(Locale.ROOT))).rotate(f.rotation());
        if(live!=desired){
            require(pos,!verify&&level.setBlock(pos,desired,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE)
                    &&level.getBlockState(pos)==desired);
        }
    }
    private void feature(MiningLayout.Feature f,boolean verify){
        var p=f.pos();
        var state=level.getBlockState(p);
        if(f.rail()){track(f,state,verify);return;}
        switch(f.kind()){
            case "chest","barrel" -> {
                boolean box=f.kind().equals("chest");
                require(p,state.is(box?Blocks.CHEST:Blocks.BARREL)
                    &&level.getBlockEntity(p) instanceof RandomizableContainerBlockEntity be
                    &&(box?MiningSite.TREASURE:MiningSite.BARREL).equals(be.saveWithoutMetadata().getString("LootTable")));
            }
            case "cage" -> {
                require(p,level.getBlockEntity(p) instanceof SpawnerBlockEntity);
                var cage=(SpawnerBlockEntity)level.getBlockEntity(p);
                var spawn=cage.saveWithId().getCompound("SpawnData");
                String mob=spawn.getCompound("entity").getString("id");
                require(p,mob.equals("minecraft:skeleton")&&!spawn.contains("custom_spawn_rules"));
                var tag=new CompoundTag();
                tag.putUUID("Portal",portal.id());tag.putLong("Source",p.asLong());tag.putString("Initial",mob);
                if(verify)require(p,tag.equals(cage.getPersistentData().get(FleetCages.KEY)));
                else {cage.getPersistentData().put(FleetCages.KEY,tag);cage.setChanged();}
            }
            case "bubble_base" -> require(p,state.is(Blocks.MAGMA_BLOCK));
            case "magma_block" -> {
                require(p,state.is(verify?MineRails.magma():Blocks.MAGMA_BLOCK));
                if(!verify)require(p,level.setBlock(p,MineRails.magma().defaultBlockState(),2|16));
            }
            case "iron_ore","coal_ore" -> {
                boolean metal=f.kind().equals("iron_ore");
                boolean keep=metal?MiningSite.retain(iron++,layout.receipt.iron(),stock.iron())
                        :MiningSite.retain(coal++,layout.receipt.coal(),stock.coal());
                var ore=metal?Blocks.IRON_ORE:Blocks.COAL_ORE;
                require(p,state.is(verify&&!keep?Blocks.STONE:ore));
                if(!verify&&!keep)require(p,level.setBlock(p,Blocks.STONE.defaultBlockState(),2|16));
            }
            default -> require(p,BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals("minecraft:"+f.kind()));
        }
    }
    boolean step(boolean verify,long nanos){
        if(sealed||verify!=(route!=null))throw new IllegalStateException("Mine phase out of order");
        long start=System.nanoTime();
        for(int i=0;i<128&&(i==0||System.nanoTime()-start<nanos);i++){
            if(index<layout.features.size()){
                feature(layout.features.get(index++),verify);
                continue;
            }
            if(walk==null)walk=new MiningWalk(layout,probe);
            if(!walk.advance())continue;
            var result=walk.finish();
            if(iron!=layout.receipt.iron()||coal!=layout.receipt.coal())
                throw new IllegalStateException("Mining quantities diverged");
            if(verify){
                if(!result.equals(route))throw new IllegalStateException("Mine route changed during release");
                MiningCart.place(level,portal,route.cart(),stock);
                sealed=true;
            }else{
                route=result;
                index=iron=coal=0;walk=null;
            }
            return true;
        }
        return false;
    }
    private PortalRecord.Site site(BlockPos p){
        return new PortalRecord.Site(level.dimension().location().toString(),p.getX(),p.getY(),p.getZ());
    }
    List<PortalRecord.Site> sites(){return route.gates().stream().map(this::site).toList();}
    void report(WdaBuildReport report){
        if(!sealed)throw new IllegalStateException("Unsettled mine");
        var data=layout.receipt.snapshot(portal.effectiveTier());
        var gson=new Gson();
        data.add("plannedExits",gson.toJsonTree(sites()));
        data.add("steps",gson.toJsonTree(route.distances()));
        data.add("cartSite",gson.toJsonTree(site(route.cart())));
        data.addProperty("toCart",route.toCart());
        data.addProperty("lowY",route.low());data.addProperty("highY",route.high());
        data.addProperty("verifiedRails",layout.receipt.rails());
        report.mining(data);
    }
}
