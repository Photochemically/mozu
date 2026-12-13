package dev.expedition.bridge.portal;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.world.ModDimensions;
import java.util.*;

/** Final post-mitigation damage only. No world scans or chunk loads. */
public final class MechanicEvents {
    private record Pending(ServerLevel level,LivingDamageEvent event,MechanicDamage.Hit hit,
                           float before,Mob attacker,Mob guardian) {}
    private final Map<LivingEntity,Pending> pending=new IdentityHashMap<>();
    private final Map<UUID,Long> sounds=new HashMap<>();

    private static CompoundTag state(Mob mob) {
        return mob.getPersistentData().getCompound(MechanicState.KEY);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void damage(LivingDamageEvent event) {
        var victim=event.getEntity();
        if(!(victim.level() instanceof ServerLevel level) || !level.dimension().equals(ModDimensions.DUNGEON)
                || !level.getServer().isSameThread())return;
        // Settle a prior hit before another player hits the same entity in this tick.
        settle(victim);
        var source=event.getSource();
        if(event.isCanceled() || !(event.getAmount()>0) || !Float.isFinite(event.getAmount())
                || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY))return;
        Mob strong=null;
        // Victims include players. Projectiles, summons and indirect damage never inherit a strike.
        if(source.getDirectEntity() instanceof Mob attacker && source.getEntity()==attacker
                && attacker.level()==level && attacker.getTarget()==victim
                && (source.is(DamageTypes.MOB_ATTACK) || source.is(DamageTypes.MOB_ATTACK_NO_AGGRO))
                && MechanicState.has(attacker,MechanicState.STRONG)
                && MechanicDamage.strikeReady(state(attacker),victim.getUUID(),level.getGameTime()))strong=attacker;
        Mob guard=null;
        double armor=0;
        boolean frenzy=false;
        if(victim instanceof Mob mob) {
            if(!source.is(DamageTypeTags.BYPASSES_ARMOR) && MechanicState.has(mob,MechanicState.ARMOR))
                armor=state(mob).getDouble("ArmorPool");
            if(!source.is(DamageTypeTags.BYPASSES_RESISTANCE))guard=guardian(level,mob);
            frenzy=MechanicState.has(mob,MechanicState.FRENZY);
        }
        if(strong==null && guard==null && armor<=0 && !frenzy)return;
        var hit=MechanicDamage.quote(event.getAmount(),strong!=null,guard!=null,armor);
        event.setAmount(hit.damage());
        pending.put(victim,new Pending(level,event,hit,victim.getHealth(),strong,guard));
    }

    // An equal-priority listener can still cancel the event. Defer spending, effects and
    // one-shot flags until dispatch has finished. Keep only touched entities, at most one tick.
    private void settle(LivingEntity victim) {
        var p=pending.remove(victim);
        if(p==null || !p.hit.accepted(p.event))return;
        var level=p.level;
        if(p.attacker!=null) {
            state(p.attacker).remove("StrikeTarget");
            particles(level,victim,ParticleTypes.CRIT,3);
        }
        if(p.guardian!=null && soundReady(level,p.guardian)) {
            particles(level,victim,ParticleTypes.ENCHANTED_HIT,3);
            particles(level,p.guardian,ParticleTypes.ENCHANTED_HIT,3);
            level.playSound(null,p.guardian.blockPosition(),SoundEvents.SHIELD_BLOCK,SoundSource.HOSTILE,0.7f,1.2f);
        }
        if(!(victim instanceof Mob mob))return;
        if(p.hit.absorbed()>0 && p.hit.commitArmor(p.event,state(mob))>0) {
            if(MechanicState.armorBroken(mob)) {
                level.playSound(null,mob.blockPosition(),SoundEvents.SHIELD_BREAK,SoundSource.HOSTILE,0.8f,0.9f);
                particles(level,mob,ParticleTypes.CRIT,8);
            } else if(soundReady(level,mob))particles(level,mob,ParticleTypes.CRIT,2);
        }
        if(mob.isAlive() && MechanicState.has(mob,MechanicState.FRENZY)
                && MechanicDamage.frenzyHit(state(mob),p.before,p.event.getAmount(),mob.getMaxHealth(),level.getGameTime())) {
            level.playSound(null,mob.blockPosition(),SoundEvents.NOTE_BLOCK_BELL.get(),SoundSource.HOSTILE,0.7f,0.6f);
            particles(level,mob,ParticleTypes.ANGRY_VILLAGER,6);
        }
    }

    @SubscribeEvent
    public void tick(LivingEvent.LivingTickEvent event) {
        if(!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)
                || !level.dimension().equals(ModDimensions.DUNGEON) || !mob.isAlive())return;
        long now=level.getGameTime();
        if(MechanicState.has(mob,MechanicState.FRENZY) && MechanicDamage.frenzyDue(state(mob),now)) {
            mob.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,MechanicState.FRENZY_TICKS,1,false,true));
            mob.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST,MechanicState.FRENZY_TICKS,0,false,true));
            level.playSound(null,mob.blockPosition(),SoundEvents.RAVAGER_ROAR,SoundSource.HOSTILE,1f,0.8f);
            particles(level,mob,ParticleTypes.FLAME,12);
        }
        if(MechanicState.has(mob,MechanicState.STRONG)) {
            var target=mob.getTarget();
            UUID id=target!=null && target.isAlive() && target.level()==level && mob.distanceToSqr(target)<=36
                    && mob.hasLineOfSight(target) ? target.getUUID() : null;
            if(MechanicDamage.warnStrike(state(mob),id,now)) {
                if(soundReady(level,mob))level.playSound(null,mob.blockPosition(),SoundEvents.NOTE_BLOCK_BASS.get(),SoundSource.HOSTILE,0.6f,0.6f);
                particles(level,mob,ParticleTypes.FLAME,6);
            }
        }
    }

    private static Mob guardian(ServerLevel level,Mob victim) {
        if(!victim.getTags().contains(MechanicState.GUARDED) || !MechanicState.owned(victim)
                || MechanicState.has(victim,MechanicState.GUARD))return null;
        var data=state(victim);
        if(data.hasUUID("Guardian") && level.getEntity(data.getUUID("Guardian")) instanceof Mob guard
                && MechanicState.has(guard,MechanicState.GUARD) && MechanicState.linked(state(guard),data)
                && MechanicState.guardApplies(guard.isAlive(),guard==victim,false,victim.distanceToSqr(guard)))return guard;
        return null;
    }

    private static void particles(ServerLevel level,LivingEntity entity,net.minecraft.core.particles.SimpleParticleType kind,int n) {
        level.sendParticles(kind,entity.getX(),entity.getY()+entity.getBbHeight()/2,entity.getZ(),n,0.3,0.3,0.3,0.06);
    }

    private boolean soundReady(ServerLevel level,Mob mob) {
        long now=level.getGameTime();
        UUID id=mob.getUUID();
        if(now<sounds.getOrDefault(id,0L))return false;
        if(sounds.size()>=64)sounds.entrySet().removeIf(e->e.getValue()<=now);
        sounds.put(id,now+8);
        return true;
    }

    private void flush() {
        if(!pending.isEmpty())for(var victim:List.copyOf(pending.keySet()))settle(victim);
    }
    @SubscribeEvent public void end(TickEvent.ServerTickEvent event) {
        if(event.phase==TickEvent.Phase.END)flush();
    }
    @SubscribeEvent public void leave(EntityLeaveLevelEvent event) {
        if(event.getLevel() instanceof ServerLevel level && level.getServer().isSameThread()
                && event.getEntity() instanceof LivingEntity living)settle(living);
    }
    @SubscribeEvent public void stopping(ServerStoppingEvent event){flush();}
    @SubscribeEvent public void stopped(ServerStoppedEvent event){pending.clear();sounds.clear();}
}
