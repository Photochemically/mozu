package dev.expedition.exchange;

import java.util.*;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.EntityTeleportEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingKnockBackEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import static dev.expedition.exchange.AfterglowRhythm.*;
import static dev.expedition.exchange.LimboBackdrop.Piece;

/** A shadow borrowed from a hostile, naturally marked Enderman. No search for players or entity scans. */
public final class AfterglowHunt {
    private static final Map<UUID,Cast> active=new LinkedHashMap<>();
    static boolean targets(ServerPlayer p){
        return !active.isEmpty() && active.values().stream().anyMatch(c->c.target==p && !c.closed);
    }
    private static final class Cast {
        final EnderMan mob;
        final ServerPlayer target;
        final ServerLevel level;
        final AfterglowRhythm rhythm;
        final LightScene warning=new LightScene();
        BlockPos mark;
        DamageSource pulse;
        final SeatRite.Turn turn=new SeatRite.Turn();
        boolean closed,echo;
        Cast(EnderMan mob,ServerPlayer target,BlockPos anchor){
            this.mob=mob;this.target=target;level=target.serverLevel();mark=anchor;
            rhythm=new AfterglowRhythm(WorldRules.faded(mob.getPersistentData()));
        }
        void close(){closed=true;warning.clear();}
        boolean bound(){
            return !closed && mob.getTarget()==target && mob.level()==level && target.level()==level &&
                mob.isAlive() && !mob.isRemoved() && !mob.isNoAi() && LightCourt.survival(target) &&
                mob.distanceToSqr(target)<=14*14 && WorldEvents.echo(mob) && WorldRules.outside(mob.getX(),mob.getZ());
        }
        void tell(){
            boolean again=rhythm.beat()==Beat.RETURN;
            echo=again && VacantWatch.canAnswer(target);
            var sign=outline(again);
            if(echo)for(int i=-3;i<=3;i++)sign.add(new Piece("ochre_froglight",i*.22f,.08f,0,.09f,.085f,i==0?.41f:.18f));
            warning.show(target,mark,rhythm.beat().ordinal(),sign);
            LightCourt.sound(target,again?.64f:1.28f);
            LightCourt.hint(target,echo?"红影 · 离框、迎面举盾，或主手握余响，空副手，背对残照蹲稳。":again?"残照又锁住了你的脚步。移出红框或迎面举盾。":
                "残照 · 离开紫框，或面向残照举盾截断。");
        }
        boolean advance(){
            if(!bound())return false;
            if(rhythm.pinned())mob.getNavigation().stop();
            if(rhythm.tells() && rhythm.left()==10)LightCourt.sound(target,1.88f);
            if(echo && rhythm.beat()==Beat.RETURN){
                double dot=SeatRite.aim(target.getYRot(),mob.getX()-target.getX(),mob.getZ()-target.getZ());
                boolean insideMark=inside(target.getX()-mark.getX()-.5,target.getY()-mark.getY(),target.getZ()-mark.getZ()-.5);
                turn.tick(true,VacantWatch.holding(target),insideMark && target.isShiftKeyDown() && target.onGround()
                    && target.containerMenu==target.inventoryMenu && !target.isInWaterOrBubble() && !target.isInLava(),dot);
            }
            if(!rhythm.tick())return rhythm.beat()!=Beat.DONE;
            warning.clear();
            if(!floor(level,mark) || !visible(level,mob,target))return false;
            var look=target.getLookAngle();
            var result=answer(inside(target.getX()-mark.getX()-.5,target.getY()-mark.getY(),target.getZ()-mark.getZ()-.5),
                target.isBlocking(),facing(look.x,look.z,mob.getX()-target.getX(),mob.getZ()-target.getZ()));
            boolean answered=echo && turn.answers(rhythm.beat()==Beat.RETURN,VacantWatch.canAnswer(target),result==Answer.HIT);
            if(answered)result=Answer.BLOCK;
            if(result==Answer.HIT){
                pulse=level.damageSources().mobAttack(mob);
                try{target.hurt(pulse,7);}
                finally{pulse=null;}
                if(!bound())return false;
            }
            BlockPos next=result!=Answer.BLOCK && rhythm.beat()==Beat.MARK?anchor(target):null;
            rhythm.resolve(result,next!=null);
            if(rhythm.tells()){mark=next;tell();}
            else {
                if(result!=Answer.HIT){
                    LightCourt.sound(target,1.95f);
                    LightCourt.hint(target,answered?"空席上的人替你挨了这一下。回头！":result==Answer.BLOCK?"盾面截断了残照。趁现在还击！":"残照扑空了。");
                }
            }
            return true;
        }
    }
    static List<Piece> outline(boolean again){
        var pieces=new ArrayList<Piece>();
        String edge=again?"red_concrete":"amethyst_block";
        for(int sign:new int[]{-1,1}){
            float pos=sign*(float)HALF;
            pieces.add(new Piece(edge,pos,.055f,0,.115f,.08f,3.1f));
            pieces.add(new Piece(edge,0,.055f,pos,2.88f,.08f,.115f));
            for(int other:new int[]{-1,1})
                pieces.add(new Piece("pearlescent_froglight",pos,.04f,other*1.5f,.15f,.36f,.15f));
        }
        return pieces;
    }
    static boolean floor(ServerLevel l,BlockPos p){
        return LightSite.stands(LightSite.loaded(l,p),p,false);
    }
    // Require a walkable way out of the square. Never suggest dodging across the void.
    static boolean escape(java.util.function.BiPredicate<Integer,Integer> clear){
        for(int d:new int[]{-1,1})
            if(clear.test(d,0) && clear.test(2*d,0) || clear.test(0,d) && clear.test(0,2*d))return true;
        return false;
    }
    private static BlockPos anchor(ServerPlayer p){
        var pos=p.blockPosition();
        if(!p.onGround() || !floor(p.serverLevel(),pos))return null;
        return escape((x,z)->floor(p.serverLevel(),pos.offset(x,0,z)))?pos:null;
    }
    private static boolean visible(ServerLevel level,EnderMan mob,ServerPlayer player){
        if(LightSite.loaded(level,mob.blockPosition())==null || LightSite.loaded(level,player.blockPosition())==null
                || LightSite.loaded(level,new BlockPos(mob.getBlockX(),mob.getBlockY(),player.getBlockZ()))==null
                || LightSite.loaded(level,new BlockPos(player.getBlockX(),player.getBlockY(),mob.getBlockZ()))==null)return false;
        return mob.hasLineOfSight(player);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void engage(LivingEvent.LivingTickEvent event){
        if(!(event.getEntity() instanceof EnderMan mob) || mob.level().isClientSide || mob.tickCount%5!=0
                || !(mob.getTarget() instanceof ServerPlayer p) || !WorldEvents.echo(mob)
                || active.size()>=24 || active.containsKey(mob.getUUID()) || !LightCourt.survival(p)
                || p.level()!=mob.level() || mob.distanceToSqr(p)>100 || !WorldRules.outside(mob.getX(),mob.getZ())
                || active.values().stream().anyMatch(c->c.target==p))return;
        var pos=anchor(p);
        if(pos==null || !visible(p.serverLevel(),mob,p))return;
        var cast=new Cast(mob,p,pos);
        if(!cast.bound())return;
        try{cast.tell();active.put(mob.getUUID(),cast);}
        catch(RuntimeException problem){cast.close();LogUtils.getLogger().warn("Afterglow cue unavailable",problem);}
    }
    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event){
        if(event.phase!=TickEvent.Phase.END || active.isEmpty())return;
        for(var c:List.copyOf(active.values())){
            try{if(c.advance())continue;}
            catch(RuntimeException problem){LogUtils.getLogger().warn("Afterglow interrupted",problem);}
            c.close();active.remove(c.mob.getUUID(),c);
        }
    }
    @SubscribeEvent public void silence(LivingAttackEvent e){
        if(!(e.getSource().getDirectEntity() instanceof EnderMan mob) || mob.level().isClientSide)return;
        var c=active.get(mob.getUUID());
        if(c!=null && c.mob==mob && c.target==e.getEntity() && c.pulse!=e.getSource() && c.rhythm.pinned())e.setCanceled(true);
    }
    @SubscribeEvent public void hold(EntityTeleportEvent.EnderEntity e){
        if(!(e.getEntity() instanceof EnderMan mob) || mob.level().dimension()!=Level.END || mob.level().isClientSide)return;
        var c=active.get(mob.getUUID());
        if(c!=null && c.mob==mob && c.rhythm.pinned())e.setCanceled(true);
    }
    @SubscribeEvent public void steady(LivingKnockBackEvent e){
        if(e.getEntity() instanceof ServerPlayer p && active.values().stream().anyMatch(c->c.target==p && c.pulse!=null))
            e.setCanceled(true);
    }
    @SubscribeEvent public void leave(EntityLeaveLevelEvent e){
        if(e.getLevel().isClientSide() || active.isEmpty())return;
        var c=active.get(e.getEntity().getUUID());
        if(c!=null && c.mob==e.getEntity()){c.close();active.remove(c.mob.getUUID(),c);}
        if(e.getEntity() instanceof ServerPlayer p)
            active.values().removeIf(x->{if(x.target!=p)return false;x.close();return true;});
    }
    @SubscribeEvent public void stop(ServerStoppedEvent e){active.values().forEach(Cast::close);active.clear();}
}
