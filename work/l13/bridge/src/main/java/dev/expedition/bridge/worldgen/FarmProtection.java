package dev.expedition.bridge.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** The C1 exemption follows its real, possibly shifted piece. It is never a
 * chunk-wide sanctuary. Missing references, unloaded starts and disused plots
 * keep vanilla behavior. No path acquires a chunk ticket or repairs blocks. */
public final class FarmProtection {
    private static final ResourceLocation FARM=java.util.Objects.requireNonNull(ResourceLocation.tryParse(SettlementReserve.FARM));

    static boolean eligible(MobSpawnType source,MobCategory category){
        return source==MobSpawnType.NATURAL && category==MobCategory.MONSTER;
    }
    static boolean protects(FarmSite site,BlockPos pos,boolean soil,boolean station,boolean water){
        return station&&water&&(soil?site.crop(pos.above()):site.workingArea(pos));
    }
    static FarmSite find(ServerLevel level,BlockPos pos,boolean soil){
        if(level.dimension()!=Level.OVERWORLD||!TowerRouting.active()||!level.getServer().isSameThread())return null;
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if(chunk==null||chunk.getAllReferences().isEmpty())return null;
        var registry=level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        var structure=registry.get(FARM);
        if(structure==null)return null;
        var refs=chunk.getReferencesForStructure(structure);
        if(refs.isEmpty()||!TowerRouting.settlements(level))return null;
        FarmSite found=null;
        for(long ref:refs){
            var origin=level.getChunkSource().getChunkNow(ChunkPos.getX(ref),ChunkPos.getZ(ref));
            if(origin==null)return null;
            var start=origin.getStartForStructure(structure);
            if(start==null||!start.isValid()||start.getStructure()!=structure||start.getChunkPos().toLong()!=ref
                    ||!FarmSeparation.known(start))return null;
            var piece=(PoolElementStructurePiece)start.getPieces().get(0);
            if(!piece.getBoundingBox().isInside(pos))continue;
            var site=new FarmSite(piece.getPosition(),piece.getRotation());
            var station=FarmWork.loaded(level,site.station());
            var water=FarmWork.loaded(level,site.water());
            if(!protects(site,pos,soil,station!=null&&station.is(Blocks.COMPOSTER),
                    water!=null&&water.getFluidState().is(FluidTags.WATER)))continue;
            if(found!=null&&!found.equals(site))return null;
            found=site;
        }
        return found;
    }
    @SubscribeEvent
    public void trample(BlockEvent.FarmlandTrampleEvent event){
        if(!(event.getLevel() instanceof ServerLevel level))return;
        var site=find(level,event.getPos(),true);
        if(site==null)return;
        // The event can carry the replacement state. Check the live soil.
        var live=FarmWork.loaded(level,event.getPos());
        if(live==null||!live.is(Blocks.FARMLAND))return;
        event.setCanceled(true);
        record(level,site,true);
    }
    @SubscribeEvent(priority=EventPriority.LOW)
    public void position(MobSpawnEvent.PositionCheck event){
        if(event.getResult()==Event.Result.DENY||!(event.getLevel() instanceof ServerLevel level)
                ||!eligible(event.getSpawnType(),event.getEntity().getType().getCategory()))return;
        var site=find(level,BlockPos.containing(event.getX(),event.getY(),event.getZ()),false);
        if(site==null)return;
        event.setResult(Event.Result.DENY);
        record(level,site,false);
    }
    private static void record(ServerLevel level,FarmSite site,boolean soil){
        var audit=TowerRouting.audit(level.getServer());
        if(audit!=null)audit.districts.prevented(site,soil);
    }

    private static boolean localThreat(Zombie zombie){
        var type=zombie.getType();
        return type==EntityType.ZOMBIE||type==EntityType.HUSK||type==EntityType.DROWNED||type==EntityType.ZOMBIE_VILLAGER;
    }
    static boolean belongs(FarmSite site,BlockPos feet,net.minecraft.nbt.CompoundTag mark,BlockPos job){
        return site!=null&&mark.getBoolean("routed")&&mark.getBoolean("jobCleared")&&site.workingArea(feet)
                &&(job==null||site.station().equals(job));
    }
    private static FarmSite shelter(ServerLevel level,Villager farmer){
        if(!farmer.getTags().contains(FarmSite.FARMER)||farmer.level()!=level||level.dimension()!=Level.OVERWORLD
                ||!level.getServer().isSameThread()||!farmer.isAlive()||farmer.isBaby()||farmer.isNoAi())return null;
        var role=farmer.getVillagerData().getProfession();
        if(role!=VillagerProfession.FARMER && role!=VillagerProfession.NONE)return null;
        var job=farmer.getBrain().getMemory(MemoryModuleType.JOB_SITE).orElse(null);
        if(job!=null&&job.dimension()!=level.dimension())return null;
        var data=farmer.getPersistentData();
        var site=FarmSite.read(data);
        if(site==null)return null;
        var feet=FarmReturn.feet(level,farmer.blockPosition(),site);
        if(!belongs(site,feet,data.getCompound(FarmSite.FARM),job==null?null:job.pos()))return null;
        return site.equals(find(level,feet,false))?site:null;
    }
    @SubscribeEvent(priority=EventPriority.LOW)
    public void targeting(LivingChangeTargetEvent event){
        if(!(event.getNewTarget() instanceof Villager farmer)||!(event.getEntity() instanceof Zombie zombie)
                ||!localThreat(zombie)||!(zombie.level() instanceof ServerLevel level))return;
        var site=shelter(level,farmer);
        if(site==null)return;
        event.setCanceled(true);
        var audit=TowerRouting.audit(level.getServer());
        if(audit!=null)audit.districts.target(site,false);
    }
    // A worker may walk back into the plot with an existing pursuer. Do not
    // interrupt a mob targeting anyone else or bypass other mods' target events.
    static void returnToPlot(ServerLevel level,Villager farmer){
        if((farmer.tickCount+farmer.getId())%20!=0)return;
        var site=shelter(level,farmer);
        if(site==null)return;
        for(var mob:level.getEntitiesOfClass(Zombie.class,farmer.getBoundingBox().inflate(8,4,8),
                z->localThreat(z)&&z.getTarget()==farmer)){
            if(mob.getTarget()!=farmer)continue;
            mob.setTarget(null);
            var audit=TowerRouting.audit(level.getServer());
            if(audit!=null&&mob.getTarget()!=farmer)audit.districts.target(site,true);
        }
    }

    // Close the gap until the next pursuit sweep when a worker walks home.
    // Only direct melee from the same four vanilla pursuers. No generic invulnerability.
    @SubscribeEvent(priority=EventPriority.LOW)
    public void melee(net.minecraftforge.event.entity.living.LivingAttackEvent event){
        if(!(event.getEntity() instanceof Villager farmer)||!(farmer.level() instanceof ServerLevel level)
                ||!(event.getSource().getDirectEntity() instanceof Zombie zombie)
                ||zombie!=event.getSource().getEntity()||zombie.level()!=level||!localThreat(zombie)
                ||!event.getSource().is(net.minecraft.world.damagesource.DamageTypes.MOB_ATTACK))return;
        var site=shelter(level,farmer);
        if(site==null)return;
        event.setCanceled(true);
        var audit=TowerRouting.audit(level.getServer());
        if(audit!=null)audit.districts.defended(site,true);
    }
    enum Asset { STATION, CROP, SOIL, DOOR, BED }
    static boolean productive(FarmSite site,BlockPos pos,Asset kind){
        return switch(kind){
            case STATION -> site.station().equals(pos);
            case CROP -> site.crop(pos);
            case DOOR -> site.at(10,2,8).equals(pos)||site.at(10,3,8).equals(pos);
            case BED -> site.home().equals(pos)||site.at(13,2,8).equals(pos);
            case SOIL -> site.crop(pos.above());
        };
    }
    // The Forge hook used by BreakDoorGoal checks before the breaking animation starts.
    @SubscribeEvent(priority=EventPriority.LOW)
    public void door(net.minecraftforge.event.entity.living.LivingDestroyBlockEvent event){
        if(!(event.getEntity() instanceof Zombie z)||!localThreat(z)||!(z.level() instanceof ServerLevel level))return;
        var pos=event.getPos();
        var site=find(level,pos,false);
        if(site!=null&&productive(site,pos,Asset.DOOR)&&FarmAccess.door(level,site))event.setCanceled(true);
    }
    private static boolean bedroom(ServerLevel level,FarmSite site,BlockPos pos,Asset kind,boolean floor){
        if(!productive(site,floor?pos.above():pos,kind))return false;
        if(kind==Asset.DOOR)return FarmAccess.door(level,site);
        return kind==Asset.BED&&FarmNight.intact(site,FarmWork.loaded(level,site.home()),FarmWork.loaded(level,site.at(13,2,8)));
    }
    // Preserve live production cells only. No change to loot, entities,
    // player demolition, redstone TNT, or any block outside a verified plot.
    @SubscribeEvent(priority=EventPriority.LOW)
    public void blast(net.minecraftforge.event.level.ExplosionEvent.Detonate event){
        if(!(event.getLevel() instanceof ServerLevel level)||level.dimension()!=Level.OVERWORLD
                ||!(event.getExplosion().getExploder() instanceof net.minecraft.world.entity.monster.Enemy)
                ||!level.getServer().isSameThread()||event.getAffectedBlocks().isEmpty()||!TowerRouting.settlements(level))return;
        event.getAffectedBlocks().removeIf(pos->{
            var live=FarmWork.loaded(level,pos);
            if(live==null)return false;
            boolean floor=live.is(Blocks.SPRUCE_PLANKS)||live.is(Blocks.BRICKS);
            Asset kind=live.is(Blocks.SPRUCE_DOOR)||live.is(Blocks.BRICKS)?Asset.DOOR:
                    live.is(Blocks.BROWN_BED)||live.is(Blocks.SPRUCE_PLANKS)?Asset.BED:
                    live.is(Blocks.FARMLAND)?Asset.SOIL:live.is(Blocks.COMPOSTER)?Asset.STATION:
                    live.getBlock() instanceof net.minecraft.world.level.block.CropBlock?Asset.CROP:null;
            if(kind==null)return false;
            var site=find(level,pos,kind==Asset.SOIL);
            if(site==null)return false;
            if(kind==Asset.DOOR||kind==Asset.BED){
                if(!bedroom(level,site,pos,kind,floor))return false;
            }else if(!productive(site,pos,kind))return false;
            var audit=TowerRouting.audit(level.getServer());
            if(audit!=null)audit.districts.defended(site,false);
            return true;
        });
    }
}
