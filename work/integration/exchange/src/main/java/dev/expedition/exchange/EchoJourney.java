package dev.expedition.exchange;

import java.util.*;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import static dev.expedition.exchange.EchoStory.*;
import static dev.expedition.exchange.EchoTransfer.*;

/** The only gateway is a voluntary offhand walk. No login warp, automatic trial or party-wide summons. */
public final class EchoJourney {
    private final VacantWatch aftermath=new VacantWatch();
    private final Map<UUID,Visit> visits=new HashMap<>();
    private final Map<UUID,EchoTransfer> queued=new LinkedHashMap<>();
    private final Set<UUID> moving=new HashSet<>();
    private static final class Visit {
        final ServerPlayer player;
        final LightScene scene=new LightScene();
        final EchoWalk.Invitation invitation=new EchoWalk.Invitation();
        BlockPos finale;
        net.minecraft.core.Direction facing;
        EchoWalk walk=new EchoWalk();
        EchoWalk.Rehearsal drill;
        EchoSite.Lane lane;
        int age,rest,coda;
        boolean prompted;
        Visit(ServerPlayer player){this.player=player;}
        void reset(){
            walk=new EchoWalk();lane=null;drill=null;age=0;scene.clear();
        }
        void home(){
            if(coda>=14){scene.clear();coda=0;return;}
            int n=coda++;
            if(n<=7){
                if(n==1){finale=player.blockPosition();facing=player.getDirection();}
                scene.show(player,finale,500+n,EchoCurtain.home(facing,n));
                LightCourt.sound(player,n==7?.52f:.85f+.1f*n);
                if(n==7)say(player,"六声从身后传来。第七声，在你喉咙里。余响的缓降延至十五秒。");
            }
        }
        boolean island(){
            var p=player;
            if(!steady(p)){if(lane!=null)reset();return false;}
            var pos=p.blockPosition();
            var l=p.serverLevel();
            if(lane==null){
                if(rest>0){rest--;return false;}
                if(!invitation.allowed(p.getX(),p.getY(),p.getZ()))return false;
                lane=EchoSite.lane(pos,p.getDirection(),at->EchoSite.ground(l,at,false));
                if(lane==null){
                    if(!prompted)LightCourt.hint(p,"余响落空了。去找一片平坦、开阔的末地石。");
                    prompted=true;rest=8;return false;
                }
                LightCourt.sound(p,.61f);
                String way=switch(lane.forward()){
                    case EAST -> "东"; case WEST -> "西"; case NORTH -> "北"; default -> "南";
                };
                LightCourt.hint(p,"脚印比你先走了一步。向"+way+"走四格，循白痕进门框。");
            }
            if(++age>180 || !EchoWalk.near(lane.start(),p.getX(),p.getY(),p.getZ(),7)
                    || !lane.intact(at->EchoSite.ground(l,at,false))){
                if(age>180)invitation.expire(lane.start());
                reset();rest=24;return false;
            }
            int old=walk.crossed();
            boolean leave=walk.walk(pos.equals(lane.step(2)) || pos.equals(lane.step(3)),pos.equals(lane.gate()),true,p.isShiftKeyDown());
            if(old!=walk.crossed()){
                LightCourt.sound(p,1.28f);
                if(walk.crossed()==2)say(p,"门后是边狱。松开潜行，再原地蹲满两秒进入。起身取消。不消耗余响。");
                else LightCourt.hint(p,"「第七个。」门里有人叫你。再走两步。");
            }
            int beat=Math.min(6,age);
            int key=10*walk.crossed()+beat;
            if(scene.changed(p,key))scene.show(p,lane.start(),key,EchoCurtain.island(lane.forward(),walk.crossed(),beat));
            if(walk.held()>0)LightCourt.hint(p,"去往边狱  "+walk.held()+"/8 · 起身取消");
            return leave;
        }
        boolean shore(EchoThread trip){
            var p=player;
            if(!steady(p)){reset();return false;}
            if(!EchoWalk.near(trip.shore(),p.getX(),p.getY(),p.getZ(),4)){
                reset();
                if(held(p) && ++rest%24==1)LightCourt.hint(p,"你的白门在"+bearing(p,trip));
                return false;
            }
            if(!prompted){
                LightCourt.hint(p,"白门 · 双手空着，松开潜行后再蹲两秒回外岛。");
                prompted=true;
            }
            boolean leave=walk.hold(empty(p),p.isShiftKeyDown());
            var chapter=stage(p);
            if(held(p) && LimboField.shore() && chapter==EchoThread.Chapter.UNHEARD && LimboField.marks(p)>0){
                if(drill==null)drill=new EchoWalk.Rehearsal();
                rehearse(p,drill);
            }else drill=null;
            if(held(p) && chapter==EchoThread.Chapter.UNHEARD && LimboField.shore()
                    && LimboField.marks(p)==0 && ++rest%80==1)
                LightCourt.hint(p,"先观察一异 · 副手换普通书，蹲下两秒。");
            int page=drill!=null?drill.page():chapter==EchoThread.Chapter.REPLIED || chapter==EchoThread.Chapter.HOME?3:-1;
            int key=100+(page+1)*10+walk.held();
            if(scene.changed(p,key))scene.show(p,trip.shore(),key,EchoCurtain.shore(page,walk.held()));
            if(walk.held()>0)LightCourt.hint(p,"返回外岛  "+walk.held()+"/8 · 起身取消");
            return leave;
        }
    }
    private void start(Visit v,EchoThread back){
        var p=v.player;
        var dst=p.server.getLevel(back==null?LimboField.DIM:Level.END);
        v.reset();v.rest=20;
        if(dst==null || queued.size()>=CAP){
            LightCourt.hint(p,"门后暂时没有回应。稍等再试。");return;
        }
        queued.put(p.getUUID(),new EchoTransfer(p,dst,back));
        LightCourt.hint(p,"正在寻找安全落脚点 · 保持潜行，起身取消");
    }
    private void visit(ServerPlayer p){
        var id=p.getUUID();
        if(queued.containsKey(id))return;
        var v=visits.get(id);
        if(v!=null && v.player!=p){clear(id);v=null;}
        var dim=p.level().dimension();
        if(!LightCourt.survival(p)){if(v!=null)clear(id);return;}
        if(dim==Level.END && v!=null && v.coda>0){v.home();return;}
        if(dim==Level.END && held(p) && LimboField.shore() && EchoThread.outer(p.blockPosition())
                && !p.getPersistentData().contains(EchoThread.TRIP) && WorldEvents.get(p.server).has(WorldChapter.Mark.END)){
            if(v==null){v=new Visit(p);visits.put(id,v);}
            if(v.island())start(v,null);
            return;
        }
        if(dim.equals(LimboField.DIM)){
            var trip=trip(p);
            if(trip!=null){
                if(v==null){v=new Visit(p);visits.put(id,v);}
                if(v.shore(trip))start(v,trip);
                return;
            }
        }
        if(v!=null)clear(id);
    }
    private void resolve(EchoTransfer t){
        var p=t.player;
        var id=p.getUUID();
        if(queued.get(id)!=t)return;
        Result outcome=Result.STOP;
        moving.add(id);
        try{
            outcome=t.step();
        }catch(RuntimeException ex){
            LogUtils.getLogger().warn("Echo crossing interrupted",ex);
        }finally{
            moving.remove(id);
            if(outcome!=Result.WAIT){queued.remove(id,t);t.close();}
        }
        if(outcome==Result.WAIT || p.hasDisconnected())return;
        switch(outcome){
            case ARRIVED -> arrive(p);
            case FINISHED -> {
                var v=new Visit(p);v.coda=1;visits.put(id,v);
                LightCourt.hint(p,"白门合上了。先别走。");
            }
            case RETURNED -> LightCourt.hint(p,"你回到了外岛。背后少了一串脚印。");
            case BLOCKED -> LightCourt.hint(p,"通路被拦住了，尚未通过。");
            case DIVERTED -> LightCourt.hint(p,"落点发生改变，请检查四周和世界见闻。");
            case DELAYED -> say(p,t.back==null?"雾太重，门后还没有回应。稍后可重新循迹。":
                "外岛还没有回应。回程已保留，起身后可再试。");
            case UNSAFE -> say(p,t.back==null?"没找到安全的岸。你还在外岛。":
                "外岛的落点被挡住了。回程还在，可稍后再试，也可走边狱原有的出口。");
            default -> LightCourt.hint(p,"脚步声停了。");
        }
    }
    @SubscribeEvent public void tick(TickEvent.ServerTickEvent e){
        if(e.phase!=TickEvent.Phase.END)return;
        if(!queued.isEmpty())for(var t:List.copyOf(queued.values()))resolve(t);
        if(e.getServer().getTickCount()%5!=0)return;
        aftermath.beginPulse();
        for(var p:e.getServer().getPlayerList().getPlayers()){
            try{
                visit(p);
                var v=visits.get(p.getUUID());
                aftermath.visit(p,queued.containsKey(p.getUUID()) || v!=null && (v.coda>0 || v.drill!=null || v.walk.held()>0));
            }
            catch(RuntimeException ex){
                clear(p.getUUID());
                LogUtils.getLogger().warn("Echo sign interrupted",ex);
            }
        }
    }
    private void clear(UUID id){
        aftermath.remove(id);
        var visit=visits.remove(id);
        if(visit!=null)visit.scene.clear();
        if(!moving.contains(id)){
            var travel=queued.remove(id);
            if(travel!=null)travel.close();
        }
    }
    private void cleanup(ServerPlayer p){
        clear(p.getUUID());
        if(!moving.contains(p.getUUID()) && !p.level().dimension().equals(LimboField.DIM)){
            var old=trip(p);
            if(old!=null)old.release(p.getPersistentData());
        }
    }
    @SubscribeEvent public void pickup(PlayerEvent.ItemPickupEvent e){
        if(e.getEntity() instanceof ServerPlayer p && e.getStack().is(EchoRelic.ITEM.get()))found(p);
    }
    @SubscribeEvent public void change(PlayerEvent.PlayerChangedDimensionEvent e){
        if(e.getEntity() instanceof ServerPlayer p)cleanup(p);
    }
    @SubscribeEvent public void login(PlayerEvent.PlayerLoggedInEvent e){
        if(e.getEntity() instanceof ServerPlayer p){
            cleanup(p);
            if(trip(p)!=null && p.level().dimension().equals(LimboField.DIM))say(p,next(p,WorldEvents.get(p.server)));
        }
    }
    @SubscribeEvent public void respawn(PlayerEvent.PlayerRespawnEvent e){
        if(e.getEntity() instanceof ServerPlayer p){
            clear(p.getUUID());
            var old=trip(p);
            if(old!=null)old.release(p.getPersistentData());
        }
    }
    @SubscribeEvent public void logout(PlayerEvent.PlayerLoggedOutEvent e){
        if(e.getEntity() instanceof ServerPlayer p)clear(p.getUUID());
    }
    @SubscribeEvent public void stop(ServerStoppingEvent e){
        for(var t:queued.values())t.close();
        queued.clear();moving.clear();
        for(var v:visits.values())v.scene.clear();
        visits.clear();aftermath.close();
    }
}
