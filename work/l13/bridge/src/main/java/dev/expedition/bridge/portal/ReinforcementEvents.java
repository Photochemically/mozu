package dev.expedition.bridge.portal;

import dev.expedition.bridge.content.DungeonCatalogLoader;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.core.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.world.ModDimensions;

import java.util.*;

/** Kill-driven, instance-scoped reserve. Only first-generation non-boss members carry a receipt. */
public final class ReinforcementEvents {
    private static final String KEY="expedition_bridge:opening_member";
    private record Wave(UUID portal,int pocket,BlockPos center,UUID player,int number) {}
    private final Map<MinecraftServer,List<Wave>> pending=new IdentityHashMap<>();

    public static void bind(Mob mob,PortalRecord portal) {
        var tag=new CompoundTag();
        tag.putUUID("Portal",portal.id());
        tag.putUUID("Unit",mob.getUUID());
        tag.putInt("Pocket",portal.destination().nativePocketId());
        mob.getPersistentData().put(KEY,tag);
    }

    /**
     * Family heir adoption (SPECIAL_MOB_COMPAT.md): the split/copy family keeps exactly one
     * wave-countable receipt, so the two siamese halves or phantom copies never double the
     * reinforcement progress of the single opening slot they replaced.
     */
    static void adoptReceipt(Mob parent,Mob child) {
        if(!parent.getPersistentData().contains(KEY,Tag.TAG_COMPOUND))return;
        var tag=adoptReceiptTag(parent.getPersistentData().getCompound(KEY),child.getUUID());
        if(tag==null)return;
        child.getPersistentData().put(KEY,tag);
        parent.getPersistentData().remove(KEY);
    }

    /** Pure receipt rebind: same portal and pocket, new unit UUID; null without a receipt. */
    static CompoundTag adoptReceiptTag(CompoundTag parent,UUID childUnit) {
        if(parent==null || !parent.hasUUID("Portal") || !parent.hasUUID("Unit")
                || !parent.contains("Pocket",Tag.TAG_INT))return null;
        var tag=parent.copy();
        tag.putUUID("Opening",creditId(parent));
        tag.putUUID("Unit",childUnit);
        return tag;
    }

    // Unit validates the physical holder. Opening is stable across a split, even
    // when a recovery presents a stale parent receipt as well as the successor.
    static UUID creditId(CompoundTag receipt) {
        return receipt.getUUID(receipt.hasUUID("Opening")?"Opening":"Unit");
    }

    static boolean owns(PortalRecord p,int pocket,BlockPos pos) {
        return p!=null && p.phase()==PortalRecord.Phase.READY && p.reinforcementLimit()>0
                && p.defeatedBosses().isEmpty() && p.destination()!=null
                && p.destination().nativePocketId()==pocket
                && p.destination().bounds().contains(pos.getX(),pos.getY(),pos.getZ());
    }

    private static final String ATTACKER="CreeperAttacker", TERMINAL="CreeperTerminal";

    // Persist attribution through the 100-tick animation. Never award progress here.
    public static void rememberCreeperAttacker(Mob mob) {
        if(!(mob.level() instanceof ServerLevel) || !SpecialMobFamily.isRoot(mob)
                || !mob.getPersistentData().contains(KEY,Tag.TAG_COMPOUND))return;
        var tag=mob.getPersistentData().getCompound(KEY);
        tag.remove(TERMINAL);
        tag.remove(ATTACKER);
        if(mob.getKillCredit() instanceof ServerPlayer player)tag.putUUID(ATTACKER,player.getUUID());
    }

    // Only the precise post-explosion native call site can attest to this discard.
    public static void completeCreeperDeath(Mob mob) {
        if(!(mob.level() instanceof ServerLevel level) || !mob.getPersistentData().contains(KEY,Tag.TAG_COMPOUND)
                || mob.deathTime<100 || !mob.isDeadOrDying() || !SpecialMobFamily.isRoot(mob))return;
        var state=SpecialMobFamily.state(mob);
        if(!SpecialMobCompat.MUTANT_CREEPER.equals(state.getString("Root"))
                || SpecialMobEvents.owner(level,mob,state)==null)return;
        mob.getPersistentData().getCompound(KEY).putUUID(TERMINAL,mob.getUUID());
    }

    static boolean countableRemoval(boolean creeper,Entity.RemovalReason reason,boolean dying,
                                    CompoundTag receipt,UUID unit) {
        if(!dying)return false;
        if(!creeper)return reason==Entity.RemovalReason.KILLED;
        return reason==Entity.RemovalReason.DISCARDED && receipt.hasUUID(TERMINAL)
                && unit.equals(receipt.getUUID(TERMINAL));
    }

    @SubscribeEvent public void killed(EntityLeaveLevelEvent event) {
        if(!(event.getLevel() instanceof ServerLevel level) || !level.dimension().equals(ModDimensions.DUNGEON)
                || !level.getServer().isSameThread() || !(event.getEntity() instanceof Mob mob)
                || !mob.getPersistentData().contains(KEY,Tag.TAG_COMPOUND))return;
        var tag=mob.getPersistentData().getCompound(KEY);
        boolean creeper=SpecialMobCompat.MUTANT_CREEPER.equals(
                net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString());
        if(!countableRemoval(creeper,mob.getRemovalReason(),mob.isDeadOrDying(),tag,mob.getUUID()))return;
        ServerPlayer player=creeper && tag.hasUUID(ATTACKER)
                ?level.getServer().getPlayerList().getPlayer(tag.getUUID(ATTACKER))
                :mob.getKillCredit() instanceof ServerPlayer credited?credited:null;
        if(player==null)return;
        if(!tag.hasUUID("Portal") || !tag.hasUUID("Unit") || !tag.getUUID("Unit").equals(mob.getUUID())
                || !tag.contains("Pocket",Tag.TAG_INT))return;
        var server=level.getServer();
        var data=ExpeditionSavedData.get(server);
        var p=data.get(tag.getUUID("Portal"));
        int pocket=tag.getInt("Pocket");
        if(!owns(p,pocket,mob.blockPosition()) || !participant(level,p,player)
                || !GoldPortalService.nativeIdentityMatches(server,p))return;
        UUID opening=creditId(tag);
        if(!opening.equals(mob.getUUID())) {
            var family=p.specialFamilies().all().get(opening);
            if(family==null || !mob.getUUID().equals(family.heir()) || !opening.equals(SpecialMobFamily.familyOf(mob)))return;
        }
        int wave=p.reinforcements().defeat(opening,p.effectiveTier(),p.reinforcementLimit());
        if(wave<0)return;
        data.setDirty();
        if(wave>0)pending.computeIfAbsent(server,key->new ArrayList<>()).add(
                new Wave(p.id(),pocket,mob.blockPosition().immutable(),player.getUUID(),wave));
    }

    private static boolean participant(ServerLevel level,PortalRecord p,ServerPlayer player) {
        return player!=null && player.level()==level && player.isAlive() && !player.isSpectator()
                && owns(p,p.destination().nativePocketId(),player.blockPosition());
    }

    @SubscribeEvent public void stop(ServerStoppedEvent event){pending.remove(event.getServer());}

    // Consume before enqueue, commit admissions only after the server accepts each entity.
    // Failed, unloaded or interrupted waves expire without retries or retained chunk tickets.
    @SubscribeEvent public void end(TickEvent.ServerTickEvent event) {
        if(event.phase!=TickEvent.Phase.END)return;
        var server=event.getServer();
        var batch=pending.remove(server);
        if(batch==null)return;
        var level=server.getLevel(ModDimensions.DUNGEON);
        if(level==null || level.getDifficulty()==Difficulty.PEACEFUL)return;
        var data=ExpeditionSavedData.get(server);
        for(var wave:batch) {
            var p=data.get(wave.portal());
            var player=server.getPlayerList().getPlayer(wave.player());
            if(!owns(p,wave.pocket(),wave.center()) || !participant(level,p,player)
                    || !GoldPortalService.nativeIdentityMatches(server,p))continue;
            spawn(level,p,player,wave,EntityType.ZOMBIE,"melee",1);
            spawn(level,p,player,wave,EntityType.SKELETON,"ranged",2);
        }
    }

    private static void spawn(ServerLevel level,PortalRecord p,ServerPlayer player,Wave wave,
                              EntityType<? extends Mob> type,String role,int cost) {
        var cfg=p.encounterConfig();
        var r=cfg.role(role);
        var id=BuiltInRegistries.ENTITY_TYPE.getKey(type);
        if(r==null || !r.entities().contains(id.toString()) || r.cost()!=cost
                || !r.eligibleFor(EncounterBudget.environmentKey(p.selection().content())))return;
        var caps=DungeonCatalogLoader.current().respawnRoster().capsFor(
                InstanceSpawnGuard.doorKey(p),InstanceSpawnGuard.contentKey(p));
        var census=PocketCensus.get(level,p);
        if(PocketPopulation.limit(census.count(id),caps,p.effectiveTier(),id,false)!=PocketPopulation.Vote.ALLOW)return;
        Mob mob=type.create(level);
        if(mob==null)return;
        // Two short rings around the defeated member. No terrain edits or chunk generation.
        int start=Math.floorMod(p.seed()+wave.number()+4L*cost,8);
        for(int radius:new int[]{5,8})for(int index=0;index<8;index++)for(int dy:new int[]{0,1,-1}) {
            int dir=(start+index)%8;
            var pos=wave.center().offset(DX[dir]*radius,dy,DZ[dir]*radius);
            if(!safe(level,p,mob,pos))continue;
            if(mob instanceof Skeleton skeleton) {
                skeleton.setItemSlot(EquipmentSlot.MAINHAND,new ItemStack(Items.BOW));
                skeleton.setDropChance(EquipmentSlot.MAINHAND,0f);
            }
            mob.setPersistenceRequired();
            mob.setTarget(player);
            if(level.addFreshEntity(mob) && level.getEntity(mob.getUUID())==mob && mob.isAlive()) {
                census.add(mob.getUUID(),id,false); // idempotent with the successful-add hook
                p.reinforcements().admitted(cost);
                ExpeditionSavedData.get(level.getServer()).setDirty();
                level.sendParticles(ParticleTypes.POOF,mob.getX(),mob.getY()+1,mob.getZ(),10,0.3,0.5,0.3,0.02);
            }
            return;
        }
    }

    private static final int[] DX={1,1,0,-1,-1,-1,0,1}, DZ={0,1,1,1,0,-1,-1,-1};
    static boolean awayFromDoors(PortalRecord p,BlockPos feet) {
        if(PumpkinSite.reserveSpawn(p,feet.getX(),feet.getZ()))return false;
        if(near(p.destination().arrival(),feet))return false;
        for(var exit:p.exits())if(near(exit,feet))return false;
        return true;
    }
    private static boolean near(PortalRecord.Site site,BlockPos pos) {
        return pos.distSqr(new BlockPos(site.x(),site.y(),site.z()))<16;
    }
    private static boolean safe(ServerLevel level,PortalRecord p,Mob mob,BlockPos pos) {
        var bounds=p.destination().bounds();
        if(!bounds.contains(pos.getX(),pos.getY()-1,pos.getZ()) || !bounds.contains(pos.getX(),pos.getY()+1,pos.getZ())
                || !awayFromDoors(p,pos) || !level.hasChunksAt(pos.offset(-2,-2,-2),pos.offset(2,3,2)))return false;
        for(var other:level.players())
            if(!other.isSpectator() && other.distanceToSqr(pos.getX()+0.5,pos.getY(),pos.getZ()+0.5)<16)return false;
        var floor=level.getBlockState(pos.below());
        if(!floor.isFaceSturdy(level,pos.below(),Direction.UP) || floor.getBlock() instanceof FallingBlock
                || SafeLanding.hazardous(floor) || !floor.getFluidState().isEmpty())return false;
        for(var cell:BlockPos.betweenClosed(pos.offset(-1,0,-1),pos.offset(1,1,1))) {
            var state=level.getBlockState(cell);
            if(SafeLanding.hazardous(state)||!state.getFluidState().isEmpty())return false;
        }
        mob.moveTo(pos.getX()+0.5,pos.getY(),pos.getZ()+0.5,0,0);
        var box=mob.getBoundingBox();
        return level.getWorldBorder().isWithinBounds(box) && level.noCollision(mob,box)
                && level.getEntitiesOfClass(LivingEntity.class,box,LivingEntity::isAlive).isEmpty();
    }
}
