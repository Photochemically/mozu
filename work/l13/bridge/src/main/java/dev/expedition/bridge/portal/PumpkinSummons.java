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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraft.sounds.*;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.world.ModDimensions;

/** Only an original, pinned altar owns this transaction. All other worlds stay native. */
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

    /** Inspect only a scoped audit's already loaded altar column. A missing chunk is not a spent altar. */
    public static com.google.gson.JsonObject inspect(net.minecraft.server.MinecraftServer server,PortalRecord p){
        var out=new com.google.gson.JsonObject();
        out.addProperty("status","UNVERIFIED");
        if(!PumpkinSite.selected(p) || p.pumpkin()==null || !GoldPortalService.nativeIdentityMatches(server,p))return out;
        var level=server.getLevel(ModDimensions.DUNGEON);
        var s=p.pumpkin().site();
        var pos=new BlockPos(s.x(),s.y(),s.z());
        if(level==null || InstanceSpawnGuard.ownerAt(level,pos)!=p)return out;
        PumpkinRecovery.inspect(out,level,p);
        var chunk=level.getChunkSource().getChunkNow(s.x()>>4,s.z()>>4);
        if(chunk==null){out.addProperty("status","UNLOADED");return out;}
        out.addProperty("status","OBSERVED");
        out.addProperty("pocket",p.pumpkin().pocket());
        out.addProperty("core",id(chunk.getBlockState(pos)));
        out.addProperty("support",id(chunk.getBlockState(pos.below())));
        out.addProperty("clearAbove",chunk.getBlockState(pos.above()).isAir() && chunk.getBlockState(pos.above(2)).isAir());
        int locked=0;
        for(int dy=-1;dy<=2;dy++)if(ManagedDoorProtection.recordedAt(level,pos.above(dy)))locked++;
        out.addProperty("lockedCells",locked);
        return out;
    }

    private static boolean authorized(ServerLevel level,BlockPos pos,PortalRecord p,Player player){
        return player instanceof ServerPlayer sp && !(sp instanceof FakePlayer) && sp.level()==level
                && sp.isAlive() && !sp.isSpectator() && level.getServer().getPlayerList().getPlayer(sp.getUUID())==sp
                && PumpkinSite.present(p,sp.getUUID()) && InstanceSpawnGuard.ownerAt(level,sp.blockPosition())==p
                && sp.canReach(pos,0) && level.getWorldBorder().isWithinBounds(pos);
    }

    /** The Forge break event precedes onDestroyedByPlayer. No world-write exemption is created here. */
    static boolean canBreak(ServerLevel level,BlockPos pos,Player player,BlockState state){
        if(level.dimension()!=ModDimensions.DUNGEON || !PumpkinTrigger.BLOCK.equals(id(state)))return false;
        var p=InstanceSpawnGuard.ownerAt(level,pos);
        if(!PumpkinSite.selected(p) || p.pumpkin()==null || !origin(level,pos,p))return false;
        if(authorized(level,pos,p,player) && PumpkinSite.participant(p,player.getUUID())
                && level.getDifficulty()!=Difficulty.PEACEFUL)return true;
        feedback(player,p);
        return false;
    }
    private static boolean origin(ServerLevel level,BlockPos pos,PortalRecord p){
        return p.pumpkin().site().equals(new PortalRecord.Site(level.dimension().location().toString(),pos.getX(),pos.getY(),pos.getZ()));
    }
    private static void feedback(Player player,PortalRecord p){
        if(player instanceof ServerPlayer sp && !(sp instanceof FakePlayer))
            sp.displayClientMessage(Component.literal(PumpkinSite.active(p)?
                    "祭坛未响应。请由本次探险的玩家在非和平难度操作，并为首领留出空间。":
                    "祭坛处于沉睡中。仅五级地狱南瓜可唤醒首领。"),true);
    }
    /** null means the native item may continue. The procedure itself has no actor. */
    public static Boolean useElixir(ServerLevel level,BlockPos pos,Player actor,ItemStack stack){
        if(!managed(level,pos,true))return null;
        var p=InstanceSpawnGuard.ownerAt(level,pos);
        if(!PumpkinSite.selected(p))return null;
        if(stack.isEmpty() || !ELIXIR.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString())
                || actor==null || actor.getMainHandItem()!=stack && actor.getOffhandItem()!=stack)return false;
        boolean ok=fire(level,pos,level.getBlockState(pos),actor,stack,()->level.setBlock(pos,Blocks.AIR.defaultBlockState(),3));
        if(!ok)feedback(actor,p);
        return ok;
    }

    public static void elixir(ServerLevel level,BlockPos pos,ItemStack stack) {
        if(stack.isEmpty() || !ELIXIR.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()))return;
        fire(level,pos,level.getBlockState(pos),null,stack,()->level.setBlock(pos,Blocks.AIR.defaultBlockState(),3));
    }

    public static boolean fire(ServerLevel level,BlockPos pos,BlockState original,Player actor,ItemStack potion,BooleanSupplier remove) {
        var portal=InstanceSpawnGuard.ownerAt(level,pos);
        if(!PumpkinTrigger.pilot(portal) || portal.phase()!=PortalRecord.Phase.READY || portal.pumpkin()==null
                || !GoldPortalService.nativeIdentityMatches(level.getServer(),portal) || !level.hasChunkAt(pos)
                || !PumpkinTrigger.BLOCK.equals(id(original)) || level.getBlockState(pos)!=original)return false;
        var site=new PortalRecord.Site(level.dimension().location().toString(),pos.getX(),pos.getY(),pos.getZ());
        var branch=potion==null?Branch.SIR:Branch.LORD;
        var use=portal.pumpkin().use(site,branch,level.getDifficulty()==Difficulty.PEACEFUL,!portal.defeatedBosses().isEmpty());
        if(use==Use.MINE_ONLY)return remove.getAsBoolean();
        if(use!=Use.SUMMON)return false;
        if(PumpkinSite.selected(portal) && !authorized(level,pos,portal,actor))return false;
        var action=new AltarAction(level,pos,original,portal,remove,potion,actor);
        Result result;
        try {
            result=PumpkinSite.selected(portal)
                    ?portal.pumpkin().attemptPlayer(portal,site,branch,actor.getUUID(),level.getGameTime(),action)
                    :portal.pumpkin().attempt(site,branch,action);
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
                               BooleanSupplier removal,ItemStack potion,Player actor) implements Attempt {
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
        private boolean stillAuthorized(){
            if(!PumpkinSite.selected(portal))return true;
            return level.getDifficulty()!=Difficulty.PEACEFUL && authorized(level,pos,portal,actor)
                    && actor.getUUID().equals(portal.pumpkin().actor())
                    && GoldPortalService.nativeIdentityMatches(level.getServer(),portal)
                    && InstanceSpawnGuard.ownerAt(level,pos)==portal
                    && (potion==null || !potion.isEmpty() && (actor.getMainHandItem()==potion || actor.getOffhandItem()==potion)
                        && ELIXIR.equals(BuiltInRegistries.ITEM.getKey(potion.getItem()).toString()));
        }
        public boolean remove(){
            return stillAuthorized() && unchanged() && ExactBlockWrite.run(level,pos,original,Blocks.AIR.defaultBlockState(),removal::getAsBoolean)
                    && level.getBlockState(pos).isAir();
        }
        public boolean unchanged(){return level.hasChunkAt(pos) && level.getBlockState(pos)==original;}
        public boolean restore(){
            return level.hasChunkAt(pos) && level.getBlockState(pos).isAir()
                    && ExactBlockWrite.run(level,pos,level.getBlockState(pos),original,()->level.setBlock(pos,original,3));
        }

        public Result insert(Claim claim) {
            if(!stillAuthorized() || !level.hasChunkAt(pos) || !level.getBlockState(pos.below()).isFaceSturdy(level,pos.below(),Direction.UP)
                    || (potion!=null && potion.isEmpty()))return Result.RETRY;
            var type=BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(claim.branch().root));
            if(type.isEmpty() || level.getEntity(claim.entity())!=null)return Result.UNCERTAIN;
            var candidate=type.get().create(level,null,null,pos,MobSpawnType.MOB_SUMMONED,false,false);
            if(!(candidate instanceof Mob mob) || !mob.isAlive() || mob.isVehicle() || mob.isPassenger())return Result.RETRY;
            var box=mob.getBoundingBox();
            if(!PumpkinPhases.inside(level,portal,box)
                    || !level.noCollision(mob,box) || level.containsAnyLiquid(box)
                    || !level.getBlockState(pos).isAir() || InstanceSpawnGuard.ownerAt(level,mob.blockPosition())!=portal)
                return Result.RETRY;
            if(PumpkinSite.selected(portal) && (!stillAuthorized()
                    || !level.getEntitiesOfClass(LivingEntity.class,box,e->e.isAlive()&&!e.isSpectator()).isEmpty()))
                return Result.RETRY;
            mob.setUUID(claim.entity());
            mob.setPersistenceRequired();
            var mark=new CompoundTag();
            mark.putUUID("Portal",portal.id());
            mark.putInt("Pocket",portal.destination().nativePocketId());
            if(portal.pumpkin().actor()!=null)mark.putUUID("Operator",portal.pumpkin().actor());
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

    static boolean present(PortalRecord p,Mob mob,Entity actual) {
        var tag=mob.getPersistentData().getCompound(MARK);
        return actual==mob && mob.isAlive() && mob.isAddedToWorld() && !mob.isRemoved()
                && !PumpkinFollowers.marked(mob) && !PumpkinPhases.phaseMarked(mob)
                && operatorMatches(p,tag) && tag.hasUUID("Portal") && p.id().equals(tag.getUUID("Portal"))
                && tag.contains("Pocket",net.minecraft.nbt.Tag.TAG_INT) && p.pumpkin().pocket()==tag.getInt("Pocket")
                && p.pumpkin().matches(mob.getUUID(),BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString())
                && TowerSummons.fits(p.destination().bounds(),mob.getBoundingBox());
    }

    static boolean operatorMatches(PortalRecord p,CompoundTag tag){
        var actor=p.pumpkin().actor();
        return actor==null?!tag.contains("Operator"):tag.hasUUID("Operator") && actor.equals(tag.getUUID("Operator"));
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
                PumpkinPhases.checkpoint(level,p);
            PumpkinPhases.retireStale(level,p,mob);
        }));
    }
}
