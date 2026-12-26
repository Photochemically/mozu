package dev.expedition.bridge.portal;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.damagesource.DamageSource;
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
                           float before,Mob attacker,Mob guardian,Mob symbiont,float quoted,int category) {}
    private static final Map<LivingEntity,Pending> pending=new IdentityHashMap<>();
    private final Map<UUID,Long> sounds=new HashMap<>();
    /** A transferred symbiosis share still goes through the partner's own defenses, but never re-splits. */
    private static SharedDamage.Receipt transfer;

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
        Mob symbiont=null;
        double armor=0;
        double adaptResist=0;
        boolean frenzy=false;
        int category=-1;
        if(victim instanceof Mob mob) {
            if(!source.is(DamageTypeTags.BYPASSES_ARMOR) && MechanicState.has(mob,MechanicState.ARMOR))
                armor=state(mob).getDouble("ArmorPool");
            if(!source.is(DamageTypeTags.BYPASSES_RESISTANCE)) {
                guard=MechanicState.activeGuardian(level,mob);
                if(transfer==null && MechanicState.has(mob,MechanicState.SYMBIOSIS))
                    symbiont=MechanicState.activeSymbiont(level,mob);
                if(MechanicState.has(mob,MechanicState.ADAPTATION)) {
                    category=MechanicDamage.category(source);
                    adaptResist=MechanicDamage.resist(state(mob),category);
                }
            }
            frenzy=MechanicState.has(mob,MechanicState.FRENZY);
        }
        if(!MechanicDamage.needsSettlement(strong!=null || guard!=null || armor>0 || frenzy || symbiont!=null,category))return;
        var hit=MechanicDamage.quote(event.getAmount(),strong!=null,guard!=null,armor,symbiont!=null,adaptResist);
        // Quote the full local loss until a secondary hit is actually accepted. Cancellation
        // and refusal must never leave the victim with an unearned half-price hit.
        float full=hit.partner()>0 ? MechanicDamage.quote(event.getAmount(),strong!=null,guard!=null,armor,false,adaptResist).damage()
                : hit.damage();
        event.setAmount(full);
        pending.put(victim,new Pending(level,event,hit,victim.getHealth(),strong,guard,symbiont,
                full,category));
    }

    /** Called at ForgeHooks.onLivingDamage RETURN, before vanilla subtracts health. */
    public static float afterDispatch(LivingEntity victim,DamageSource source,float full) {
        if(!(victim instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)
                || !level.getServer().isSameThread())return full;
        var p=pending.get(mob);
        boolean matches=p!=null && p.event.getSource()==source && p.level==level;
        if(transfer!=null) {
            if(transfer.mob==mob && transfer.source==source)
                transfer.result(full,matches && p.hit.damage()==0 && p.hit.absorbed()>0 && p.hit.accepted(p.event));
            return full;
        }
        if(!matches || p.symbiont==null || !p.hit.accepted(p.event) || !(full>0)
                || MechanicState.activeSymbiont(level,mob)!=p.symbiont)return full;
        float loss=SharedDamage.settle(full,p.quoted,p.hit.partner(),amount->{
            transfer=new SharedDamage.Receipt(p.symbiont,source);
            try { return SharedDamage.deliver(transfer,(float)amount); }
            finally { transfer=null; }
        });
        if(loss<full) {
            p.event.setAmount(loss);
            CombatCueSync.INSTANCE.pulse(mob,CombatCue.SHARE);
        }
        return loss;
    }

    // An equal-priority listener can still cancel the event. Defer spending, effects and
    // one-shot flags until dispatch has finished. A break can settle even at zero health damage.
    private void settle(LivingEntity victim) {
        var p=pending.remove(victim);
        if(p==null || !p.hit.accepted(p.event))return;
        var level=p.level;
        if(p.attacker!=null) {
            state(p.attacker).remove("StrikeTarget");
            CombatCueSync.INSTANCE.pulse(p.attacker,CombatCue.STRIKE);
            particles(level,victim,ParticleTypes.CRIT,3);
        }
        if(p.guardian!=null && soundReady(level,p.guardian)) {
            particles(level,victim,ParticleTypes.ENCHANTED_HIT,3);
            particles(level,p.guardian,ParticleTypes.ENCHANTED_HIT,3);
            level.playSound(null,p.guardian.blockPosition(),SoundEvents.SHIELD_BLOCK,SoundSource.HOSTILE,0.7f,1.2f);
        }
        if(!(victim instanceof Mob mob))return;
        if(p.hit.absorbed()>0 && p.hit.commitArmor(p.event,state(mob))>0) {
            boolean broken=MechanicState.armorBroken(mob);
            CombatCueSync.INSTANCE.pulse(mob,broken?CombatCue.BREAK:CombatCue.ABSORB);
            if(broken) {
                level.playSound(null,mob.blockPosition(),SoundEvents.SHIELD_BREAK,SoundSource.HOSTILE,0.8f,0.9f);
                particles(level,mob,ParticleTypes.CRIT,8);
            } else if(soundReady(level,mob))particles(level,mob,ParticleTypes.CRIT,2);
        }
        // Adaptation builds only from effective health damage; the shared half also counts for
        // the victim, while the partner builds its own stacks through its own settlement.
        if(p.category>=0 && MechanicState.has(mob,MechanicState.ADAPTATION)
                && MechanicDamage.recordHit(state(mob),p.category,p.event.getAmount())>0)
            CombatCueSync.INSTANCE.pulse(mob,CombatCue.ADAPT);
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
        if(!MechanicState.needsTick(mob.getTags()))return;
        MechanicState.repairMirror(level,mob,now);
        if(GuardFollowGoal.needsFollow(mob))GuardFollowGoal.attach(mob);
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
        // Adaptation resistance decays while no matching damage arrives; never below zero.
        if(MechanicState.has(mob,MechanicState.ADAPTATION)) {
            var adapt=state(mob).getCompound(MechanicState.ADAPT);
            MechanicDamage.decay(state(mob),adapt.getDouble("Decay"));
        }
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
    @SubscribeEvent public void stopped(ServerStoppedEvent event){pending.clear();sounds.clear();transfer=null;}
}
