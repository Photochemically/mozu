package dev.expedition.bridge.worldgen;

import com.google.gson.JsonObject;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FarmBlock;

/** A short-lived hint for an idle original worker after an observed morning.
 * Never plant, edit inventory, clear goals, force a profession or trigger a refill. */
final class FarmShift {
    private FarmShift(){}
    enum Task { STATION, FIELD }
    private static final int PAUSE=200;
    private static final int LIMIT=2;
    private record Sample(long tick,BlockPos pos){}
    private static final Map<Villager,Sample> idle=Collections.synchronizedMap(new WeakHashMap<>());

    static boolean today(CompoundTag m,long time,long tick){
        if(time<0||!m.contains("morningAt")||!m.contains("nightAt")||!m.contains("nightDay"))return false;
        long morning=m.getLong("morningAt");
        return morning>m.getLong("nightAt")&&time/24000==m.getLong("nightDay")+1
                &&tick>=morning&&tick-morning<24000;
    }
    static Task due(CompoundTag m,long time,long tick){
        if(!today(m,time,tick)||time%24000<2600||time%24000>=8800
                ||tick-m.getLong("morningAt")<100||m.contains("hintAt")&&tick-m.getLong("hintAt")<PAUSE)return null;
        long morning=m.getLong("morningAt");
        boolean worked=m.getLong("lastStationWorkAt")>morning;
        if(worked&&m.getLong("harvestsAt")>morning&&m.getLong("plantingsAt")>=m.getLong("harvestsAt"))return null;
        Task task=worked?Task.FIELD:Task.STATION;
        if(m.getLong("hintMorning")==morning&&m.getInt(task.name())>=LIMIT)return null;
        return task;
    }
    static void sent(CompoundTag m,Task task,long tick){
        long morning=m.getLong("morningAt");
        if(m.getLong("hintMorning")!=morning){
            m.putLong("hintMorning",morning);
            for(Task t:Task.values())m.putInt(t.name(),0);
        }
        m.putInt(task.name(),m.getInt(task.name())+1);
        m.putLong("hintAt",tick);
        m.putString("hint",task.name());
    }
    // Along the original east field margin walk only on verified, dry path cells.
    // Each destination is adjacent to the crop, inside the vanilla harvest scan.
    interface Margin {
        boolean clear(int z);
        FarmWork.Phase crop(int z);
    }
    static int margin(Margin row,boolean seeds){
        int ripe=-1;
        for(int sign:new int[]{1,-1}){
            for(int z=6;z>=3&&z<=10;z+=sign){
                if(!row.clear(z))break;
                if(sign<0&&z==6)continue;
                var phase=row.crop(z);
                if(seeds&&phase==FarmWork.Phase.EMPTY)return z;
                if(ripe<0&&phase==FarmWork.Phase.MATURE)ripe=z;
            }
        }
        return ripe;
    }
    private static BlockPos field(ServerLevel world,Villager v,FarmSite f){
        if(!net.minecraftforge.event.ForgeEventFactory.getMobGriefingEvent(world,v))return null;
        int z=margin(new Margin(){
            public boolean clear(int row){return FarmAccess.margin(world,f,row);}
            public FarmWork.Phase crop(int row){
                var p=f.at(6,1,row);
                var soil=FarmWork.loaded(world,p.below());
                var crop=FarmWork.loaded(world,p);
                if(!f.crop(p)||soil==null||!soil.is(Blocks.FARMLAND)||soil.getValue(FarmBlock.MOISTURE)==0
                        ||crop==null||world.getRawBrightness(p,0)<9)return FarmWork.Phase.OTHER;
                return FarmWork.phase(crop);
            }
        },v.hasFarmSeeds());
        return z<0?null:f.at(7,1,z);
    }
    static void consider(ServerLevel level,Villager v,FarmSite f,CompoundTag m){
        long now=level.getGameTime();
        var task=due(m,level.getDayTime(),now);
        if(task==null||v.isTrading()||v.isSleeping()||v.isPassenger()||!v.onGround()||!v.getNavigation().isDone()
                ||v.getVillagerData().getProfession()!=VillagerProfession.FARMER)return;
        var brain=v.getBrain();
        if(!brain.isActive(Activity.WORK)||brain.hasMemoryValue(MemoryModuleType.WALK_TARGET)
                ||brain.hasMemoryValue(MemoryModuleType.PATH)||brain.hasMemoryValue(MemoryModuleType.INTERACTION_TARGET)
                ||brain.hasMemoryValue(MemoryModuleType.NEAREST_HOSTILE)||brain.hasMemoryValue(MemoryModuleType.HURT_BY)
                ||brain.hasMemoryValue(MemoryModuleType.POTENTIAL_JOB_SITE)
                ||!brain.getMemory(MemoryModuleType.JOB_SITE).filter(GlobalPos.of(level.dimension(),f.station())::equals).isPresent())return;
        var prior=idle.put(v,new Sample(now,v.blockPosition()));
        if(prior==null||now-prior.tick()!=20||!v.blockPosition().equals(prior.pos()))return;
        idle.remove(v);
        if(!f.equals(FarmProtection.find(level,FarmReturn.feet(level,v.blockPosition(),f),false)))return;
        var access=FarmAccess.inspect(level,f);
        if(access.toJob()!=FarmAccess.State.CLEAR||task==Task.FIELD&&access.toField()!=FarmAccess.State.CLEAR)return;
        var destination=task==Task.STATION?f.at(9,1,5):field(level,v,f);
        if(destination==null||destination.closerToCenterThan(v.position(),1.0))return;
        var goal=new WalkTarget(destination,0.5f,0);
        brain.setMemoryWithExpiry(MemoryModuleType.WALK_TARGET,goal,100);
        if(brain.getMemory(MemoryModuleType.WALK_TARGET).orElse(null)==goal)sent(m,task,now);
    }
    static void describe(JsonObject rest,ServerLevel world,CompoundTag m){
        rest.addProperty("sameDay",today(m,world.getDayTime(),world.getGameTime()));
        if(!m.contains("hintAt"))return;
        rest.addProperty("hintMorning",m.getLong("hintMorning"));
        rest.addProperty("hintAt",m.getLong("hintAt"));
        rest.addProperty("lastHint",m.getString("hint"));
        rest.addProperty("stationHints",m.getInt("STATION"));
        rest.addProperty("fieldHints",m.getInt("FIELD"));
    }
}
