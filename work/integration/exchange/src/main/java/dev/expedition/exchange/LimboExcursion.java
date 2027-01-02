package dev.expedition.exchange;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.Exchange.fail;
import static dev.expedition.exchange.LimboArchive.*;
import static dev.expedition.exchange.LimboImages.*;
import static dev.expedition.exchange.LimboSurvey.Input;

/** Direction signs are public information. Playback, choices and records are per viewer. */
final class LimboExcursion {
    private LimboRiddle show;
    private Stop noticed;
    private long cycle,next,reenter,nextCheck,whispered=Long.MIN_VALUE;
    boolean busy(){return show!=null;}
    void stop(){show=null;}
    static boolean canRead(ServerPlayer p){return read(Exchange.ledger(p))>=0;}
    private static Stop local(ServerPlayer p,long now){
        return here(p.serverLevel().getSeed(),p.getBlockX(),p.getBlockZ(),now);
    }
    static void summary(ServerPlayer p,long now){
        int n=read(Exchange.ledger(p));
        if(n<0){fail(p,"遗址记录异常，暂停收录。");return;}
        var line=Component.literal("遗址 "+Integer.bitCount(n&REGULAR)+"/3 · 奇遇 "+Integer.bitCount(n&~REGULAR)+"/2")
            .append(action("遗址图","limbo map"));
        if(p.level().dimension().equals(LimboField.DIM) && !LimboField.occupied(p)){
            var here=local(p,now);
            if(here!=null)line.append(action("进入"+here.site().title,"limbo explore"));
        }
        if(n!=0 || VacantWatch.live(p) && Vacancy.read(Exchange.ledger(p))>0)line.append(action("回看残章","limbo journal"));
        p.sendSystemMessage(line);
    }
    static int journal(ServerPlayer p){
        if(!LimboField.archive())return fail(p,"遗址未启用。");
        int n=read(Exchange.ledger(p));
        if(n<0)return fail(p,"遗址记录异常。");
        for(var site:Site.values())if(site.found(n))
            p.sendSystemMessage(Component.literal(site.title+" · "+site.story)
                .withStyle(site.rare()?ChatFormatting.LIGHT_PURPLE:ChatFormatting.AQUA));
        p.sendSystemMessage(Component.literal((bound(n)?"已装订 · 第六页":"收齐三处常驻遗址后，第六页")
            +"可直接潜行守印。两次奇遇都收录后，终审多一枚星印。").append(action("遗址图","limbo map")));
        if(VacantWatch.live(p)){
            var bits=Vacancy.read(Exchange.ledger(p));
            for(var seat:Vacancy.Seat.values())if(Vacancy.known(bits,seat))
                p.sendSystemMessage(Component.literal(seat.site.title+" · "+seat.fragment+
                    ((Vacancy.answered(bits)&seat.bit())!=0?seat.reply:"")).withStyle(ChatFormatting.LIGHT_PURPLE));
        }
        return 1;
    }
    static int map(ServerPlayer p,long now){
        if(!LimboField.archive() || !p.level().dimension().equals(LimboField.DIM))
            return fail(p,"请到启用遗址的边狱查图。");
        int n=read(Exchange.ledger(p));
        if(n<0)return fail(p,"遗址记录异常。");
        p.sendSystemMessage(Component.literal("遗址图 · 坐标指向 32 格见方的区域中心。找平地站稳，绕开潮区与峭壁。")
            .append(action("回看残章","limbo journal")));
        int x=p.getBlockX(),z=p.getBlockZ();
        long seed=p.serverLevel().getSeed();
        java.util.List<Stop> following=null;
        var seats=VacantWatch.live(p)?Vacancy.read(Exchange.ledger(p)):-1;
        for(var s:guide(seed,x,z,now)){
            var pt=s.point();
            var name=s.site().title+(s.site().found(n)?" ✓":"");
            if(seats>=0 && !s.site().rare() && !Vacancy.known(seats,Vacancy.Seat.at(s.site())))name+=" · 空席";
            var line=Component.literal(name+" · "+LimboSurvey.heading(pt.x()-x,pt.z()-z)+" X "+pt.x()+" Z "+pt.z())
                .withStyle(s.site().rare()?ChatFormatting.LIGHT_PURPLE:ChatFormatting.AQUA);
            if(s.site().rare())line.append(s.open()?" · 余 "+((s.remaining()+19)/20)+" 秒":" · "+((s.waitTicks()+19)/20)+" 秒后开放");
            if(s.here(x,z))line.append(action("就地进入","limbo explore"));
            p.sendSystemMessage(line);
            if(s.site().rare() && s.open() && s.remaining()<=400){
                long after=now+s.remaining();
                if(following==null)following=guide(seed,x,z,after);
                var future=following.get(s.site().ordinal());
                p.sendSystemMessage(Component.literal("下一次 · "+((s.remaining()+future.waitTicks()+19)/20)+" 秒后 X "
                    +future.point().x()+" Z "+future.point().z()).withStyle(ChatFormatting.GRAY));
            }
        }
        return 1;
    }
    private void ambient(ServerPlayer p,long now,long tide){
        if(tide==whispered || now<nextCheck)return;
        nextCheck=now+40;
        var s=nearby(p.serverLevel().getSeed(),p.getBlockX(),p.getBlockZ(),now,read(Exchange.ledger(p)));
        if(s==null)return;
        whispered=tide;
        boolean train=s.site()==Site.TRAIN;
        var pt=s.point();
        double dx=pt.x()-p.getX(),dz=pt.z()-p.getZ(),length=Math.hypot(dx,dz);
        if(length<1.e-6)return;
        LimboImages.flash(p,LimboEffect.OMEN,train?0:1,
            p.getX()+4*dx/length,p.getY()+.15,p.getZ()+4*dz/length);
        // One short directional trail. The actual task is never armed by proximity.
        for(int i=0;i<7;i++){
            double d=(1.5+0.45*i)/length;
            p.serverLevel().sendParticles(p,train?ParticleTypes.END_ROD:ParticleTypes.REVERSE_PORTAL,false,
                p.getX()+d*dx,p.getY()+0.5+0.09*i,p.getZ()+d*dz,2,0.03,0.03,0.03,0);
        }
        p.playNotifySound(train?SoundEvents.IRON_DOOR_CLOSE:SoundEvents.BOOK_PAGE_TURN,SoundSource.AMBIENT,0.4f,0.6f);
        p.sendSystemMessage(Component.literal((train?"铁轮碾过无形的轨道":"你的影子晚了一步")+" · "
            +LimboSurvey.heading(dx,dz)+"。留意脚下。").withStyle(ChatFormatting.LIGHT_PURPLE).append(action("查图","limbo map")));
    }
    void notice(ServerPlayer p,long now,Input input){
        if(!input.standing())return;
        var s=local(p,now);
        long tide=Math.floorDiv(now,LimboTide.PERIOD);
        if(s==null){ambient(p,now,tide);return;}
        if(s.site().rare())whispered=tide;
        if(noticed!=null && noticed.point().equals(s.point()) && noticed.site()==s.site() && (cycle==tide || !s.site().rare()))return;
        if(now<next && !s.site().rare())return;
        int n=read(Exchange.ledger(p));
        noticed=s;cycle=tide;next=now+400;
        if(n<0)return;
        String whisper="";
        if(!s.site().rare() && VacantWatch.live(p)){
            int seats=Vacancy.read(Exchange.ledger(p));
            if(seats>=0 && !Vacancy.known(seats,Vacancy.Seat.at(s.site()))){
                whisper=WorldEvents.get(p.server).has(WorldChapter.Mark.END)?
                    " · 空席旁压着东西。主手拿余响，副手留空。":" · 空席在等一件东西。屠龙后去外岛找余响。";
                if(s.site().found(n))LightCourt.hint(p,s.site().title+whisper);
            }
        }
        if(s.site().found(n))return;
        if(s.site().rare())LimboImages.front(p,LimboEffect.OMEN,s.site()==Site.TRAIN?0:1,4,.15);
        String time=s.site().rare()?" · "+((s.remaining()+19)/20)+" 秒后隐去":"";
        p.sendSystemMessage(Component.literal("发现"+s.site().title+time+" · 面向开阔处，原地即可探索。"+whisper)
            .withStyle(s.site().rare()?ChatFormatting.LIGHT_PURPLE:ChatFormatting.AQUA)
            .append(action("进入","limbo explore")));
    }
    int enter(ServerPlayer p,long now,Input input){
        var s=local(p,now);
        if(s==null){
            p.sendSystemMessage(Component.literal("此处没有开放的遗址。").append(action("查图","limbo map")));
            return 0;
        }
        if(now<reenter)return fail(p,"残影尚未消散，请稍候。");
        reenter=now+40;
        hide(p.getUUID());
        show=new LimboRiddle(s,input,p.serverLevel().getSeed(),now);
        p.sendSystemMessage(Component.literal(s.site().title+" · "+s.site().rule+" 平视每个目标一秒，留在本区起点两格内。")
            .append(action("离开","limbo leave")));
        render(p,input);
        stage(p,show);
        return 1;
    }
    boolean play(ServerPlayer p,Input input){
        var site=show.stop.site();
        var result=show.sample(input);
        if(result==LimboRiddle.Result.PLAYING){render(p,input);return true;}
        stop();hide(p.getUUID());
        if(result==LimboRiddle.Result.COMPLETE){
            var tag=Exchange.ledger(p);
            if(!valid(read(tag))){fail(p,"遗址记录异常，未收录。");return false;}
            int before=read(tag);
            if(record(tag,site)){
                p.getPersistentData().put(Player.PERSISTED_NBT_TAG,tag);
                int n=read(tag);
                int receipt=LimboHorizon.receipt(before,n);
                if(receipt>=0)front(p,LimboEffect.FOLIO,receipt,3.4,.52);
                if(!site.rare() && bound(n))p.sendSystemMessage(Component.literal("三处遗址已装订。第六页可直接潜行守印。").withStyle(ChatFormatting.GOLD));
                if(site.rare() && (n&RARE)==RARE)p.sendSystemMessage(Component.literal("两篇奇遇已集齐，终审将显示星印。"));
            }
            p.playNotifySound(SoundEvents.BOOK_PAGE_TURN,SoundSource.AMBIENT,0.65f,0.7f);
            p.sendSystemMessage(Component.literal(site.title+" · "+site.story).withStyle(ChatFormatting.GOLD).append(action("查图","limbo map")));
        }else p.sendSystemMessage(Component.literal(result==LimboRiddle.Result.LEFT?"离开了遗址。":"投影消退了。").append(action("查图","limbo map")));
        return false;
    }
    static int laneRole(LimboRiddle r,int i){
        boolean lit=i==r.lit();
        return switch(r.stop.site()){
            case PLATFORM -> lit?MOTH:LANE;
            case TRAIN -> lit?TRAIN:LANE;
            case BELFRY -> lit?HART:RELIC;
            case STACKS -> r.deer(i)?HART:MOTH;
            case BORROWER -> lit?BORROWER:MIRROR;
        };
    }
    private void render(ServerPlayer p,Input input){
        var r=show;
        var site=r.stop.site();
        lintel(p,r);
        int tick=r.age(),lit=r.lit();
        if(r.chime() || tick==0)
            p.playNotifySound(SoundEvents.NOTE_BLOCK_CHIME.value(),SoundSource.AMBIENT,0.6f,0.75f+lit*0.25f);
        boolean high=site==Site.BELFRY;
        boolean shelves=site==Site.STACKS;
        boolean shadow=site==Site.BORROWER;
        boolean rail=site==Site.TRAIN || site==Site.PLATFORM;
        double base=r.origin.y();
        for(int i=0;i<3;i++){
            int glyph=laneRole(r,i);
            double lift=high?0.9:rail && i!=lit?-0.35:0.45;
            place(p,i,glyph,glyph==BORROWER?i:0,r.x(i),base+lift,r.z(i));
        }
        // Frames hang above the lanes, leaving all three answers visible at eye height.
        for(int j=0;j<2;j++){
            double angle=r.angle(j*2)+(j==0?1:-1)*Math.toRadians(21);
            double height=high?3.8+0.25*Math.cos(tick*0.4):shelves?2.4:shadow?2.8:2.1;
            int row=high?RELIC:shadow?SHADOW:shelves?STAR:SIGNS;
            place(p,j+3,row,0,r.origin.x()-6.5*Math.sin(angle),base+height,r.origin.z()+6.5*Math.cos(angle));
        }
        if(tick%2==0){
            for(int k=-2;k<=2;k++){
                double t=k*0.5;
                double x=rail?r.x(1)+(r.x(2)-r.x(0))*t*0.5:r.x(1+k/2);
                double z=rail?r.z(1)+(r.z(2)-r.z(0))*t*0.5:r.z(1+k/2);
                double y=rail?0.1:high?3.4-Math.abs(t):2.4+0.4*t;
                p.serverLevel().sendParticles(p,shadow?ParticleTypes.REVERSE_PORTAL:ParticleTypes.END_ROD,false,
                    x,base+y,z,1,0.05,0.02,0.05,0);
            }
        }
        int aim=r.facing(input);
        String focus=aim<0?r.direction(input):LimboRiddle.LANE[aim]+" "+r.held()+"/4";
        p.displayClientMessage(Component.literal((r.progress()+1)+"/"+r.rounds()+" · "+r.cue()+" ｜ "+focus+" · "+r.remaining()+" 秒")
            .withStyle(r.held()>0?ChatFormatting.GREEN:r.remaining()<=5?ChatFormatting.GOLD:ChatFormatting.AQUA),true);
    }
}
