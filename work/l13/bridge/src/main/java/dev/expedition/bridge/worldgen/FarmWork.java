package dev.expedition.bridge.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;

public final class FarmWork {
    // ResetProfession can erase both original offers on the very first brain tick of a level-one farmer.
    // Never touch the POI manager during worldgen. Consume the one-shot before consulting a loaded station.
    static boolean begin(CompoundTag mark){
        if(!mark.getBoolean("routed")||!mark.getBoolean("jobCleared")||!"PENDING".equals(mark.getString("arrival")))return false;
        mark.putString("arrival","SKIPPED");
        return true;
    }
    @SubscribeEvent public void departure(net.minecraftforge.event.entity.EntityLeaveLevelEvent event){
        if(!(event.getEntity() instanceof Villager farmer)||!farmer.getTags().contains(FarmSite.FARMER)
                ||!(event.getLevel() instanceof ServerLevel level)||level.dimension()!=Level.OVERWORLD)return;
        var reason=farmer.getRemovalReason();
        record(level,farmer,reason==null?"LEFT":reason.name());
    }
    @SubscribeEvent public void conversion(net.minecraftforge.event.entity.living.LivingConversionEvent.Post event){
        if(event.getEntity() instanceof Villager farmer&&farmer.getTags().contains(FarmSite.FARMER)
                &&event.getOutcome() instanceof net.minecraft.world.entity.monster.ZombieVillager
                &&farmer.level() instanceof ServerLevel level&&level.dimension()==Level.OVERWORLD)
            record(level,farmer,"CONVERTED");
    }
    private static void record(ServerLevel level,Villager farmer,String event){
        var audit=TowerRouting.audit(level.getServer());
        if(audit==null)return;
        var site=FarmSite.read(farmer.getPersistentData());
        if(site==null)return;
        var damage="KILLED".equals(event)?farmer.getLastDamageSource():null;
        var kind=damage==null?null:damage.typeHolder().unwrapKey().map(k->k.location().toString()).orElse(null);
        var actor=kind==null||damage.getEntity()==null?null:
                net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(damage.getEntity().getType()).toString();
        audit.districts.farmer(site,farmer.getUUID(),level.getGameTime(),event,farmer.blockPosition(),kind,actor);
    }
    @SubscribeEvent public void arrival(LivingEvent.LivingTickEvent event){
        if(!(event.getEntity() instanceof Villager farmer)||!farmer.getTags().contains(FarmSite.FARMER)
                ||!(farmer.level() instanceof ServerLevel level)||level.dimension()!=Level.OVERWORLD)return;
        if(farmer.tickCount==1)record(level,farmer,"TICK");
        var data=farmer.getPersistentData();
        var mark=data.getCompound(FarmSite.FARM);
        if(mark.getBoolean("routed"))FarmProtection.returnToPlot(level,farmer);
        if(mark.contains("lodging")){
            FarmNight.tick(level,farmer,data,mark);
            FarmReturn.tick(level,farmer,data,mark);
        }
        if(!begin(mark)){
            if(mark.getBoolean("trackStation")
                    &&farmer.getVillagerData().getProfession()==VillagerProfession.FARMER){
                long work=farmer.getBrain().getMemory(MemoryModuleType.LAST_WORKED_AT_POI).orElse(-1L);
                if(recent(work,level.getGameTime())&&unseen(mark,work))observeWork(level,farmer,data,mark,work);
            }
            return;
        }
        var audit=TowerRouting.audit(level.getServer());
        var site=FarmSite.read(data);
        if(!(audit!=null?audit.routed():TowerRouting.settlements(level))||site==null||!farmer.isAlive()||farmer.isBaby()||farmer.isNoAi()
                ||farmer.getVillagerData().getProfession()!=VillagerProfession.FARMER
                ||!site.station().closerThan(farmer.blockPosition(),6))return;
        boolean routedSite=TowerRouting.settlements(level);
        if(routedSite)mark.putBoolean("trackStation",true);
        var brain=farmer.getBrain();
        if(brain.hasMemoryValue(MemoryModuleType.JOB_SITE)||brain.hasMemoryValue(MemoryModuleType.POTENTIAL_JOB_SITE)){
            mark.putString("arrival","ASSIGNED");return;
        }
        var at=site.station();
        var block=loaded(level,at);
        if(block==null||!block.is(Blocks.COMPOSTER)){
            mark.putString("arrival",block==null?"UNLOADED":"MISSING");return;
        }
        // Never displace a resident or reserve on behalf of an unrelated villager.
        // The older trial retains its exact behavior. Keep the one-shot for the
        // original trades even when the field branch alone is obstructed.
        if(routedSite){
            var route=FarmAccess.inspect(level,site).toJob();
            mark.putString("firstAccess",route.name());
            if(route!=FarmAccess.State.CLEAR){
                mark.putString("arrival",route==FarmAccess.State.UNLOADED?"UNLOADED":"OBSTRUCTED");
                return;
            }
        }
        var poi=level.getPoiManager();
        if(poi.take(VillagerProfession.FARMER.heldJobSite(),(type,p)->at.equals(p),at,1).isEmpty()){
            mark.putString("arrival","UNAVAILABLE");return;
        }
        boolean bound=false;
        try{
            var job=GlobalPos.of(level.dimension(),at);
            brain.setMemory(MemoryModuleType.JOB_SITE,job);
            bound=brain.getMemory(MemoryModuleType.JOB_SITE).filter(job::equals).isPresent();
            mark.putString("arrival",bound?"CLAIMED":"SKIPPED");
        }finally{
            if(!bound)poi.release(at);
        }
    }
    // LivingTick precedes the villager brain. A past memory from another
    // workstation or a resident merely walking past cannot prove work here.
    static boolean recent(long work,long now){return work>=0&&work<=now&&now-work<=1;}
    private static void observeWork(ServerLevel level,Villager farmer,CompoundTag data,CompoundTag mark,long work){
        var site=FarmSite.read(data);
        if(site==null||farmer.isBaby()||!farmer.isAlive()||farmer.isNoAi())return;
        var pos=site.station();
        if(!pos.closerToCenterThan(farmer.position(),1.75)
                ||!farmer.getBrain().getMemory(MemoryModuleType.JOB_SITE).filter(GlobalPos.of(level.dimension(),pos)::equals).isPresent())return;
        var state=loaded(level,pos);
        if(state!=null&&state.is(Blocks.COMPOSTER)&&level.getPoiManager().getType(pos)
                .filter(VillagerProfession.FARMER.heldJobSite()).isPresent()&&level.getPoiManager().getFreeTickets(pos)==0)
            creditStation(mark,work);
    }
    static boolean unseen(CompoundTag mark,long work){
        return work>=0&&(!mark.contains("stationWorkAt")||work>mark.getLong("stationWorkAt")
                &&(!mark.contains("lastStationWorkAt")||work>mark.getLong("lastStationWorkAt")));
    }
    static void creditStation(CompoundTag mark,long work){
        if(!unseen(mark,work))return;
        // An older worker proves one previous visit, regardless of how long it has existed.
        int n=mark.contains("stationWorkAt")?Math.max(1,mark.getInt("stationVisits")):0;
        if(!mark.contains("stationWorkAt"))mark.putLong("stationWorkAt",work);
        if(n<Integer.MAX_VALUE)mark.putInt("stationVisits",n+1);
        mark.putLong("lastStationWorkAt",work);
    }
    public static BlockState loaded(ServerLevel world,BlockPos p){
        var chunk=world.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
        return chunk==null?null:chunk.getBlockState(p);
    }
    enum Phase { EMPTY, MATURE, NEW, OTHER }
    static Phase phase(BlockState state){
        if(state.isAir())return Phase.EMPTY;
        if(state.getBlock() instanceof CropBlock crop){
            if(crop.isMaxAge(state))return Phase.MATURE;
            if(crop.getAge(state)==0)return Phase.NEW;
        }
        return Phase.OTHER;
    }
    static void transition(CompoundTag mark,Phase before,Phase after,long tick){
        if(before==Phase.MATURE&&(after==Phase.EMPTY||after==Phase.NEW)){
            advance(mark,"harvests",tick);
            if(mark.getBoolean("routed"))advance(mark,after==Phase.NEW?"immediateReplants":"bareHarvests",tick);
        }
        if(after==Phase.NEW&&(before==Phase.EMPTY||before==Phase.MATURE))advance(mark,"plantings",tick);
    }
    private static void advance(CompoundTag tag,String key,long tick){
        int n=tag.getInt(key);
        if(n>=0&&n<Integer.MAX_VALUE)tag.putInt(key,n+1);
        tag.putLong(key+"At",tick);
    }
    public static void observe(Villager farmer,BlockState before,BlockState after,long tick){
        if(after==null||after==before)return;
        transition(farmer.getPersistentData().getCompound(FarmSite.FARM),phase(before),phase(after),tick);
    }
}
