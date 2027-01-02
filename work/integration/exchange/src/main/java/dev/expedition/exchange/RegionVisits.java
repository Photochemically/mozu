package dev.expedition.exchange;

import java.util.*;
import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import static dev.expedition.exchange.RegionPaths.*;

/** The corridor end is shared. Each traveller must pass all three lights to earn the longer effect. */
public final class RegionVisits {
    private final Map<UUID,Visit> visits=new LinkedHashMap<>();
    private final Map<UUID,Integer> attempts=new HashMap<>();
    private record Rest(UUID player,Kind kind){}
    private final Map<Rest,Long> rest=new HashMap<>();
    private int cursor;
    private static RegionPaths paths(ServerLevel level){
        return level.getServer().overworld().getDataStorage().computeIfAbsent(RegionPaths::read,RegionPaths::new,RegionPaths.FILE);
    }
    private static Kind region(ServerPlayer p){
        if(p.level().dimension()==Level.NETHER)return Kind.ASH;
        return p.level().dimension()==Level.OVERWORLD && p.isUnderWater()?Kind.SEA:null;
    }
    static boolean available(WorldChapter state,Kind kind){
        return kind!=null && state.has(kind.mark);
    }
    private final class Visit {
        final Route route;
        final ServerPlayer owner;
        final ServerLevel level;
        final RouteWalk walk=new RouteWalk();
        final Rest key;
        final LightScene scene=new LightScene();
        Visit(Route route,ServerPlayer p){
            this.route=route;owner=p;level=p.serverLevel();key=new Rest(p.getUUID(),route.kind());
        }
        int contact(){
            if(route.kind()==Kind.ASH && (!owner.onGround() || owner.isInLava() || owner.isFallFlying()))return -1;
            for(int i=0;i<3;i++){
                var p=route.point(i);
                if(RouteWalk.near(owner.getX()-p.getX()-.5,owner.getY()-p.getY(),owner.getZ()-p.getZ()-.5))return i;
            }
            return -1;
        }
        void draw(boolean restored,long now){
            boolean cooling=rest.getOrDefault(key,0L)>now;
            int stage=cooling?3:walk.next();
            int frame=stage+(restored?4:0);
            if(scene.changed(owner,frame))
                scene.show(owner,route.start(),frame,RegionScene.gates(route,stage,restored));
        }
        void shelter(){
            if(route.kind()==Kind.SEA)owner.setAirSupply(owner.getMaxAirSupply());
            else if(owner.isOnFire() && !owner.isInLava())owner.clearFire();
        }
        void reward(){
            if(route.kind()==Kind.SEA){
                WorldEvents.grant(owner,MobEffects.WATER_BREATHING,30);
                WorldEvents.grant(owner,MobEffects.NIGHT_VISION,30);
                LightCourt.hint(owner,"回流重新接通。后来的人也能在白光下换气。");
            }else{
                WorldEvents.grant(owner,MobEffects.FIRE_RESISTANCE,20);
                WorldEvents.grant(owner,MobEffects.MOVEMENT_SPEED,30);
                LightCourt.hint(owner,"灰渡重新亮了。后来的人也能在白光下灭火。");
            }
            LightCourt.sound(owner,1.92f);
        }
        boolean update(long now){
            if(!LightCourt.survival(owner) || owner.level()!=level || region(owner)!=route.kind()
                    || !route.point(1).closerThan(owner.blockPosition(),24) || !RegionSite.clear(level,route))return false;
            var book=paths(level);
            var known=book.known(route.area());
            if(!book.valid() || known!=null && !route.equals(known))return false;
            int at=contact();
            if(walk.arrive(known!=null,at))shelter();
            if(rest.getOrDefault(key,0L)<=now){
                switch(walk.visit(now,at)){
                    case START -> {
                        LightCourt.hint(owner,route.kind()==Kind.SEA?"回流 · 沿金色水门向上游。":"灰渡 · 沿亮起的金柱走。");
                        LightCourt.sound(owner,.88f);
                    }
                    case HALF -> LightCourt.sound(owner,1.35f);
                    case FINISH -> {
                        if(known==null && !book.settle(route))return false;
                        rest.put(key,now+1200);
                        shelter();reward();
                    }
                    default -> {}
                }
            }
            draw(book.known(route.area())!=null,now);
            return true;
        }
    }
    private void scan(List<ServerPlayer> players,WorldChapter state,long now){
        if(players.isEmpty() || visits.size()>=48)return;
        for(int n=0;n<Math.min(4,players.size());n++){
            var p=players.get(Math.floorMod(cursor++,players.size()));
            var id=p.getUUID();
            if(visits.containsKey(id) || !LightCourt.survival(p))continue;
            Kind kind=region(p);
            if(!available(state,kind) || kind==Kind.ASH && !p.onGround())continue;
            var book=paths(p.serverLevel());
            if(!book.valid())return;
            var feet=p.blockPosition();
            var area=Area.of(kind,feet);
            Route route=null;
            for(var v:visits.values())if(v.route.area().equals(area)){
                route=v.route;break;
            }
            if(route==null){
                int attempt=attempts.getOrDefault(id,0);
                attempts.put(id,(attempt+1)%12);
                route=RegionSite.find(p.serverLevel(),feet,kind,book,attempt);
            }
            if(route!=null && route.point(1).closerThan(feet,21)){
                if(rest.getOrDefault(new Rest(id,kind),0L)>now && book.known(route.area())==null)return;
                Visit visit=new Visit(route,p);
                visits.put(id,visit);
                visit.draw(book.known(route.area())!=null,now);
            }
            return;
        }
    }
    @SubscribeEvent public void tick(TickEvent.ServerTickEvent e){
        if(e.phase!=TickEvent.Phase.END || e.getServer().getTickCount()%5!=0)return;
        var server=e.getServer();
        var now=server.overworld().getGameTime();
        var state=WorldEvents.get(server);
        if(!state.has(Kind.SEA.mark) && !state.has(Kind.ASH.mark) && visits.isEmpty())return;
        visits.values().removeIf(v->{
            try{if(available(state,v.route.kind()) && v.update(now))return false;}
            catch(RuntimeException err){LogUtils.getLogger().warn("Regional route interrupted",err);}
            v.scene.clear();return true;
        });
        try{scan(server.getPlayerList().getPlayers(),state,now);}
        catch(RuntimeException err){LogUtils.getLogger().warn("Regional route unavailable",err);}
    }
    private void leave(ServerPlayer p){
        var old=visits.remove(p.getUUID());
        if(old!=null)old.scene.clear();
        attempts.remove(p.getUUID());
    }
    @SubscribeEvent public void travel(PlayerEvent.PlayerChangedDimensionEvent e){if(e.getEntity() instanceof ServerPlayer p)leave(p);}
    @SubscribeEvent public void respawn(PlayerEvent.PlayerRespawnEvent e){if(e.getEntity() instanceof ServerPlayer p)leave(p);}
    @SubscribeEvent public void logout(PlayerEvent.PlayerLoggedOutEvent e){
        if(e.getEntity() instanceof ServerPlayer p){leave(p);for(var k:Kind.values())rest.remove(new Rest(p.getUUID(),k));}
    }
    @SubscribeEvent public void stop(ServerStoppedEvent e){
        visits.values().forEach(v->v.scene.clear());
        visits.clear();attempts.clear();rest.clear();cursor=0;
    }
}
