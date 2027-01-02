package dev.expedition.exchange;

import com.mojang.logging.LogUtils;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.GameType;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import static dev.expedition.exchange.LightFight.*;

/** Server thread only. All temporary state is discarded on unload. Only completed districts persist. */
public final class LightCourt {
    private static final int MAX=8;
    private final Map<Long,Court> sites=new LinkedHashMap<>();
    private final Map<UUID,Integer> attempts=new HashMap<>();
    private final Map<UUID,Trail> paths=new HashMap<>();
    private int cursor;
    private record Trail(LightScene scene,long end){}
    static LightHistory history(ServerLevel level){
        return level.getServer().overworld().getDataStorage().computeIfAbsent(LightHistory::read,LightHistory::new,LightHistory.FILE);
    }
    static boolean survival(ServerPlayer p){
        return p!=null && !(p instanceof FakePlayer) && p.gameMode.getGameModeForPlayer()==GameType.SURVIVAL && !p.isRemoved()
            && p.isAlive() && !p.isSleeping() && !p.isPassenger() && p.server.getPlayerList().getPlayer(p.getUUID())==p;
    }
    static boolean night(ServerLevel level){
        return level.dimension()==Level.OVERWORLD && level.isNight() && level.getDifficulty()!=Difficulty.PEACEFUL;
    }
    static void hint(ServerPlayer p,String line){p.displayClientMessage(Component.literal(line),true);}
    static void sound(ServerPlayer p,float pitch){p.playNotifySound(SoundEvents.AMETHYST_BLOCK_CHIME,SoundSource.HOSTILE,.8f,pitch);}
    static boolean near(ServerPlayer p,BlockPos c,double radius,double dy){
        return Math.abs(p.getY()-c.getY())<=dy && point(p,c).d2()<=radius*radius;
    }
    static Point point(ServerPlayer p,BlockPos centre){
        return new Point(p.getX()-centre.getX()-.5,p.getZ()-centre.getZ()-.5);
    }
    static final class Battle {
        final ServerLevel level;
        final BlockPos centre;
        final LightFight fight=new LightFight();
        final LastLight boss;
        final ServerBossEvent bar=new ServerBossEvent(Component.literal("城里最后一盏灯"),BossEvent.BossBarColor.YELLOW,BossEvent.BossBarOverlay.PROGRESS);
        final LightScene signs=new LightScene();
        int dying;
        Battle(ServerLevel l,BlockPos c,LastLight mob){level=l;centre=c;boss=mob;boss.battle=this;}
        boolean join(ServerPlayer p){
            if(!fight.join(p.getUUID()))return false;
            bar.addPlayer(p);
            p.sendSystemMessage(Component.literal("留在金线内才可还击。走出七格即退出。避开黑带，或站进金色亮区。"));
            return true;
        }
        void leave(UUID id){
            fight.leave(id);
            signs.hide(id);
            for(var p:List.copyOf(bar.getPlayers()))if(p.getUUID().equals(id))bar.removePlayer(p);
        }
        void close(){
            bar.removeAllPlayers();
            boss.battle=null;
            if(!boss.isRemoved())boss.discard();
            signs.clear();
        }
        // Commit on a confirmed vanilla death, before the 20-tick removal animation.
        // A save during that animation must not preserve the drop but forget the street.
        void victory(){
            var book=history(level);
            boolean first=book.count()==0;
            if(book.remember(centre,level.getGameTime())){
                if(first)level.getServer().getPlayerList().broadcastSystemMessage(Component.literal("第一扇窗又亮了。夜里走进灯圈，循金迹走到尽头。"),false);
                else for(var p:bar.getPlayers())p.sendSystemMessage(Component.literal("这片街区的窗户重新亮了。"));
            }
            bar.setProgress(0);
            signs.clear();
        }
        boolean mayHurt(ServerPlayer p){
            var pos=point(p,centre);
            return fight.vulnerable(p.getUUID()) && survival(p) && p.level()==level
                && night(level) && !fight.expired() && Math.abs(p.getY()-centre.getY())<=1.6 && Math.max(Math.abs(pos.x()),Math.abs(pos.z()))<=3.5;
        }
        boolean tick(){
            if(boss.isRemoved() || boss.level()!=level || !centre.closerThan(boss.blockPosition(),7))return false;
            if(boss.fallen)return ++dying<45;
            if(!night(level) || fight.expired() || !LightSite.safe(level,centre,fight.age()==0))return false;
            for(var id:fight.members()){
                var p=level.getServer().getPlayerList().getPlayer(id);
                if(p==null || p.level()!=level || !survival(p) || !near(p,centre,7,2))leave(id);
            }
            if(fight.empty())return false;
            var target=level.getServer().getPlayerList().getPlayer(fight.focus());
            fight.advance(boss.getHealth()<=boss.getMaxHealth()*.5f,point(target,centre));
            var here=fight.position();
            var lane=fight.sweep();
            double x=centre.getX()+.5+here.x(),z=centre.getZ()+.5+here.z();
            boss.setPos(x,centre.getY()+.02,z);
            float yaw=(float)Math.toDegrees(Math.atan2(x-target.getX(),target.getZ()-z));
            if(lane!=null && (fight.step()==Step.TELL || fight.step()==Step.RUSH))
                yaw=lane.alongX()?90*lane.side():lane.side()==1?180:0;
            boss.setYRot(yaw);boss.setYHeadRot(yaw);boss.setYBodyRot(yaw);
            boss.pose(fight.pose());
            bar.setProgress(Math.max(0,Math.min(1,boss.getHealth()/boss.getMaxHealth())));
            if(fight.age()==0){
                String name=switch(fight.step()){
                    case TURN -> "灯芯裂开 · 亮区将移动";
                    case TELL -> lane.cross()?"交叉影 · 避开黑带或踏入灯光":"长影 · 避开黑带或踏入灯光";
                    case RUSH -> "扑击";
                    case OPEN -> "灯罩已开 · 还击";
                    default -> "最后一盏灯";
                };
                bar.setName(Component.literal("城里最后一盏灯  ·  "+name));
                if(fight.second())bar.setColor(BossEvent.BossBarColor.RED);
                if(fight.step()==Step.TURN || fight.step()==Step.OPEN)
                    level.sendParticles(ParticleTypes.FLAME,x,centre.getY()+1.5,z,18,.4,.5,.4,.03);
            }
            for(var id:fight.members()){
                var p=level.getServer().getPlayerList().getPlayer(id);
                if(!survival(p) || p.level()!=level)continue;
                if(signs.changed(p,fight.pose())){
                    var pieces=LightScene.border();
                    if(fight.step()==Step.TELL || fight.step()==Step.RUSH)pieces.addAll(LightScene.warning(lane));
                    signs.show(p,centre,fight.pose(),pieces);
                    sound(p,fight.step()==Step.RUSH?.5f:fight.step()==Step.TELL?1.2f:1.8f);
                }
                if(fight.hit(id,point(p,centre))){
                    p.hurt(level.damageSources().mobAttack(boss),fight.second()?5:4);
                }
            }
            return true;
        }
    }
    private static final class Court {
        final ServerLevel level;
        final BlockPos centre;
        final LightScene windows=new LightScene();
        final Set<UUID> passed=new HashSet<>(),notified=new HashSet<>();
        Battle battle;
        int clock,rest;
        boolean closed;
        Court(ServerLevel level,BlockPos c){this.level=level;centre=c;}
        void remove(){
            closed=true;
            if(battle!=null){battle.close();battle=null;}
            windows.clear();
        }
        boolean active(){
            if(closed)return false;
            if(battle!=null){
                var current=battle;
                if(current.tick())return true;
                if(battle==current){
                    current.close();battle=null;rest=200;
                }
            }
            if(!night(level))return false;
            clock++;
            if(rest>0)rest--;
            if(clock%10!=1)return true;
            if(!LightSite.safe(level,centre,true))return false;
            var book=history(level);
            boolean lit=book.seen(centre)!=null;
            boolean ready=rest==0 && book.ready(centre,level.getGameTime());
            int exit=lit?LightSite.exit(LightSite.view(level,centre)):0;
            int dark=LightScene.window(clock,lit),key=dark+4*exit;
            var watching=new HashSet<UUID>();
            for(var p:level.players()){
                if(!survival(p) || !near(p,centre,24,5))continue;
                watching.add(p.getUUID());
                boolean changed=windows.changed(p,key);
                if(changed){
                    windows.show(p,centre,key,lit?LightScene.street(dark,exit):LightScene.panes(dark,false));
                    if(clock<=41)sound(p,1.6f-.4f*dark);
                }
                if(lit && exit!=0 && Math.abs(p.getY()-centre.getY())<=1.2
                        && point(p,centre).close(LightScene.step(exit,5),.85) && passed.remove(p.getUUID())){
                    if(!p.hasEffect(MobEffects.MOVEMENT_SPEED)){
                        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,240,0,false,false,true));
                        sound(p,1.9f);
                    }
                }
                if(!near(p,centre,3.45,1.4))continue;
                if(lit && near(p,centre,1.75,1.4)){
                    passed.add(p.getUUID());
                    var old=p.getEffect(MobEffects.NIGHT_VISION);
                    if(old==null || old.getAmplifier()==0 && old.getDuration()>=0 && old.getDuration()<240)
                        p.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION,600,0,false,false,true));
                }
                if((ready || lit) && notified.add(p.getUUID())){
                    if(ready)hint(p,lit?"循金迹疾行。再战可举火把蹲下对空右键。":"主手举普通火把，蹲下对空右键应战");
                    else if(lit)hint(p,"走进灯圈，再循金迹走到尽头。");
                }
            }
            passed.retainAll(watching);notified.retainAll(watching);
            windows.prune(watching);
            return !watching.isEmpty();
        }
        boolean invite(ServerPlayer p){
            if(closed || !night(level) || !near(p,centre,3.45,1.4))return false;
            if(battle!=null){
                if(!battle.fight.empty() && !battle.boss.fallen && battle.join(p))return true;
                hint(p,"灯影已经合拢。");return true;
            }
            if(rest>0 || !history(level).ready(centre,level.getGameTime())){
                hint(p,"这片街区还在休息。");return true;
            }
            if(!LightSite.safe(level,centre,true)){hint(p,"灯下没有足够的退路。");return true;}
            var mob=LastLight.TYPE.get().create(level);
            if(mob==null)return true;
            mob.moveTo(centre.getX()+.5,centre.getY()+.02,centre.getZ()+.5,0,0);
            if(!level.addFreshEntity(mob) || mob.isRemoved()){hint(p,"灯影没有回应。");return true;}
            windows.clear();passed.clear();notified.clear();
            battle=new Battle(level,centre,mob);
            battle.join(p);
            level.sendParticles(ParticleTypes.FLAME,mob.getX(),mob.getY()+1,mob.getZ(),28,.3,.65,.3,.02);
            return true;
        }
        void finish(){
            battle.close();battle=null;clock=0;rest=0;
        }
    }
    private void scan(ServerLevel level){
        if(!night(level) || sites.size()>=MAX || level.players().isEmpty())return;
        var players=level.players();
        var book=history(level);
        if(!book.valid())return;
        for(int n=0;n<Math.min(players.size(),4);n++){
            var p=players.get(Math.floorMod(cursor++,players.size()));
            if(!survival(p) || sites.values().stream().anyMatch(c->near(p,c.centre,24,5)))continue;
            var feet=p.blockPosition();
            // A cleared court is fixed. Never relocate a reward onto a rebuilt home.
            for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++){
                var old=book.seen(feet.offset(x*128,0,z*128));
                if(old!=null && old.centre().closerThan(feet,24)){
                    if(LightSite.safe(level,old.centre(),true))open(level,old.centre());
                    return;
                }
            }
            int i=attempts.getOrDefault(p.getUUID(),4);
            attempts.put(p.getUUID(),(i+1)%45);
            var centre=LightSite.candidate(level,feet,i);
            if(centre!=null && book.seen(centre)==null)open(level,centre);
            return;
        }
    }
    private void open(ServerLevel l,BlockPos c){
        if(sites.values().stream().noneMatch(a->a.centre.closerThan(c,48)))
            sites.putIfAbsent(LightHistory.district(c),new Court(l,c));
    }
    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event){
        if(event.phase!=TickEvent.Phase.END)return;
        var level=event.getServer().overworld();
        paths.entrySet().removeIf(entry->{
            if(entry.getValue().end()>level.getGameTime())return false;
            entry.getValue().scene().clear();return true;
        });
        sites.values().removeIf(site->{
            try{if(site.active())return false;}
            catch(RuntimeException problem){LogUtils.getLogger().error("Last light court interrupted",problem);}
            site.remove();return true;
        });
        if(event.getServer().getTickCount()%8==0)scan(level);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void drops(LivingDropsEvent event){
        if(event.getEntity() instanceof LastLight mob && mob.level() instanceof ServerLevel l
                && l.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT) && mob.offer()){
            var drop=new ItemEntity(l,mob.getX(),mob.getY()+.4,mob.getZ(),new ItemStack(LastLight.WICK.get()));
            drop.setDefaultPickUpDelay();
            event.getDrops().add(drop);
        }
    }
    @SubscribeEvent public void end(EntityLeaveLevelEvent event){
        if(!(event.getEntity() instanceof LastLight mob) || !(event.getLevel() instanceof ServerLevel l)
                || mob.battle==null || mob.battle.level!=l)return;
        var court=sites.get(LightHistory.district(mob.battle.centre));
        if(court!=null && court.battle==mob.battle && mob.fallen && mob.isDeadOrDying()
                && mob.getRemovalReason()==Entity.RemovalReason.KILLED)court.finish();
    }
    private boolean useWick(ServerPlayer p){
        var cd=p.getCooldowns();
        if(cd.isOnCooldown(LastLight.WICK.get()))return true;
        var pos=p.blockPosition();
        if(!p.onGround() || !LightSite.stands(LightSite.loaded(p.serverLevel(),pos),pos,false)){
            hint(p,"站稳再举灯。");return true;
        }
        var route=LightPath.read(p.serverLevel(),pos,p.getYRot(),12);
        if(route.isEmpty()){hint(p,"前面看不清。");return true;}
        clearPath(p);
        var scene=new LightScene();
        try{scene.show(p,pos,0,route);}
        catch(RuntimeException err){
            LogUtils.getLogger().warn("Unable to show wick route",err);
            return true;
        }
        paths.put(p.getUUID(),new Trail(scene,p.server.overworld().getGameTime()+90));
        cd.addCooldown(LastLight.WICK.get(),120);
        sound(p,1.55f);
        hint(p,"金色是落脚处，红色止步。光痕只记录举灯那一刻。");
        return true;
    }
    @SubscribeEvent(priority=EventPriority.LOW)
    public void use(PlayerInteractEvent.RightClickItem event){
        if(event.getHand()!=InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer p) || !survival(p))return;
        var stack=event.getItemStack();
        boolean used=stack.is(LastLight.WICK.get()) && useWick(p);
        if(!used && stack.is(Items.TORCH) && p.isShiftKeyDown() && p.level().dimension()==Level.OVERWORLD)
            for(var court:sites.values())if(court.invite(p)){used=true;break;}
        if(used){event.setCancellationResult(InteractionResult.SUCCESS);event.setCanceled(true);}
    }
    private void clearPath(ServerPlayer p){
        var old=paths.remove(p.getUUID());
        if(old!=null)old.scene().clear();
    }
    private void leave(ServerPlayer p){
        clearPath(p);attempts.remove(p.getUUID());
        for(var court:sites.values()){
            court.windows.hide(p.getUUID());court.passed.remove(p.getUUID());court.notified.remove(p.getUUID());
            if(court.battle!=null)court.battle.leave(p.getUUID());
        }
    }
    @SubscribeEvent public void logout(PlayerEvent.PlayerLoggedOutEvent event){if(event.getEntity() instanceof ServerPlayer p)leave(p);}
    @SubscribeEvent public void travel(PlayerEvent.PlayerChangedDimensionEvent event){if(event.getEntity() instanceof ServerPlayer p)leave(p);}
    @SubscribeEvent public void respawn(PlayerEvent.PlayerRespawnEvent event){if(event.getEntity() instanceof ServerPlayer p)leave(p);}
    @SubscribeEvent public void unloaded(LevelEvent.Unload event){
        if(event.getLevel() instanceof ServerLevel level && level.dimension()==Level.OVERWORLD)clear();
    }
    @SubscribeEvent public void stop(ServerStoppedEvent event){clear();}
    private void clear(){
        sites.values().forEach(Court::remove);sites.clear();attempts.clear();cursor=0;
        paths.values().forEach(t->t.scene().clear());paths.clear();
    }
}
