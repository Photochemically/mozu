package dev.expedition.exchange;

import java.util.*;
import com.mojang.logging.LogUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.ElderGuardian;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.WitherSkull;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.*;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import static dev.expedition.exchange.CounterBeat.*;
import static dev.expedition.exchange.CounterTell.*;

/** Opportunities in actual native attacks. Never start a second boss, edit AI or manufacture a hit. */
public final class BossCounters {
    private static final int LIMIT=48;
    private final Map<UUID,Duel> active=new HashMap<>();
    private final Map<UUID,Long> cooling=new HashMap<>();
    private final Set<UUID> beams=new HashSet<>();
    private long tick;

    private static boolean visible(Mob boss,ServerPlayer p){
        var l=p.serverLevel();
        // The other two corners cover every chunk of a short line of sight.
        return LightSite.loaded(l,p.blockPosition())!=null && LightSite.loaded(l,boss.blockPosition())!=null
            && LightSite.loaded(l,new net.minecraft.core.BlockPos(boss.getBlockX(),p.getBlockY(),p.getBlockZ()))!=null
            && LightSite.loaded(l,new net.minecraft.core.BlockPos(p.getBlockX(),boss.getBlockY(),boss.getBlockZ()))!=null
            && boss.hasLineOfSight(p);
    }
    private static final class Duel {
        final Mob boss;
        final ServerPlayer player;
        final ServerLevel level;
        final CounterBeat beat;
        double x,z;
        boolean bracing;
        Duel(Mob boss,ServerPlayer p){
            this.boss=boss;player=p;level=p.serverLevel();
            beat=new CounterBeat(boss instanceof ElderGuardian,CounterKit.worn(p));
        }
        boolean present(){
            return boss.isAlive() && !boss.isRemoved() && !boss.isNoAi() && !boss.isInvulnerable()
                && boss.level()==level && player.level()==level && LightCourt.survival(player)
                && boss.distanceToSqr(player)<=24*24
                && (!(boss instanceof WitherBoss w) || w.getInvulnerableTicks()==0);
        }
        boolean locked(){
            return boss.getTarget()==player && (!(boss instanceof ElderGuardian g)
                || g.hasActiveAttackTarget() && g.getActiveAttackTarget()==player);
        }
        void success(){
            draw(player,boss,beat,true);
            cue(player,won(beat.sea,beat.answer()),ChatFormatting.AQUA,1.92f);
        }
        boolean advance(){
            if(!present())return false;
            // The guardian drops its target immediately after firing. Only the earned riposte can outlive the lock.
            if(!locked()){
                beat.detach();
                if(!beat.echo())return false;
            }
            if(!beat.calling()){
                beat.step(false,false);
                return beat.live();
            }
            if(!visible(boss,player))return false;
            if(!bracing){x=player.getX();z=player.getZ();}
            bracing=player.isShiftKeyDown() && planted(player.getX()-x,player.getZ()-z,player.onGround(),player.isInWater());
            boolean facing=aimed(player.getLookAngle().dot(
                boss.getBoundingBox().getCenter().subtract(player.getEyePosition()).normalize()));
            boolean blocking=player.isBlocking();
            boolean focus=beat.paths().spell() && !blocking && !player.isShiftKeyDown()
                && player.getOffhandItem().isEmpty() && facing;
            beat.step(bracing,focus);
            if(blocking)beat.parry(true,player.getTicksUsingItem(),facing);
            if(beat.answer()!=Answer.OPEN){
                beat.retain(CounterKit.worn(player));
                if(!beat.paths().holds(beat.answer()))return false;
                success();
            }else if(beat.calling()){
                if(beat.age()==BRIGHT)cue(player,beat.paths().spell()?"◆ 重击、迎面举盾或空副手凝视":"◆ 重击或迎面举盾！",ChatFormatting.GOLD,1.7f);
                if(beat.age()%6==0)draw(player,boss,beat,false);
            }
            return beat.live();
        }
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void notice(LivingEvent.LivingTickEvent e){
        var entity=e.getEntity();
        if(!(entity instanceof ElderGuardian || entity instanceof WitherBoss)
                || !(entity.level() instanceof ServerLevel level) || !level.getServer().isSameThread())return;
        var boss=(Mob)entity;
        var id=boss.getUUID();
        boolean sea=boss instanceof ElderGuardian;
        if(sea){
            if(level.dimension()!=Level.OVERWORLD || boss.getType()!=EntityType.ELDER_GUARDIAN)return;
            if(!((ElderGuardian)boss).hasActiveAttackTarget()){beams.remove(id);return;}
            // Observe even the beams on cooldown. Never open a late opportunity halfway down a beam.
            if(!beams.add(id))return;
        }else if(boss.getType()!=EntityType.WITHER || boss.tickCount%5!=0
                || level.dimension()!=Level.OVERWORLD && level.dimension()!=Level.NETHER && level.dimension()!=Level.END
                || ((WitherBoss)boss).getInvulnerableTicks()>0)return;
        if(active.size()>=LIMIT || cooling.size()>=LIMIT*4 || cooling.containsKey(id)
                || !(boss.getTarget() instanceof ServerPlayer p) || !LightCourt.survival(p)
                || p.level()!=level || boss.distanceToSqr(p)>20*20 || active.values().stream().anyMatch(d->d.player==p)
                || boss.isNoAi() || !boss.isAlive() || !visible(boss,p))return;
        var d=new Duel(boss,p);
        if(!d.present() || !d.locked())return;
        cooling.put(id,tick+(sea?150:((WitherBoss)boss).isPowered()?150:200));
        active.put(id,d);
        cue(p,start(sea,d.beat.paths()),sea?ChatFormatting.AQUA:ChatFormatting.GOLD,.65f);
        draw(p,boss,d.beat,false);
    }
    @SubscribeEvent public void end(TickEvent.ServerTickEvent e){
        if(e.phase!=TickEvent.Phase.END)return;
        ++tick;
        if(!cooling.isEmpty())cooling.values().removeIf(until->until<=tick);
        if(active.isEmpty())return;
        for(var d:List.copyOf(active.values())){
            try{if(d.advance())continue;}
            catch(RuntimeException ex){LogUtils.getLogger().warn("Counter window interrupted",ex);}
            active.remove(d.boss.getUUID(),d);
        }
    }
    @SubscribeEvent public void changed(LivingEquipmentChangeEvent e){
        if(!e.getSlot().isArmor() || !(e.getEntity() instanceof ServerPlayer p) || active.isEmpty())return;
        for(var d:active.values())if(d.player==p)d.beat.retain(CounterKit.worn(p));
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void raise(AttackEntityEvent e){
        if(active.isEmpty() || !(e.getTarget() instanceof Mob mob) || mob.level().isClientSide)return;
        var d=active.get(mob.getUUID());
        if(d!=null && d.boss==mob && d.player==e.getEntity() && d.beat.bright() && d.present() && d.locked())
            d.beat.swing(tick,d.player.getAttackStrengthScale(.5f));
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void hit(LivingDamageEvent e){
        if(active.isEmpty() || !(e.getEntity() instanceof Mob mob) || mob.level().isClientSide
                || !(e.getSource().getEntity() instanceof ServerPlayer p) || !measurable(e.getAmount()))return;
        var d=active.get(mob.getUUID());
        if(d==null || d.boss!=mob || d.player!=p || !d.present())return;
        var beat=d.beat;
        boolean direct=e.getSource().is(DamageTypes.PLAYER_ATTACK) && e.getSource().getDirectEntity()==p;
        boolean shot=e.getSource().is(DamageTypeTags.IS_PROJECTILE)
            && e.getSource().getDirectEntity() instanceof Projectile projectile && projectile.getOwner()==p;
        if(!beat.echo() && (!direct || !beat.bright() || !d.locked() || p.distanceToSqr(mob)>4.5*4.5 || !visible(mob,p)))return;
        if(beat.echo())beat.retain(CounterKit.worn(p));
        float after=beat.strike(tick,e.getAmount(),direct,shot);
        if(after<=e.getAmount())return;
        e.setAmount(after);
        if(beat.answer()==Answer.STRIKE)d.success();
        else cue(p,"回光已尽",ChatFormatting.LIGHT_PURPLE,1.35f);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void guard(LivingAttackEvent e){
        if(active.isEmpty() || !(e.getEntity() instanceof ServerPlayer p) || !(e.getSource().getEntity() instanceof Mob boss)
                || !measurable(e.getAmount()))return;
        var d=active.get(boss.getUUID());
        if(d==null || d.boss!=boss || d.player!=p || !d.present() || !d.locked() || !d.beat.guard())return;
        var beat=d.beat;
        var hit=e.getSource();
        int before=beat.charges();
        if((beat.answer()==Answer.STEEL || beat.answer()==Answer.SPELL) && before>0)beat.retain(CounterKit.worn(p));
        if(beat.sea){
            if(hit.getDirectEntity()!=boss || !(hit.is(DamageTypes.INDIRECT_MAGIC) || hit.is(DamageTypes.MOB_ATTACK))
                    || !beat.beam(tick,hit.is(DamageTypes.INDIRECT_MAGIC)))return;
            if(before>0 && beat.answer()==Answer.STEEL && p.isUnderWater())
                p.setAirSupply(air(p.getAirSupply(),p.getMaxAirSupply()));
        }else if(!(hit.getDirectEntity() instanceof WitherSkull skull) || skull.getOwner()!=boss
                || !(hit.is(DamageTypes.WITHER_SKULL) || hit.is(DamageTypeTags.IS_EXPLOSION))
                || !beat.skull(tick,skull.getId()))return;
        e.setCanceled(true);
        if(before!=beat.charges())LightCourt.sound(p,1.18f);
    }
    @SubscribeEvent public void leave(EntityLeaveLevelEvent e){
        if(!(e.getLevel() instanceof ServerLevel))return;
        var entity=e.getEntity();
        if(entity instanceof ElderGuardian || entity instanceof WitherBoss){
            beams.remove(entity.getUUID());
            var d=active.get(entity.getUUID());
            if(d!=null && d.boss==entity)active.remove(entity.getUUID());
        }else if(entity instanceof ServerPlayer p)active.values().removeIf(d->d.player==p);
    }
    @SubscribeEvent public void stop(ServerStoppedEvent e){active.clear();cooling.clear();beams.clear();tick=0;}
}
