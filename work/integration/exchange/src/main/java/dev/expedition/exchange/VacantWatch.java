package dev.expedition.exchange;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import static dev.expedition.exchange.Vacancy.*;
import static dev.expedition.exchange.EchoStory.say;
import static dev.expedition.exchange.LightCourt.hint;

/** Owned by EchoJourney; this overlay never moves a player, consumes an item or enrolls a fighter. */
final class VacantWatch {
    private final Map<UUID,Watch> viewers=new HashMap<>();
    static boolean holding(ServerPlayer p){
        return p.getMainHandItem().is(EchoRelic.ITEM.get()) && p.getMainHandItem().getCount()==1
            && p.getOffhandItem().isEmpty() && !p.isUsingItem();
    }
    static boolean canAnswer(ServerPlayer p){
        if(!open(WorldEvents.get(p.server),LimboField.archive(),true))return false;
        var book=Exchange.ledger(p);
        return counter(read(book),EchoThread.chapter(book),LimboTrial.pastVictory(p));
    }
    static String clue(ServerPlayer p,WorldChapter world){
        return Vacancy.clue(read(Exchange.ledger(p)),world.has(WorldChapter.Mark.END),canAnswer(p));
    }
    static boolean live(ServerPlayer p){
        return open(WorldEvents.get(p.server),LimboField.archive(),false);
    }
    private static Seat local(ServerPlayer p){
        var site=LimboArchive.here(p.serverLevel().getSeed(),p.getBlockX(),p.getBlockZ(),p.server.overworld().getGameTime());
        return site==null?null:Seat.at(site.site());
    }
    private static boolean clear(ServerLevel level,BlockPos origin,Direction dir){
        for(int n=1;n<=3;n++)for(int y=0;y<=2;y++){
            var at=origin.relative(dir,n).above(y);
            var c=LightSite.loaded(level,at);
            if(c==null || !c.getBlockState(at).isAir())return false;
        }
        return true;
    }
    // 4 Hz. Across the server at most four listeners each inspect one batch per pulse.
    private int batches;
    void beginPulse(){batches=4;}
    private final class Watch {
        final ServerPlayer p;
        final ServerLevel level;
        final LightScene scene=new LightScene();
        BlockPos origin,root;
        Direction facing;
        Seat seat;
        SeatRite rite;
        ChorusSignal.Sweep sweep;
        int quiet,preview,shown,delays;
        boolean stemSeen;
        boolean noticed,declined;
        Watch(ServerPlayer p){this.p=p;level=p.serverLevel();}
        void reset(){
            rite=null;root=null;seat=null;sweep=null;preview=0;scene.clear();
        }
        void stop(int ticks){
            reset();quiet=ticks;
        }
        void whisper(String line){
            if(!noticed){hint(p,line);noticed=true;}
        }
        void show(int bits){
            boolean turn=rite.turned();
            int key=turn?2:1;
            if(scene.changed(p,key)){
                var pieces=root==null?VacantScene.chair(facing,seat,turn,seat.witness.found(LimboField.marks(p)))
                    :VacantScene.root(bits,turn);
                scene.show(p,root==null?origin:root,key,pieces);
                LightCourt.sound(p,turn?.64f:1.22f);
            }
        }
        void start(Seat site,BlockPos stem,int bits){
            origin=p.blockPosition();
            seat=site;root=stem;facing=p.getDirection();
            rite=new SeatRite(site,LimboField.marks(p));
            show(bits);
            hint(p,rite.hint());
        }
        // A short silhouette, once per kind per visit. It never advances either half of the story.
        void glimpse(Seat site,BlockPos stem,int bits){
            if(stem!=null){
                if(stemSeen)return;
                stemSeen=true;
                scene.show(p,stem,5,VacantScene.root(bits,false));
            }else{
                if((shown&site.bit())!=0)return;
                shown|=site.bit();
                scene.show(p,p.blockPosition(),6,VacantScene.chair(p.getDirection(),site,false,false));
            }
            origin=p.blockPosition();preview=16;
            LightCourt.sound(p,.56f);
        }
        void island(int bits){
            var pos=ChorusSignal.sight(p);
            if(pos==null)return; // the first opaque voxel wins
            if(bits==0 || !holding(p))glimpse(null,pos,bits);
            if(bits==0){
                whisper("树里有一把空椅子。去边狱的还乡站、丧钟廊或遗书库找它。");return;
            }
            if(!holding(p)){
                whisper("紫颂枝里在敲门。主手持余响，副手留空，站直看根部。");return;
            }
            if(Math.hypot(p.getX()-pos.getX()-.5,p.getZ()-pos.getZ()-.5)<1){
                whisper("离紫颂根稍远一步。");return;
            }
            start(null,pos,bits);
        }
        void shore(int bits){
            var here=local(p);
            if(here==null || known(bits,here))return;
            if(!holding(p)){
                if((shown&here.bit())==0 && clear(level,p.blockPosition(),p.getDirection()))glimpse(here,null,bits);
                return;
            }
            if(!clear(level,p.blockPosition(),p.getDirection())){
                whisper("面朝三格开阔处，原地就能看见椅子。");return;
            }
            start(here,null,bits);
        }
        boolean nearby(){
            return EchoWalk.near(origin,p.getX(),p.getY(),p.getZ(),1) && p.getBlockY()==origin.getY();
        }
        void perform(int bits){
            if(!nearby() || !holding(p)){stop(2);return;}
            boolean island=root!=null;
            if(island?!ChorusSignal.intact(level,root) || bits==0:
                    seat!=local(p) || known(bits,seat) || !clear(level,origin,facing)){
                stop(4);return;
            }
            double dx=island?root.getX()+.5-p.getX():facing.getStepX();
            double dz=island?root.getZ()+.5-p.getZ():facing.getStepZ();
            boolean watching=island && !rite.turned() && root.equals(ChorusSignal.sight(p));
            var result=rite.advance(SeatRite.aim(p.getYRot(),dx,dz),p.getXRot(),p.isShiftKeyDown(),watching);
            switch(result){
                case WAIT,TURN -> {
                    show(bits);
                    hint(p,rite.hint());
                }
                case FOUND -> {
                    scene.clear();rite=null;
                    if(island)listen();else takeSeat();
                }
                case EXPIRED -> {
                    declined=true;stop(4);
                    hint(p,"椅子空了。放下余响，稍后还可以重听。");
                }
            }
        }
        void takeSeat(){
            var book=Exchange.ledger(p);
            if(find(book,seat)){
                p.getPersistentData().put(Player.PERSISTED_NBT_TAG,book);
                LightCourt.sound(p,.51f);
                say(p,seat.fragment);
                hint(p,"回末地外岛，主手持余响，副手留空，站直看紫颂根。");
            }
            stop(12);
        }
        void listen(){
            var book=Exchange.ledger(p);
            int newBits=settle(book);
            if(newBits!=0){
                p.getPersistentData().put(Player.PERSISTED_NBT_TAG,book);
                for(var s:Seat.values())if((s.bit()&newBits)!=0)say(p,s.reply);
                if(answered(read(book))==ALL)say(p,"三个座位都有人了。我数了两遍，没把自己算进去。");
                if(answered(read(book))==newBits)say(p,canAnswer(p)?
                    "残照第二次扑来时，主手持余响，副手留空，在红框里背对它蹲稳。":
                    "亲自走完第七声，余响还能替你接住残照的红影。");
            }
            int bits=read(book);
            if(!valid(bits) || answered(bits)==0){stop(20);return;}
            LightCourt.sound(p,1.62f);
            hint(p,"根须伸向远处。握住余响，原地听一会儿。");
            delays=0;
            sweep=new ChorusSignal.Sweep(root,p.server.getPlayerList().getViewDistance());
        }
        void sample(boolean island,boolean scan){
            if(declined){
                if(holding(p) && EchoWalk.near(origin,p.getX(),p.getY(),p.getZ(),6))return;
                declined=false;
            }
            if(quiet>0){quiet--;return;}
            if(preview>0){
                if(--preview==0 || !nearby() || holding(p))reset();
                else return;
            }
            if(sweep!=null){
                if(!nearby() || !holding(p) || !ChorusSignal.intact(level,root)){stop(8);return;}
                if(batches==0){
                    if(++delays==40){hint(p,"根下的声音挤成一团。等一会儿再听。");stop(20);}
                    return;
                }
                batches--;
                if(sweep.advance(level)){
                    say(p,sweep.report(p.getBlockX(),p.getBlockZ()));
                    stop(80);
                }
                return;
            }
            if(rite==null && !holding(p) && (!scan || (island?stemSeen:shown==ALL)))return;
            int bits=read(Exchange.ledger(p));
            if(bits<0){stop(60);return;}
            if(island && stemSeen && noticed && rite==null && bits==0)return;
            if(rite!=null)perform(bits);
            else if(island)island(bits);
            else shore(bits);
        }
    }
    void visit(ServerPlayer p,boolean reserved){
        boolean island=p.level().dimension()==Level.END;
        var id=p.getUUID();
        Watch w=viewers.get(id);
        if(w!=null && (w.p!=p || w.level!=p.serverLevel())){remove(id);w=null;}
        if(!LimboField.archive() || (!island && !p.level().dimension().equals(LimboField.DIM))
                || (island && !EchoThread.outer(p.blockPosition()))
                || !open(WorldEvents.get(p.server),LimboField.archive(),island)){
            if(w!=null)remove(id);
            return;
        }
        if(reserved || !EchoTransfer.steady(p) || EchoTransfer.held(p)
                || (!island && LimboField.glimpsing(p))){
            if(w!=null){
                if(!holding(p))w.declined=false;
                if(w.preview>0 || w.rite!=null || w.sweep!=null)w.stop(4);
            }
            return;
        }
        boolean scan=(p.server.getTickCount()/5&3)==(id.hashCode()&3);
        if(w==null){
            if(!holding(p) && !scan)return; // stagger idle sightings across ticks
            w=new Watch(p);viewers.put(id,w);
        }
        w.sample(island,scan);
    }
    void remove(UUID id){
        var watch=viewers.remove(id);
        if(watch!=null)watch.reset();
    }
    void close(){
        for(var watch:viewers.values())watch.reset();
        viewers.clear();
    }
}
