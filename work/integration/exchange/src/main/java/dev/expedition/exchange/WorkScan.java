package dev.expedition.exchange;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.WorkFloor.*;

/** Loaded chunks only. Query installed kinetic parts, never a machine's slots or tanks. */
final class WorkScan {
    private WorkScan(){}
    static final int RANGE=4;
    static WorkFloor inspect(ServerPlayer p){
        return inspect(p,false);
    }
    static WorkFloor inspect(ServerPlayer p,boolean offhand){
        var carried=new HashSet<String>();
        for(var stack:p.getInventory().items)if(!stack.isEmpty() && stack.getCount()<=stack.getMaxStackSize()){
            var id=CareerOrders.id(stack);
            if(BLOCKS.contains(id)&&(!offhand||WorkshopPrices.plain(stack)))carried.add(id);
        }
        if(offhand&&!p.getOffhandItem().isEmpty()&&WorkshopPrices.plain(p.getOffhandItem())
                &&p.getOffhandItem().getCount()<=p.getOffhandItem().getMaxStackSize()){
            var id=CareerOrders.id(p.getOffhandItem());
            if(BLOCKS.contains(id))carried.add(id);
        }
        var found=new HashMap<At,Node>();
        var level=p.serverLevel();
        var at=p.blockPosition();
        int x0=at.getX()-RANGE,x1=at.getX()+RANGE,z0=at.getZ()-RANGE,z1=at.getZ()+RANGE;
        int min=Math.max(at.getY()-RANGE,level.getMinBuildHeight());
        int max=Math.min(at.getY()+RANGE,level.getMaxBuildHeight()-1);
        var cursor=new BlockPos.MutableBlockPos();
        for(int cx=x0>>4;cx<=x1>>4;cx++)for(int cz=z0>>4;cz<=z1>>4;cz++){
            var chunk=level.getChunkSource().getChunkNow(cx,cz);
            if(chunk==null)continue;
            for(int x=Math.max(x0,cx<<4);x<=Math.min(x1,(cx<<4)+15);x++)
                for(int z=Math.max(z0,cz<<4);z<=Math.min(z1,(cz<<4)+15);z++)
                    for(int y=min;y<=max;y++){
                        var state=chunk.getBlockState(cursor.set(x,y,z));
                        if(state.isAir())continue;
                        String id=BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
                        if(!BLOCKS.contains(id))continue;
                        var power=Power.UNKNOWN;
                        int heat=0;
                        try{
                            if(MIXER.equals(id) || RAM.equals(id) || CRAFTER.equals(id))
                                power=Create.speed(chunk.getBlockEntities().get(cursor));
                            if(BASIN.equals(id) && y>min)heat=Create.heat(chunk.getBlockState(cursor.below()));
                        }catch(LinkageError|RuntimeException unsupported){
                            // A missing or incompatible provider cannot prove a running workshop.
                        }
                        String facing=state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)?
                                state.getValue(BlockStateProperties.HORIZONTAL_FACING).getName():"";
                        found.put(new At(x-at.getX(),y-at.getY(),z-at.getZ()),new Node(id,power,heat,facing));
                    }
        }
        return new WorkFloor(found,carried);
    }
    private static final class Create {
        static Power speed(BlockEntity entity){
            if(!(entity instanceof com.simibubi.create.content.kinetics.base.KineticBlockEntity k)
                    || entity.isRemoved())return Power.UNKNOWN;
            float speed=k.getSpeed();
            return Float.isFinite(speed) && speed!=0 && k.isSpeedRequirementFulfilled()?Power.TURNING:Power.STOPPED;
        }
        static int heat(BlockState under){
            var heat=com.simibubi.create.content.processing.basin.BasinBlockEntity.getHeatLevelOf(under);
            if(com.simibubi.create.content.processing.recipe.HeatCondition.SUPERHEATED.testBlazeBurner(heat))return 2;
            return com.simibubi.create.content.processing.recipe.HeatCondition.HEATED.testBlazeBurner(heat)?1:0;
        }
    }
}
