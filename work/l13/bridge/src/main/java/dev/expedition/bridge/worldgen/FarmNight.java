package dev.expedition.bridge.worldgen;

import com.google.gson.JsonObject;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;

/** C1 only. A home ticket is not proof of sleep, and sleep is not proof of work. */
final class FarmNight {
    private FarmNight(){}
    static boolean intact(FarmSite site,BlockState head,BlockState foot){
        return head!=null&&foot!=null&&head.is(Blocks.BROWN_BED)&&foot.is(Blocks.BROWN_BED)
                &&head.getValue(BedBlock.PART)==BedPart.HEAD&&foot.getValue(BedBlock.PART)==BedPart.FOOT
                &&head.getValue(BedBlock.FACING)==foot.getValue(BedBlock.FACING)
                &&site.at(13,2,8).relative(foot.getValue(BedBlock.FACING)).equals(site.home());
    }
    static boolean begin(CompoundTag mark){
        if(!"PENDING".equals(mark.getString("lodging"))||"PENDING".equals(mark.getString("arrival")))return false;
        mark.putString("lodging","SKIPPED");
        return mark.getBoolean("routed")&&mark.getBoolean("homeCleared")&&mark.getBoolean("jobCleared")
                &&mark.getBoolean("trackStation")&&"CLAIMED".equals(mark.getString("arrival"));
    }
    private static void assign(ServerLevel world,Villager v,FarmSite site,CompoundTag mark){
        var brain=v.getBrain();
        if(v.isSleeping()||!v.blockPosition().closerThan(site.at(12,2,4),2)
                ||v.getVillagerData().getProfession()!=VillagerProfession.FARMER
                ||!brain.getMemory(MemoryModuleType.JOB_SITE).filter(GlobalPos.of(world.dimension(),site.station())::equals).isPresent()
                ||!site.equals(FarmProtection.find(world,v.blockPosition(),false)))return;
        if(brain.hasMemoryValue(MemoryModuleType.HOME)){mark.putString("lodging","ASSIGNED");return;}
        var head=FarmWork.loaded(world,site.home());
        var foot=FarmWork.loaded(world,site.at(13,2,8));
        if(!intact(site,head,foot)||!FarmAccess.bedside(world,site)
                ||FarmAccess.inspect(world,site).toJob()!=FarmAccess.State.CLEAR){
            mark.putString("lodging","OBSTRUCTED");return;
        }
        var poi=world.getPoiManager();
        if(head.getValue(BedBlock.OCCUPIED)||foot.getValue(BedBlock.OCCUPIED)
                ||poi.take(h->h.is(PoiTypes.HOME),(type,pos)->site.home().equals(pos),site.home(),1).isEmpty()){
            mark.putString("lodging","UNAVAILABLE");return;
        }
        boolean bound=false;
        try{
            var home=GlobalPos.of(world.dimension(),site.home());
            brain.setMemory(MemoryModuleType.HOME,home);
            bound=brain.getMemory(MemoryModuleType.HOME).filter(home::equals).isPresent();
            if(bound)mark.putString("lodging","CLAIMED");
        }finally{
            if(!bound)poi.release(site.home());
        }
    }
    static boolean asleep(ServerLevel level,Villager v,FarmSite site){
        if(!v.isSleeping()||!v.getSleepingPos().filter(site.home()::equals).isPresent())return false;
        var head=FarmWork.loaded(level,site.home());
        return intact(site,head,FarmWork.loaded(level,site.at(13,2,8)))&&head.getValue(BedBlock.OCCUPIED);
    }
    static void tick(ServerLevel level,Villager v,CompoundTag data,CompoundTag mark){
        boolean attempt=begin(mark);
        if(!attempt&&(v.tickCount+v.getId())%20!=0)return;
        if(!mark.getBoolean("trackStation")||!v.isAlive()||v.isBaby()||v.isNoAi()||!TowerRouting.settlements(level))return;
        var site=FarmSite.read(data);
        if(site==null||!site.workingArea(FarmReturn.feet(level,v.blockPosition(),site)))return;
        if(attempt)assign(level,v,site,mark);
        if(!v.getBrain().getMemory(MemoryModuleType.HOME).filter(GlobalPos.of(level.dimension(),site.home())::equals).isPresent())return;
        observe(mark,level.getDayTime(),level.getGameTime(),asleep(level,v,site),!v.isSleeping());
        FarmShift.consider(level,v,site,mark);
    }
    // Count a pair of observations only. Never infer survival through unsampled nights.
    static void observe(CompoundTag m,long time,long tick,boolean resting,boolean awake){
        if(time<0||tick<0||resting==awake)return;
        long day=time/24000;
        boolean previous=m.contains("nightAt");
        if(previous&&(tick<=m.getLong("nightAt")||tick<=m.getLong("morningAt")))return;
        if(resting&&time%24000>=12000&&(!previous||day>m.getLong("nightDay"))){
            m.putLong("nightDay",day);
            advance(m,"night",tick);
        }else if(awake&&time%24000<12000&&previous&&day==m.getLong("nightDay")+1
                &&tick-m.getLong("nightAt")<=24000
                &&(!m.contains("morningAt")||m.getLong("morningAt")<m.getLong("nightAt"))){
            advance(m,"morning",tick);
        }
    }
    private static void advance(CompoundTag m,String name,long tick){
        int count=m.getInt(name+"s");
        if(count<0||count==Integer.MAX_VALUE)return;
        m.putInt(name+"s",count+1);m.putLong(name+"At",tick);
    }
    static void describe(JsonObject row,ServerLevel world,Villager v,FarmSite site,CompoundTag m){
        if(!m.contains("lodging"))return;
        var rest=new JsonObject();
        rest.addProperty("lodging",m.getString("lodging"));
        rest.addProperty("sleepingHere",asleep(world,v,site));
        rest.addProperty("nights",m.getInt("nights"));rest.addProperty("mornings",m.getInt("mornings"));
        for(var key:new String[]{"nightAt","nightDay","morningAt"})if(m.contains(key))rest.addProperty(key,m.getLong(key));
        FarmShift.describe(rest,world,m);
        if(m.contains("returnAt")){
            rest.addProperty("returnAt",m.getLong("returnAt"));
            rest.addProperty("returnAction",m.getString("returnAction"));
            rest.addProperty("returns",m.getInt("returns"));
            if(m.contains("reservedAt"))rest.addProperty("reservedAt",m.getLong("reservedAt"));
        }
        row.add("rest",rest);
    }
}
