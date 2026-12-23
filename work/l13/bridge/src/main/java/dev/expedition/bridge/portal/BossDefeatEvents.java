package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import java.util.function.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.*;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.world.ModDimensions;

/** Bind ownership once. A death in another pocket must never credit the nearest entrance. */
public final class BossDefeatEvents {
    private static final String KEY="expedition_bridge:encounter";

    public static void bindTower(Mob mob,PortalRecord portal) {
        if(!BossEncounter.tower(portal) || !BossEncounter.TOWER_CALLER.equals(type(mob))
                || portal.defeatedBosses().contains(BossEncounter.TOWER_ID))
            throw new IllegalStateException("Unexpected dark tower boss");
        bind(mob,portal,0,BossEncounter.TOWER_CALLER);
    }

    public static void bind(Mob mob,PortalRecord portal,int index,String root) {
        var tag=new CompoundTag();
        tag.putUUID("Portal",portal.id());
        tag.putUUID("Entity",mob.getUUID());
        tag.putInt("Pocket",portal.destination().nativePocketId());
        tag.putInt("Index",index);
        tag.putString("Root",root);
        mob.getPersistentData().put(KEY,tag);
        if(!mob.addTag(BossEncounter.TAG_PREFIX+BossEncounter.idFor(root,index)))throw new IllegalStateException("Cannot bind encounter");
        mob.setPersistenceRequired();
    }

    static void describe(Mob mob,PortalRecord portal,com.google.gson.JsonArray bosses) {
        if(!mob.getPersistentData().contains(KEY))return;
        var tag=mob.getPersistentData().getCompound(KEY);
        if(!tag.hasUUID("Portal") || !portal.id().equals(tag.getUUID("Portal")) || tag.getInt("Index")<0)return;
        var row=new com.google.gson.JsonObject();
        row.addProperty("encounter",BossEncounter.idFor(tag.getString("Root"),tag.getInt("Index")));
        row.addProperty("root",tag.getString("Root"));
        row.addProperty("type",type(mob));
        row.addProperty("uuid",mob.getUUID().toString());
        row.addProperty("health",mob.getHealth());
        row.addProperty("persistent",mob.isPersistenceRequired());
        bosses.add(row);
    }

    private static String type(Mob mob) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString();
    }

    private static PortalRecord owner(ServerLevel level,Mob mob,CompoundTag tag) {
        if(!tag.hasUUID("Portal") || !tag.hasUUID("Entity") || !tag.getUUID("Entity").equals(mob.getUUID())
                || !tag.contains("Pocket",Tag.TAG_INT) || !tag.contains("Index",Tag.TAG_INT) || tag.getInt("Index")<0
                || !mob.getTags().contains(BossEncounter.TAG_PREFIX+BossEncounter.idFor(tag.getString("Root"),tag.getInt("Index"))))return null;
        var p=ExpeditionSavedData.get(level.getServer()).get(tag.getUUID("Portal"));
        if(p==null || p.kind()==PortalKind.GOLD || p.selection()==null || p.destination()==null
                || p.destination().nativePocketId()!=tag.getInt("Pocket")
                || !GoldPortalService.nativeIdentityMatches(level.getServer(),p))return null;
        var pos=mob.blockPosition();
        return BossEncounter.member(p,tag.getString("Root"),tag.getInt("Index"),type(mob),
                pos.getX(),pos.getY(),pos.getZ())?p:null;
    }

    // A stale entity chunk must not pay out a second time after the ledger has been saved.
    @SubscribeEvent
    public void reloaded(net.minecraftforge.event.entity.EntityJoinLevelEvent event) {
        if(!event.loadedFromDisk() || !(event.getLevel() instanceof ServerLevel level)
                || !level.dimension().equals(ModDimensions.DUNGEON) || !(event.getEntity() instanceof Mob mob)
                || !mob.getPersistentData().contains(KEY))return;
        var tag=mob.getPersistentData().getCompound(KEY);
        var p=owner(level,mob,tag);
        if(BossEncounter.alreadySettled(p,tag.getString("Root"),tag.getInt("Index")))event.setCanceled(true);
    }

    // Forge publishes the native item batch before the final KILLED callback.
    // An empty or already cancelled event does not consume the permit. Do not
    // treat this as a kill, award new items, or interfere with other mobs.
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void drops(net.minecraftforge.event.entity.living.LivingDropsEvent event) {
        if(event.isCanceled()||event.getDrops().isEmpty()||!(event.getEntity() instanceof Mob mob)
                ||!(mob.level() instanceof ServerLevel level)||!level.dimension().equals(ModDimensions.DUNGEON)
                ||!mob.getPersistentData().contains(KEY))return;
        var tag=mob.getPersistentData().getCompound(KEY);
        var p=owner(level,mob,tag);
        if(p==null)return;
        if(!mob.isDeadOrDying()||!p.permitBossDrops(tag.getString("Root"),tag.getInt("Index"),type(mob))){
            event.setCanceled(true);
            return;
        }
        ExpeditionSavedData.get(level.getServer()).setDirty();
    }

    private static boolean trackedCaller(Mob mob) {
        return BossPhaseGate.trackedCaller(mob.level().dimension().equals(ModDimensions.DUNGEON),
                type(mob),mob.getPersistentData().getCompound(KEY).getString("Root"));
    }

    // Lethal overkill must still allow stage two. Never cancel the final stage's death.
    // The pure gate is the same decision BossPhaseGate.trackedCaller: the owner must also resolve.
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void preventSkippedPhase(LivingDeathEvent event) {
        if(event.getEntity() instanceof Mob mob && mob.level() instanceof ServerLevel level && trackedCaller(mob))
            interceptDeath(event,owner(level,mob,mob.getPersistentData().getCompound(KEY))!=null,mob::setHealth);
    }

    static void interceptDeath(LivingDeathEvent event,boolean owned,Consumer<Float> health) {
        if(!owned || event.isCanceled())return;
        event.setCanceled(true);
        health.accept(1f);
    }

    /** Hook the actual 1.7.5 transformation, never guess a parent from proximity or time. */
    public static boolean transition(Entity entity) {
        if(!(entity instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)
                || !trackedCaller(mob) || !BossPhaseGate.transitionEligible(mob.getHealth()))return false;
        if(!mob.isAlive())return true;
        var tag=mob.getPersistentData().getCompound(KEY);
        var p=owner(level,mob,tag);
        if(p==null)return true; // Never spawn an unbound successor if the directory cannot be resolved.
        if(replace(tag,level.getGameTime(),()->spawnSuccessor(level,mob,tag,p),
                child->level.getEntity(child.getUUID()),Entity::isAlive,mob::discard)) {
            level.playSound(null,mob.blockPosition(),SoundEvents.TOTEM_USE,SoundSource.HOSTILE,1,0.3f);
            level.sendParticles(ParticleTypes.LARGE_SMOKE,mob.getX(),mob.getY(),mob.getZ(),15,0.5,0.5,0.5,0.1);
        }
        return true;
    }

    // Set the retry window before the spawn callback. A cancelled insertion can still
    // return an entity, so compare the world lookup by reference before retiring stage one.
    static <T> boolean replace(CompoundTag tag,long now,Supplier<T> spawn,Function<T,T> lookup,
                               Predicate<T> alive,Runnable retire) {
        if(BossPhaseGate.retryBlocked(tag.getLong("RetryAfter"),now))return false;
        tag.putLong("RetryAfter",BossPhaseGate.nextRetry(now));
        T child=spawn.get();
        if(child==null || lookup.apply(child)!=child || !alive.test(child))return false;
        retire.run();
        return true;
    }

    private static Entity spawnSuccessor(ServerLevel level,Mob mob,CompoundTag tag,PortalRecord p) {
        var next=BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(BossEncounter.STAGE_TWO));
        if(next.isEmpty())return null;
        var successor=next.get().spawn(level,null,child->{
            if(child instanceof Mob replacement) {
                bind(replacement,p,tag.getInt("Index"),tag.getString("Root"));
                MechanicState.transfer(mob,replacement); // Inherit paid mechanics, never grant new ones.
                replacement.moveTo(mob.getX(),mob.getY(),mob.getZ(),mob.getYRot(),mob.getXRot());
                replacement.setYHeadRot(mob.getYHeadRot());
                replacement.setTarget(mob.getTarget());
            }
        },mob.blockPosition(),MobSpawnType.MOB_SUMMONED,false,false);
        return successor instanceof Mob ? successor : null;
    }

    // KILLED occurs at the end of the death sequence. Cancellation, unload, dimension change,
    // replacement/discard and the initial health crossing are never completion signals.
    @SubscribeEvent
    public void removed(EntityLeaveLevelEvent event) {
        if(!(event.getLevel() instanceof ServerLevel level) || !level.dimension().equals(ModDimensions.DUNGEON)
                || !(event.getEntity() instanceof Mob mob) || mob.getRemovalReason()!=Entity.RemovalReason.KILLED
                || !mob.getPersistentData().contains(KEY))return;
        var tag=mob.getPersistentData().getCompound(KEY);
        var p=owner(level,mob,tag);
        if(p==null)return;
        var root=tag.getString("Root");
        if(settleKilled(p,root,tag.getInt("Index"),type(mob),mob.isDeadOrDying()))
            ExpeditionSavedData.get(level.getServer()).setDirty();
    }

    // KILLED and owner are verified above. Field garrisons live in the pinned selection,
    // not in the raw dungeon spec. Use the same final form as the drop permit.
    static boolean settleKilled(PortalRecord p,String root,int index,String type,boolean dead) {
        return dead && index>=0 && p.phase()==PortalRecord.Phase.READY && BossEncounter.lastForm(p,root,type)
                && !BossEncounter.alreadySettled(p,root,index)
                && p.recordBossDefeat(BossEncounter.idFor(root,index));
    }
}
