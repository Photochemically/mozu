package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.PumpkinHazard.Origin;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.*;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.storage.LevelData;
import net.minecraftforge.event.entity.EntityStruckByLightningEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.*;
import org.dimdev.dimdoors.world.ModDimensions;

import static dev.expedition.bridge.domain.PocketMovement.Signal.*;

/** Source-specific effects. No global "current explosion", dimension-wide lightning ban or chunk tickets. */
public final class PumpkinHazardEvents {
    private static final String BOLT="expedition_bridge:pumpkin_bolt";
    private static final String FUSE="expedition_bridge:pumpkin_fuse";
    private static final String BOMB="born_in_chaos_v1:living_bomb";

    private static PortalRecord site(ServerLevel level,BlockPos pos) {
        if(level.dimension()!=ModDimensions.DUNGEON || !level.getServer().isSameThread())return null;
        var p=InstanceSpawnGuard.ownerAt(level,pos);
        return PumpkinTrigger.pilot(p)?p:null;
    }

    private static boolean tracked(Entity e) {
        return PumpkinFollowers.marked(e) || PumpkinPhases.managedSplit(e);
    }

    private static boolean valid(ServerLevel level,PortalRecord p) {
        return PumpkinHazard.live(p) && level.dimension()==ModDimensions.DUNGEON
                && level.getServer().isSameThread() && GoldPortalService.nativeIdentityMatches(level.getServer(),p);
    }

    private static void record(PortalRecord p,PocketMovement.Signal signal) {
        if(p!=null)p.movement().record(signal);
    }

    private static boolean participant(ServerLevel level,PortalRecord p,Entity target) {
        if(p==null || target.level()!=level || !target.isAlive() || target.isSpectator()
                || level.getEntity(target.getUUID())!=target || site(level,target.blockPosition())!=p
                || !PumpkinPhases.inside(level,p,target.getBoundingBox()))return false;
        if(target instanceof ServerPlayer)return PumpkinHazard.visitor(p,target.getUUID());
        return target instanceof Mob mob && PumpkinHazard.actor(p,mob.getUUID(),PumpkinPhases.id(mob.getType()))
                && (PumpkinFollowers.marked(mob)?PumpkinFollowers.member(level,mob):PumpkinPhases.owner(level,mob))==p;
    }

    /** May locate the original counter after a dimension change. This alone never authorizes damage. */
    private static PortalRecord recorded(ServerLevel level,Entity carrier,String key) {
        if(!level.getServer().isSameThread())return null;
        var origin=Origin.read(carrier.getPersistentData().getCompound(key));
        if(origin==null)return null;
        var p=ExpeditionSavedData.get(level.getServer()).get(origin.portal());
        return origin.matches(p,carrier.getUUID())?p:null;
    }

    private static PortalRecord resolve(ServerLevel level,Entity carrier,String key) {
        if(level.dimension()!=ModDimensions.DUNGEON || carrier.level()!=level)return null;
        var p=recorded(level,carrier,key);
        return valid(level,p) && site(level,carrier.blockPosition())==p?p:null;
    }

    public static boolean bolt(Entity entity) {
        return entity.getTags().contains(BOLT) || entity.getPersistentData().contains(BOLT);
    }

    public static boolean addBolt(ServerLevel level,Entity entity,Entity parent) {
        if(!level.getServer().isSameThread() || parent.level()!=level || entity.level()!=level)return false;
        var at=site(level,entity.blockPosition());
        if(at==null && site(level,parent.blockPosition())==null && !tracked(parent))
            return level.addFreshEntity(entity);
        var p=parent instanceof Mob mob?PumpkinPhases.owner(level,mob):null;
        if(!(entity instanceof LightningBolt) || !valid(level,p) || at!=p
                || !PumpkinHazard.transition(p,parent.getUUID(),PumpkinPhases.id(parent.getType()))
                || !PumpkinPhases.inside(level,p,entity.getBoundingBox())) {
            record(p==null?at:p,PUMPKIN_BOLT_DENIED);
            return false;
        }
        // Retain terrain protection and deny target admission even if another handler strips ForgeData.
        entity.addTag(BOLT);
        entity.getPersistentData().put(BOLT,Origin.of(p,entity.getUUID()).save());
        boolean joined=level.addFreshEntity(entity);
        record(p,joined?PUMPKIN_BOLT_JOINED:PUMPKIN_BOLT_DENIED);
        return joined;
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void strike(EntityStruckByLightningEvent event) {
        var bolt=event.getLightning();
        if(!(bolt.level() instanceof ServerLevel level) || !bolt(bolt))return;
        var p=resolve(level,bolt,BOLT);
        if(p==null || !PumpkinPhases.inside(level,p,bolt.getBoundingBox()) || !participant(level,p,event.getEntity())) {
            event.setCanceled(true);
            record(p,PUMPKIN_STRIKE_DENIED);
        } else record(p,PUMPKIN_STRIKE_ALLOWED);
    }

    public static void weather(LevelData data,boolean raining,Entity parent) {
        if(parent.level() instanceof ServerLevel level
                && (site(level,parent.blockPosition())!=null || tracked(parent)))return;
        data.setRaining(raining);
    }

    /** Called only inside the two Lord attack procedures, never on every LivingAttackEvent. */
    public static boolean allowAttack(Entity source,Entity victim) {
        if(source==null || victim==null || !(source.level() instanceof ServerLevel level))return true;
        if(!level.getServer().isSameThread() || victim.level()!=level)return false;
        var p=site(level,source.blockPosition());
        var at=site(level,victim.blockPosition());
        if(p==null && at==null && !tracked(source))return true;
        if(valid(level,p) && participant(level,p,source) && participant(level,p,victim)
                && PumpkinHazard.caster(p,source.getUUID(),PumpkinPhases.id(source.getType())))return true;
        record(p==null?at:p,PUMPKIN_ATTACK_DENIED);
        return false;
    }

    private static boolean bomb(MobEffectInstance effect) {
        return effect!=null && BOMB.equals(String.valueOf(BuiltInRegistries.MOB_EFFECT.getKey(effect.getEffect())));
    }

    /** A fresh, unrelated application after milk, hat or expiry must not inherit a previous fuse. */
    @SubscribeEvent
    public void fresh(MobEffectEvent.Added event) {
        if(event.getOldEffectInstance()==null && event.getEntity().level() instanceof ServerLevel
                && bomb(event.getEffectInstance()))event.getEntity().getPersistentData().remove(FUSE);
    }

    public static boolean arm(LivingEntity target,MobEffectInstance effect,Entity source) {
        if(!allowAttack(source,target))return false;
        if(!(target.level() instanceof ServerLevel level))return target.addEffect(effect);
        var p=site(level,target.blockPosition());
        if(p==null)return target.addEffect(effect);
        if(!bomb(effect) || target.hasEffect(effect.getEffect()))return false;
        boolean applied=target.addEffect(effect);
        if(applied && target.hasEffect(effect.getEffect())) {
            target.getPersistentData().put(FUSE,Origin.of(p,target.getUUID()).save());
            record(p,PUMPKIN_FUSE_ARMED);
        }
        return applied;
    }

    /** Called at the native detonation branch only. Cancel the whole tail, including damage and cleanses. */
    public static boolean allowFuse(Entity carrier) {
        if(!(carrier.level() instanceof ServerLevel level))return true;
        var at=site(level,carrier.blockPosition());
        if(!carrier.getPersistentData().contains(FUSE) && at==null)return true;
        var p=resolve(level,carrier,FUSE);
        if(p!=null && p.pumpkin().claim().branch()==PumpkinTrigger.Branch.LORD
                && participant(level,p,carrier))return true;
        var original=recorded(level,carrier,FUSE);
        record(original==null?at:original,PUMPKIN_FUSE_DENIED);
        return false;
    }

    private static boolean managed(ServerLevel level,Entity carrier) {
        return carrier.getPersistentData().contains(FUSE) || site(level,carrier.blockPosition())!=null
                || tracked(carrier);
    }

    private static PortalRecord explosionOwner(ServerLevel level,Entity carrier,boolean delayed) {
        if(delayed) {
            var p=resolve(level,carrier,FUSE);
            return p!=null && p.pumpkin().claim().branch()==PumpkinTrigger.Branch.LORD
                    && participant(level,p,carrier)?p:null;
        }
        if(!(carrier instanceof Mob mob) || mob.getRemovalReason()!=Entity.RemovalReason.DISCARDED)return null;
        var p=PumpkinFollowers.member(level,mob);
        return valid(level,p) && PumpkinHazard.discardedBomb(p,mob.getUUID(),PumpkinPhases.id(mob.getType()))?p:null;
    }

    /** This source is specific to one null-causer explosion, including during nested Forge callbacks. */
    private static final class ArenaBlast extends DamageSource {
        final PortalRecord arena;
        ArenaBlast(ServerLevel level,PortalRecord arena) {
            super(level.damageSources().explosion(null,null).typeHolder());
            this.arena=arena;
        }
    }

    public static Explosion explode(Level world,Entity cause,double x,double y,double z,float power,
                                    Level.ExplosionInteraction mode,Entity carrier,boolean delayed) {
        if(!(world instanceof ServerLevel level))return world.explode(cause,x,y,z,power,mode);
        if(!level.getServer().isSameThread() || carrier.level()!=level)return null;
        var at=site(level,BlockPos.containing(x,y,z));
        if(at==null && !managed(level,carrier))return world.explode(cause,x,y,z,power,mode);
        var p=explosionOwner(level,carrier,delayed);
        // Vanilla checks a 2 * power box plus one block. Allow one more for rounding and edge probes.
        int radius=PumpkinHazard.chunkMargin(power);
        if(p==null || at!=p || cause!=null || radius==0 || !level.hasChunksAt(
                BlockPos.containing(x-radius,y,z-radius),BlockPos.containing(x+radius,y,z+radius))) {
            record(at,PUMPKIN_BLAST_DENIED);
            return null; // All five native callers discard the result.
        }
        record(p,PUMPKIN_BLAST_ATTEMPT);
        return level.explode(null,new ArenaBlast(level,p),null,x,y,z,power,false,Level.ExplosionInteraction.NONE);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void detonate(ExplosionEvent.Detonate event) {
        if(!(event.getExplosion().getDamageSource() instanceof ArenaBlast blast))return;
        event.getAffectedBlocks().clear();
        if(!(event.getLevel() instanceof ServerLevel level) || !valid(level,blast.arena)) {
            event.getAffectedEntities().clear();
            return;
        }
        event.getAffectedEntities().removeIf(e -> !participant(level,blast.arena,e));
        record(blast.arena,PUMPKIN_BLAST_FILTERED);
    }

    public static boolean flame(LivingEntity target,MobEffectInstance effect,Entity carrier,boolean delayed) {
        if(!(target.level() instanceof ServerLevel level))return target.addEffect(effect);
        if(carrier.level()!=level || !level.getServer().isSameThread())return false;
        var at=site(level,target.blockPosition());
        if(at==null && !managed(level,carrier))return target.addEffect(effect);
        var p=explosionOwner(level,carrier,delayed);
        if(p==null || !participant(level,p,target)) {
            record(p==null?at:p,PUMPKIN_FLAME_DENIED);
            return false;
        }
        return target.addEffect(effect);
    }
}
