package dev.expedition.bridge.worldgen;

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

/** Keep voluntary walks of the original settled C1 worker on the plot.
 * No teleport, forced profession, trade edits, or claims from outside the plot. */
final class FarmReturn {
    private FarmReturn(){}
    enum Action { NONE, REDIRECT, RETURN, CLAIM }

    static boolean eligible(CompoundTag mark){
        return mark.getBoolean("routed")&&mark.getBoolean("trackStation")
                &&mark.getBoolean("jobCleared")&&mark.getBoolean("homeCleared")
                &&"CLAIMED".equals(mark.getString("arrival"))&&"CLAIMED".equals(mark.getString("lodging"));
    }

    static boolean nearby(FarmSite site,BlockPos feet){
        var center=site.at(8,1,6);
        return Math.abs(center.getY()-feet.getY())<=28&&center.distSqr(feet)<=40*40;
    }
    // Dirt paths and tilled soil put the feet just BELOW the nominal work cell.
    static boolean onPlot(FarmSite site,BlockPos p,boolean lowSurface){
        return site.workingArea(p)||lowSurface&&p.getY()==site.origin().getY()&&site.workingArea(p.above());
    }
    static BlockPos feet(ServerLevel world,BlockPos p,FarmSite site){
        if(p.getY()!=site.origin().getY())return p;
        var block=FarmWork.loaded(world,p);
        return onPlot(site,p,block!=null&&(block.is(Blocks.DIRT_PATH)||block.is(Blocks.FARMLAND)))?p.above():p;
    }
    static Action plan(boolean inside,boolean outward,boolean walking,boolean needsJob,
                       boolean beside,boolean resting,boolean due){
        if(due&&inside&&needsJob&&beside&&!resting)return Action.CLAIM;
        if(inside&&outward)return Action.REDIRECT;
        if(!due)return Action.NONE;
        if(walking&&!outward)return Action.NONE;
        if(!inside||needsJob&&!resting)return Action.RETURN;
        return Action.NONE;
    }
    static boolean due(CompoundTag m,long tick){
        return !m.contains("returnAt")||tick-m.getLong("returnAt")>=100;
    }
    static void note(CompoundTag m,Action action,long tick){
        m.putLong("returnAt",tick);
        m.putString("returnAction",action.name());
        if(m.getInt("returns")<Integer.MAX_VALUE)m.putInt("returns",m.getInt("returns")+1);
    }
    // For an unemployed villager vanilla AssignProfessionFromJobSite must run
    // near the composter. Do not merely mark it employed or replace its offers.
    static boolean vacancy(CompoundTag m,long day,int free){
        return free>0&&day>=0&&(!m.contains("claimDay")||m.getLong("claimDay")<day
                ||m.getLong("claimDay")==day&&m.getInt("claims")<2);
    }
    static void requested(CompoundTag m,long day){
        int previous=m.contains("claimDay")&&m.getLong("claimDay")==day?m.getInt("claims"):0;
        m.putInt("claims",previous+1);m.putLong("claimDay",day);
    }
    private static boolean reserve(ServerLevel level,Villager v,FarmSite site,boolean unemployed,CompoundTag mark){
        var poi=level.getPoiManager();
        var pos=site.station();
        long day=level.getDayTime()/24000;
        if(poi.getType(pos).filter(VillagerProfession.FARMER.heldJobSite()).isEmpty()
                ||!vacancy(mark,day,poi.getFreeTickets(pos)))return false;
        requested(mark,day);
        if(poi.take(VillagerProfession.FARMER.heldJobSite(),(type,p)->p.equals(pos),pos,1).isEmpty())return false;
        boolean retained=false;
        try{
            var memory=unemployed?MemoryModuleType.POTENTIAL_JOB_SITE:MemoryModuleType.JOB_SITE;
            var job=GlobalPos.of(level.dimension(),pos);
            v.getBrain().setMemory(memory,job);
            retained=v.getBrain().getMemory(memory).filter(job::equals).isPresent();
            return retained;
        }finally{
            if(!retained)poi.release(pos);
        }
    }

    static void tick(ServerLevel level,Villager v,CompoundTag data,CompoundTag mark){
        if((v.tickCount+v.getId())%5!=0||!eligible(mark)||!v.isAlive()||v.isBaby()||v.isNoAi()
                ||v.isTrading()||v.isSleeping()||v.isPassenger()||!v.onGround()||!TowerRouting.settlements(level))return;
        var role=v.getVillagerData().getProfession();
        boolean unemployed=role==VillagerProfession.NONE;
        if(!unemployed&&role!=VillagerProfession.FARMER)return;
        var brain=v.getBrain();
        if(brain.isActive(Activity.PANIC)||brain.isActive(Activity.RAID)||brain.isActive(Activity.PRE_RAID)
                ||brain.isActive(Activity.HIDE)||brain.hasMemoryValue(MemoryModuleType.HURT_BY)
                ||brain.hasMemoryValue(MemoryModuleType.NEAREST_HOSTILE)
                ||brain.hasMemoryValue(MemoryModuleType.POTENTIAL_JOB_SITE))return;
        var site=FarmSite.read(data);
        if(site==null||!nearby(site,v.blockPosition()))return;
        var job=brain.getMemory(MemoryModuleType.JOB_SITE).orElse(null);
        var home=brain.getMemory(MemoryModuleType.HOME).orElse(null);
        if(job!=null&&!job.equals(GlobalPos.of(level.dimension(),site.station()))
                ||home!=null&&!home.equals(GlobalPos.of(level.dimension(),site.home())))return;
        var here=feet(level,v.blockPosition(),site);
        boolean inside=site.workingArea(here);
        var walk=brain.getMemory(MemoryModuleType.WALK_TARGET).orElse(null);
        var nav=v.getNavigation();
        var path=nav.getPath();
        boolean walking=walk!=null||!nav.isDone();
        boolean outward=walk!=null&&!site.workingArea(feet(level,walk.getTarget().currentBlockPosition(),site));
        if(inside&&path!=null&&!path.isDone()){
            for(int i=path.getNextNodeIndex();i<Math.min(path.getNodeCount(),path.getNextNodeIndex()+3);i++)
                if(!site.workingArea(feet(level,path.getNodePos(i),site))){outward=true;break;}
        }
        long now=level.getGameTime();
        boolean rest=brain.isActive(Activity.REST);
        var action=plan(inside,outward,walking,job==null,site.station().closerToCenterThan(v.position(),2),rest,due(mark,now));
        if(action==Action.NONE||!site.equals(FarmProtection.find(level,site.station(),false)))return;
        if(!FarmNight.intact(site,FarmWork.loaded(level,site.home()),FarmWork.loaded(level,site.at(13,2,8)))
                ||FarmAccess.inspect(level,site).toJob()!=FarmAccess.State.CLEAR)return;
        if(outward){
            nav.stop();
            brain.eraseMemory(MemoryModuleType.PATH);
            brain.eraseMemory(MemoryModuleType.WALK_TARGET);
        }
        if(action==Action.CLAIM){
            note(mark,action,now);
            if(reserve(level,v,site,unemployed,mark))mark.putLong("reservedAt",now);
            return;
        }
        if(!due(mark,now))return;
        var destination=rest&&home!=null&&FarmAccess.bedside(level,site)?site.at(12,2,8):site.at(9,1,5);
        if(!destination.closerToCenterThan(v.position(),1))
            brain.setMemoryWithExpiry(MemoryModuleType.WALK_TARGET,new WalkTarget(destination,0.55f,1),100);
        note(mark,action,now);
    }
}
