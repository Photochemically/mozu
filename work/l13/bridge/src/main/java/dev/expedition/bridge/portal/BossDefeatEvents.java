package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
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

    public static void bind(Mob mob,PortalRecord portal,int index,String root) {
        var tag=new CompoundTag();
        tag.putUUID("Portal",portal.id());
        tag.putUUID("Entity",mob.getUUID());
        tag.putInt("Pocket",portal.destination().nativePocketId());
        tag.putInt("Index",index);
        tag.putString("Root",root);
        mob.getPersistentData().put(KEY,tag);
        if(!mob.addTag(BossEncounter.tagFor(index)))throw new IllegalStateException("Cannot bind encounter");
        mob.setPersistenceRequired();
    }

    static void describe(Mob mob,PortalRecord portal,com.google.gson.JsonArray bosses) {
        if(!mob.getPersistentData().contains(KEY))return;
        var tag=mob.getPersistentData().getCompound(KEY);
        if(!tag.hasUUID("Portal") || !portal.id().equals(tag.getUUID("Portal")) || tag.getInt("Index")<0)return;
        var row=new com.google.gson.JsonObject();
        row.addProperty("encounter",BossEncounter.encounterId(tag.getInt("Index")));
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
                || !tag.contains("Index") || tag.getInt("Index")<0
                || !mob.getTags().contains(BossEncounter.tagFor(tag.getInt("Index"))))return null;
        var p=ExpeditionSavedData.get(level.getServer()).get(tag.getUUID("Portal"));
        if(p==null || p.kind()==PortalKind.GOLD || p.selection()==null || p.destination()==null
                || p.destination().nativePocketId()!=tag.getInt("Pocket")
                || !GoldPortalService.nativeIdentityMatches(level.getServer(),p))return null;
        var cfg=EncounterBudget.configFor(p.selection().content(),p.effectiveTier());
        return cfg!=null && cfg.role("boss")!=null && cfg.role("boss").entities().contains(tag.getString("Root")) ? p : null;
    }

    private static boolean trackedCaller(Mob mob) {
        return BossPhaseGate.trackedCaller(mob.level().dimension().equals(ModDimensions.DUNGEON),
                type(mob),mob.getPersistentData().getCompound(KEY).getString("Root"));
    }

    // Lethal overkill must still allow stage two. Never cancel the final stage's death.
    // The pure gate is the same decision BossPhaseGate.trackedCaller: the owner must also resolve.
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void preventSkippedPhase(LivingDeathEvent event) {
        if(event.getEntity() instanceof Mob mob && mob.level() instanceof ServerLevel level && trackedCaller(mob)
                && owner(level,mob,mob.getPersistentData().getCompound(KEY))!=null) {
            event.setCanceled(true);
            mob.setHealth(1);
        }
    }

    /** Hook the actual 1.7.5 transformation, never guess a parent from proximity or time. */
    public static boolean transition(Entity entity) {
        if(!(entity instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)
                || !trackedCaller(mob) || !BossPhaseGate.transitionEligible(mob.getHealth()))return false;
        if(!mob.isAlive())return true;
        var tag=mob.getPersistentData().getCompound(KEY);
        var p=owner(level,mob,tag);
        if(p==null)return true; // Never spawn an unbound successor if the directory cannot be resolved.
        if(BossPhaseGate.retryBlocked(tag.getLong("RetryAfter"),level.getGameTime()))return true;
        tag.putLong("RetryAfter",BossPhaseGate.nextRetry(level.getGameTime()));
        var next=BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(BossEncounter.STAGE_TWO));
        if(next.isEmpty())return true;
        var pos=mob.blockPosition();
        var successor=next.get().spawn(level,null,child->{
            if(child instanceof Mob replacement) {
                bind(replacement,p,tag.getInt("Index"),BossEncounter.CALLER);
                replacement.moveTo(mob.getX(),mob.getY(),mob.getZ(),mob.getYRot(),mob.getXRot());
                replacement.setYHeadRot(mob.getYHeadRot());
                replacement.setTarget(mob.getTarget());
            }
        },pos,MobSpawnType.MOB_SUMMONED,false,false);
        // Forge admission can be cancelled. Keep the original until the exact successor is present.
        if(successor instanceof Mob child && level.getEntity(child.getUUID())==child && child.isAlive()) {
            mob.discard();
            level.playSound(null,pos,SoundEvents.TOTEM_USE,SoundSource.HOSTILE,1,0.3f);
            level.sendParticles(ParticleTypes.LARGE_SMOKE,mob.getX(),mob.getY(),mob.getZ(),15,0.5,0.5,0.5,0.1);
        }
        return true;
    }

    // KILLED occurs at the end of the death sequence. Cancellation, unload, dimension change,
    // replacement/discard and the initial health crossing are never completion signals.
    @SubscribeEvent
    public void removed(EntityLeaveLevelEvent event) {
        if(!(event.getLevel() instanceof ServerLevel level) || !level.dimension().equals(ModDimensions.DUNGEON)
                || !(event.getEntity() instanceof Mob mob) || mob.getRemovalReason()!=Entity.RemovalReason.KILLED
                || !mob.getPersistentData().contains(KEY))return;
        var tag=mob.getPersistentData().getCompound(KEY);
        if(!BossEncounter.terminal(tag.getString("Root"),type(mob),true,mob.isDeadOrDying()))return;
        var p=owner(level,mob,tag);
        if(p!=null && p.recordBossDefeat(BossEncounter.encounterId(tag.getInt("Index"))))
            ExpeditionSavedData.get(level.getServer()).setDirty();
    }
}
