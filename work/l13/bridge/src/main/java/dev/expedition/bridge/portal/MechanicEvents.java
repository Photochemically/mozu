package dev.expedition.bridge.portal;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.world.ModDimensions;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Event-driven combat mechanics for first-generation budget mobs. Everything happens on hurt
 * or attack events inside loaded pockets; there is no per-tick scan over dungeons. Feedback
 * reuses vanilla particles and sounds, is rate-limited per mob and stays server-authoritative;
 * a client-side presentation pass (connection lines, pulses, icons) is reserved for the
 * client batch — the server state changes here are the interface it will read.
 */
public final class MechanicEvents {
    private static final long SOUND_COOLDOWN_TICKS=8;
    private static final int MAX_COOLDOWNS_BEFORE_SWEEP=64;
    private static final Map<UUID,Long> soundCooldowns=new HashMap<>();

    @SubscribeEvent(priority=EventPriority.LOW)
    public void hurt(LivingHurtEvent event) {
        if(!(event.getEntity() instanceof Mob victim) || !(victim.level() instanceof ServerLevel level))return;
        var attacker=event.getSource().getEntity();
        double amount=event.getAmount();
        boolean dungeon=level.dimension().equals(ModDimensions.DUNGEON);
        // Armor: the pool takes min(pool, half) of every hit; overflow drains health normally.
        if(dungeon && MechanicState.has(victim,MechanicState.ARMOR)) {
            double pool=armorPool(victim);
            amount=MechanicState.absorbArmor(victim,amount);
            if(armorPool(victim)<pool) {
                if(armorPool(victim)<=0) {
                    level.playSound(null,victim.blockPosition(),SoundEvents.SHIELD_BREAK,SoundSource.HOSTILE,0.8f,0.9f);
                    level.sendParticles(ParticleTypes.CRIT,victim.getX(),victim.getY()+victim.getBbHeight()/2,victim.getZ(),8,0.3,0.3,0.3,0.1);
                } else if(soundReady(level,victim.getUUID())) {
                    level.sendParticles(ParticleTypes.CRIT,victim.getX(),victim.getY()+victim.getBbHeight()/2,victim.getZ(),2,0.2,0.2,0.2,0.05);
                }
            }
        }
        // Guard: another living guardian inside the radius shields this mob; guardians never
        // protect themselves or each other, so protection rings cannot form.
        if(dungeon && !MechanicState.has(victim,MechanicState.GUARD)) {
            var guardian=findGuardian(level,victim);
            if(guardian!=null) {
                amount*=1-MechanicState.GUARD_REDUCTION;
                level.sendParticles(ParticleTypes.ENCHANTED_HIT,victim.getX(),victim.getY()+victim.getBbHeight()/2,victim.getZ(),3,0.2,0.2,0.2,0.05);
                level.sendParticles(ParticleTypes.ENCHANTED_HIT,guardian.getX(),guardian.getY()+guardian.getBbHeight()/2,guardian.getZ(),3,0.2,0.2,0.2,0.05);
                if(soundReady(level,guardian.getUUID()))
                    level.playSound(null,guardian.blockPosition(),SoundEvents.SHIELD_BLOCK,SoundSource.HOSTILE,0.7f,1.2f);
            }
        }
        // Frenzy: a warning pulse in the upper band, then the timed boost at the trigger band.
        if(dungeon && MechanicState.has(victim,MechanicState.FRENZY)) {
            if(MechanicState.frenzyWarnGate(victim.getHealth(),(float)amount,victim.getMaxHealth(),
                    MechanicState.frenzyTriggered(victim),MechanicState.frenzyWarned(victim))) {
                MechanicState.markFrenzyWarned(victim);
                if(soundReady(level,victim.getUUID()))
                    level.playSound(null,victim.blockPosition(),SoundEvents.NOTE_BLOCK_BELL.get(),SoundSource.HOSTILE,0.7f,0.6f);
                level.sendParticles(ParticleTypes.ANGRY_VILLAGER,victim.getX(),victim.getY()+victim.getBbHeight()/2,victim.getZ(),6,0.35,0.35,0.35,0.02);
            } else if(MechanicState.frenzyTriggerGate(victim.getHealth(),(float)amount,victim.getMaxHealth(),
                    MechanicState.frenzyTriggered(victim))) {
                MechanicState.markFrenzyTriggered(victim);
                triggerFrenzy(level,victim);
            }
        }
        // Strong: final damage multiplier for the telegraphed attacker, feedback at the victim.
        if(attacker instanceof Mob mob && MechanicState.has(mob,MechanicState.STRONG)) {
            amount*=MechanicState.STRONG_MULTIPLIER;
            level.sendParticles(ParticleTypes.CRIT,victim.getX(),victim.getY()+victim.getBbHeight()/2,victim.getZ(),3,0.25,0.25,0.25,0.08);
        }
        if(amount!=event.getAmount())event.setAmount((float)amount);
    }

    /** Strong warning pulse at the start of an attack, before the hurt lands. */
    @SubscribeEvent(priority=EventPriority.LOW)
    public void attackWarning(LivingAttackEvent event) {
        if(event.getSource().getEntity() instanceof Mob attacker && attacker.level() instanceof ServerLevel level
                && MechanicState.has(attacker,MechanicState.STRONG) && soundReady(level,attacker.getUUID())) {
            level.playSound(null,attacker.blockPosition(),SoundEvents.NOTE_BLOCK_BASS.get(),SoundSource.HOSTILE,0.6f,0.6f);
            level.sendParticles(ParticleTypes.FLAME,attacker.getX(),attacker.getY()+attacker.getBbHeight()/2,attacker.getZ(),6,0.4,0.4,0.4,0.02);
        }
    }

    @SubscribeEvent
    public void stopped(ServerStoppedEvent event) {
        soundCooldowns.clear();
    }

    private static void triggerFrenzy(ServerLevel level,Mob mob) {
        mob.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,MechanicState.FRENZY_TICKS,1,false,true));
        mob.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST,MechanicState.FRENZY_TICKS,0,false,true));
        level.playSound(null,mob.blockPosition(),SoundEvents.RAVAGER_ROAR,SoundSource.HOSTILE,1f,0.8f);
        level.sendParticles(ParticleTypes.FLAME,mob.getX(),mob.getY()+mob.getBbHeight()/2,mob.getZ(),12,0.45,0.45,0.45,0.06);
    }

    private static double armorPool(Mob mob) {
        return mob.getPersistentData().getCompound(MechanicState.KEY).getDouble("ArmorPool");
    }

    private static Mob findGuardian(ServerLevel level,Mob victim) {
        var bounds=victim.getBoundingBox().inflate(MechanicState.GUARD_RADIUS);
        for(var entity:level.getEntitiesOfClass(Mob.class,bounds)) {
            if(entity!=victim && entity.isAlive() && MechanicState.has(entity,MechanicState.GUARD)
                    && MechanicState.guardApplies(entity.isAlive(),entity==victim,
                    MechanicState.has(victim,MechanicState.GUARD),victim.distanceToSqr(entity)))
                return entity;
        }
        return null;
    }

    private static boolean soundReady(ServerLevel level,UUID id) {
        long now=level.getGameTime();
        var last=soundCooldowns.get(id);
        if(last!=null && now-last<SOUND_COOLDOWN_TICKS)return false;
        if(soundCooldowns.size()>=MAX_COOLDOWNS_BEFORE_SWEEP)
            soundCooldowns.entrySet().removeIf(e->now-e.getValue()>=SOUND_COOLDOWN_TICKS);
        soundCooldowns.put(id,now);
        return true;
    }
}
