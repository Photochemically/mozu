package dev.expedition.bridge.portal;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.PumpkinTrigger.*;
import dev.expedition.bridge.storage.*;
import java.io.IOException;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.*;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.world.ModDimensions;

/** Only the altar in a pinned acceptance pocket owns this transaction. All other worlds stay native. */
public final class PumpkinSummons {
    static final String MARK="expedition_bridge:pumpkin_root";
    private static final String ELIXIR="born_in_chaos_v1:transmuting_elixir";

    public static boolean managed(ServerLevel level,BlockPos pos,boolean potion) {
        if(level.dimension()!=ModDimensions.DUNGEON || !level.getServer().isSameThread())return false;
        if(potion) {
            if(!level.hasChunkAt(pos))return false;
            var block=id(level.getBlockState(pos));
            if(!PumpkinTrigger.BLOCK.equals(block) && !PumpkinTrigger.PLAIN.equals(block))return false;
        }
        var owner=InstanceSpawnGuard.ownerAt(level,pos);
        if(owner!=null)return PumpkinTrigger.pilot(owner);
        // Missing DD identity may deny a summon but can never authorize one.
        for(var p:ExpeditionSavedData.get(level.getServer()).records()) {
            var d=p.destination();
            if(d!=null && d.dimension().equals(level.dimension().location().toString())
                    && d.bounds().contains(pos.getX(),pos.getY(),pos.getZ()) && PumpkinTrigger.pilot(p))return true;
        }
        return false;
    }

    private static String id(BlockState state){return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();}

    public static void elixir(ServerLevel level,BlockPos pos,ItemStack stack) {
        if(stack.isEmpty() || !ELIXIR.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()))return;
        fire(level,pos,level.getBlockState(pos),stack,()->level.setBlock(pos,Blocks.AIR.defaultBlockState(),3));
    }

    public static boolean fire(ServerLevel level,BlockPos pos,BlockState original,ItemStack potion,BooleanSupplier remove) {
        var portal=InstanceSpawnGuard.ownerAt(level,pos);
        if(!PumpkinTrigger.pilot(portal) || portal.phase()!=PortalRecord.Phase.READY || portal.pumpkin()==null
                || !GoldPortalService.nativeIdentityMatches(level.getServer(),portal) || !level.hasChunkAt(pos)
                || !PumpkinTrigger.BLOCK.equals(id(original)) || level.getBlockState(pos)!=original)return false;
        var site=new PortalRecord.Site(level.dimension().location().toString(),pos.getX(),pos.getY(),pos.getZ());
        var branch=potion==null?Branch.SIR:Branch.LORD;
        var use=portal.pumpkin().use(site,branch,level.getDifficulty()==Difficulty.PEACEFUL,!portal.defeatedBosses().isEmpty());
        if(use==Use.MINE_ONLY)return remove.getAsBoolean();
        if(use!=Use.SUMMON)return false;
        var action=new AltarAction(level,pos,original,portal,remove,potion);
        Result result;
        try {
            result=portal.pumpkin().attempt(site,branch,action);
        } catch(RuntimeException failure) {
            // Never run BiC again as a fallback after a callback has started.
            ExpeditionBridge.LOGGER.error("Interrupted pumpkin trigger for {} at {}",portal.id(),pos,failure);
            return false;
        }
        if(result==Result.UNCERTAIN)
            ExpeditionBridge.LOGGER.warn("Pumpkin claim retained for manual review on {} at {}",portal.id(),pos);
        if(result!=Result.JOINED)return false;
        level.playSound(null,pos,SoundEvents.WITHER_SPAWN,SoundSource.HOSTILE,0.55f,1.4f);
        level.sendParticles(ParticleTypes.POOF,pos.getX()+0.5,pos.getY()+1,pos.getZ()+0.5,16,0.45,0.65,0.45,0.05);
        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,pos.getX()+0.5,pos.getY()+1,pos.getZ()+0.5,24,0.55,0.8,0.55,0.05);
        return true;
    }

    private record AltarAction(ServerLevel level,BlockPos pos,BlockState original,PortalRecord portal,
                               BooleanSupplier removal,ItemStack potion) implements Attempt {
        public boolean checkpoint() {
            var server=level.getServer();
            var data=ExpeditionSavedData.get(server);
            data.setDirty();
            try {
                PortalCheckpoint.write(server,data);
                return true;
            } catch(IOException e) {
                ExpeditionBridge.LOGGER.error("Cannot checkpoint pumpkin trigger {}",portal.id(),e);
                return false;
            }
        }
        public boolean remove(){return unchanged() && removal.getAsBoolean() && level.getBlockState(pos).isAir();}
        public boolean unchanged(){return level.hasChunkAt(pos) && level.getBlockState(pos)==original;}
        public boolean restore(){
            return level.hasChunkAt(pos) && level.getBlockState(pos).isAir()
                    && level.setBlock(pos,original,3);
        }

        public Result insert(Claim claim) {
            if(!level.getBlockState(pos.below()).isFaceSturdy(level,pos.below(),Direction.UP)
                    || (potion!=null && potion.isEmpty()))return Result.RETRY;
            var type=BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(claim.branch().root));
            if(type.isEmpty() || level.getEntity(claim.entity())!=null)return Result.UNCERTAIN;
            var candidate=type.get().create(level,null,null,pos,MobSpawnType.MOB_SUMMONED,false,false);
            if(!(candidate instanceof Mob mob) || !mob.isAlive() || mob.isVehicle() || mob.isPassenger())return Result.RETRY;
            var box=mob.getBoundingBox();
            if(!TowerSummons.fits(portal.destination().bounds(),box) || !level.getWorldBorder().isWithinBounds(box)
                    || !level.noCollision(mob,box) || level.containsAnyLiquid(box)
                    || !level.getBlockState(pos).isAir() || InstanceSpawnGuard.ownerAt(level,mob.blockPosition())!=portal)
                return Result.RETRY;
            mob.setUUID(claim.entity());
            mob.setPersistenceRequired();
            var mark=new CompoundTag();
            mark.putUUID("Portal",portal.id());
            mark.putInt("Pocket",portal.destination().nativePocketId());
            mob.getPersistentData().put(MARK,mark);
            boolean added=level.addFreshEntity(mob);
            var actual=level.getEntity(claim.entity());
            if(!added && actual==null && !mob.isAddedToWorld() && !mob.isRemoved()
                    && claim.entity().equals(mob.getUUID()) && mob.level()==level)return Result.RETRY;
            if(!added || !present(portal,mob,actual))return Result.UNCERTAIN;
            if(potion!=null)potion.shrink(1);
            return Result.JOINED;
        }
    }

    private static boolean present(PortalRecord p,Mob mob,Entity actual) {
        var tag=mob.getPersistentData().getCompound(MARK);
        return actual==mob && mob.isAlive() && tag.hasUUID("Portal") && p.id().equals(tag.getUUID("Portal"))
                && tag.contains("Pocket",net.minecraft.nbt.Tag.TAG_INT) && p.pumpkin().pocket()==tag.getInt("Pocket")
                && p.pumpkin().matches(mob.getUUID(),BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString())
                && TowerSummons.fits(p.destination().bounds(),mob.getBoundingBox());
    }

    /** Join events can still be vetoed. Finish only after the live world returns this exact object. */
    @SubscribeEvent
    public void reload(EntityJoinLevelEvent event) {
        if(!event.loadedFromDisk() || !(event.getLevel() instanceof ServerLevel level)
                || level.dimension()!=ModDimensions.DUNGEON || !(event.getEntity() instanceof Mob mob)
                || !mob.getPersistentData().contains(MARK))return;
        var server=level.getServer();
        server.tell(new TickTask(server.getTickCount(),()->{
            var p=InstanceSpawnGuard.ownerAt(level,mob.blockPosition());
            if(!PumpkinTrigger.pilot(p) || p.phase()!=PortalRecord.Phase.READY || p.pumpkin()==null
                    || !GoldPortalService.nativeIdentityMatches(server,p)
                    || !present(p,mob,level.getEntity(mob.getUUID())))return;
            if(p.pumpkin().confirm(mob.getUUID(),BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString()))
                ExpeditionSavedData.get(server).setDirty();
            PumpkinPhases.retireStale(level,p,mob);
        }));
    }
}
