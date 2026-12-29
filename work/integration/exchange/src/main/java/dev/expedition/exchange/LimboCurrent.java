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
import static dev.expedition.exchange.LimboDrift.*;
import static dev.expedition.exchange.LimboReserve.Source;
import static dev.expedition.exchange.LimboTide.Kind;

/** Only the holder sees the trail, gathering progress and charge transactions. */
final class LimboCurrent {
    private Gathering gathering;
    private Eye noticed;
    private long warning=Long.MIN_VALUE;
    private static Eye local(ServerPlayer p,long now){
        long seed=p.serverLevel().getSeed();
        return eye(seed,LimboTide.zone(seed,p.getBlockX(),p.getBlockZ(),now).region(),now);
    }
    static void forecast(ServerPlayer p,long now){
        var e=local(p,now);
        var after=eye(p.serverLevel().getSeed(),e.region(),(e.tide()+1)*LimboTide.PERIOD);
        p.sendSystemMessage(Component.literal(e.region().kind().weather+"潮眼 · "+e.location()+" · "+e.phase().label+"余 "+e.seconds()
            +" 秒。下轮 "+after.location()+"。绕开核心，注意脚下。").withStyle(ChatFormatting.LIGHT_PURPLE));
        int tick=Math.floorMod(now,LimboTide.PERIOD);
        String window=switch(e.phase()){
            case FORMING -> "张开后先追猎，"+((SETTLE-tick+19)/20)+" 秒后可采集。";
            case OPEN -> e.left()>=5*(LimboTide.Hunt.WARNING+LimboTide.Hunt.REPLY)
                ?"追猎中，"+e.seconds()+" 秒后可采集。":"仅剩已开始的追猎，"+e.seconds()+" 秒后可采集。";
            case SILT -> "余潮可采集，主手留空潜行三秒。";
            case QUIET -> "本轮已结束，"+((e.left()+LimboTide.HIGH+19)/20)+" 秒后下处张开。";
        };
        String reason=status(p,e.region().kind(),now);
        p.sendSystemMessage(Component.literal(window+balance(p)+"。"+reason));
        var line=Component.literal("收容异象得 1 晶，潮眼内得 2 晶。已有对应遗物可在余潮采 1 晶。每潮只收一次。");
        if(reason.isEmpty() && e.phase()==Phase.SILT && e.contains(p.getBlockX(),p.getBlockZ()) && !LimboField.occupied(p))
            line.append(action("采晶","limbo sift"));
        p.sendSystemMessage(line);
    }
    static String balance(ServerPlayer p){
        var b=LimboReserve.read(Exchange.ledger(p));
        return b==null?"潮晶记录异常":"潮晶 "+b.stock()+"/"+LimboReserve.CAP;
    }
    static void info(ServerPlayer p,long now){
        var line=Component.literal(balance(p)+" · 可中止追猎或给终审补注。");
        if(p.level().dimension().equals(LimboField.DIM)){
            var e=local(p,now);
            line.append(action("查潮眼","limbo shore"));
            if(e.phase()==Phase.SILT && e.contains(p.getBlockX(),p.getBlockZ()) && !LimboField.occupied(p)
                    && status(p,e.region().kind(),now).isEmpty())
                line.append(action("采晶","limbo sift"));
        }
        p.sendSystemMessage(line);
    }
    private static String status(ServerPlayer p,Kind k,long now){
        return switch(LimboReserve.status(Exchange.ledger(p),k,now)){
            case INVALID -> "记录异常，暂停采晶。";
            case CLOCK -> "采集记录领先于世界时钟，暂停收支。";
            case FULL -> "潮晶已满。";
            case COLLECTED -> "本潮已收，下一潮再来。";
            case NEED_RELIC -> "先收容"+k.creature+"获得"+k.relic+"。";
            case READY -> "";
        };
    }
    static void grant(ServerPlayer p,Kind k,long now,Source source){
        var tag=Exchange.ledger(p);
        int amount=LimboReserve.gain(tag,k,now,source);
        if(amount==0){
            p.sendSystemMessage(Component.literal(status(p,k,now)));return;
        }
        p.getPersistentData().put(Player.PERSISTED_NBT_TAG,tag);
        LimboImages.front(p,LimboEffect.CRYSTAL,amount,2.25,.42);
        p.sendSystemMessage(Component.literal("潮晶 +"+amount+" · "+balance(p)).withStyle(ChatFormatting.AQUA));
        p.playNotifySound(SoundEvents.AMETHYST_BLOCK_CHIME,SoundSource.AMBIENT,0.6f,1.1f);
    }
    static boolean pay(ServerPlayer p,long now){
        var tag=Exchange.ledger(p);
        if(!LimboReserve.spend(tag,now))return false;
        p.getPersistentData().put(Player.PERSISTED_NBT_TAG,tag);
        return true;
    }
    boolean busy(){return gathering!=null;}
    void cancel(){gathering=null;}
    int start(ServerPlayer p,long now,LimboSurvey.Input s){
        var e=local(p,now);
        if(e.phase()!=Phase.SILT || !e.contains(p.getBlockX(),p.getBlockZ()))
            return fail(p,"请到余潮中的潮眼采晶。用 /mozu limbo shore 查看位置与时段。");
        String reason=status(p,e.region().kind(),now);
        if(!reason.isEmpty())return fail(p,reason);
        gathering=new Gathering(e,s);
        p.sendSystemMessage(Component.literal("留在原地，主手留空并潜行三秒。").append(action("取消","limbo leave")));
        return 1;
    }
    boolean sample(ServerPlayer p,long now,LimboSurvey.Input s){
        var result=gathering.sample(now,s);
        if(result==Result.ACTIVE){
            int n=gathering.progress();
            double angle=n*Math.PI/3;
            p.serverLevel().sendParticles(p,ParticleTypes.END_ROD,false,p.getX()+0.8*Math.sin(angle),
                p.getY()+0.4+n*0.08,p.getZ()+0.8*Math.cos(angle),2,0.02,0.02,0.02,0);
            p.displayClientMessage(Component.literal("采晶 · 空手潜行 "+n+"/"+Gathering.NEED+" · "+gathering.seconds()+" 秒"),true);
            return true;
        }
        var site=gathering.site;
        cancel();
        if(result==Result.FINISHED)grant(p,site.region().kind(),now,Source.SILT);
        else p.sendSystemMessage(Component.literal(result==Result.TIMEOUT?"采晶超时。":"已离开采集点。"));
        return false;
    }
    // Independent of action-bar priorities. A live hunt also sees the low tide marks.
    static void ambient(ServerPlayer p,long now){
        var e=local(p,now);
        LimboImages.tide(p,LimboEffect.water(e,p.getBlockX(),p.getBlockZ()));
    }
    boolean signal(ServerPlayer p,long now,LimboTide.Zone z){
        if(z.distance()!=2)return false;
        var e=eye(p.serverLevel().getSeed(),z.region(),now);
        if(!e.contains(p.getBlockX(),p.getBlockZ()) || e.phase()==Phase.QUIET)return false;
        boolean entering=noticed==null || e.tide()!=noticed.tide() || e.phase()!=noticed.phase() || !e.region().equals(noticed.region());
        if(entering){
            noticed=e;
            if(e.phase()==Phase.SILT){
                String reason=status(p,e.region().kind(),now);
                var msg=Component.literal("潮眼退去 · ");
                if(reason.isEmpty())msg.append("余潮还有 "+e.seconds()+" 秒。").append(action("原地采晶","limbo sift"));
                else msg.append(reason);
                p.sendSystemMessage(msg);
            }else if(e.phase()==Phase.OPEN && !canStart(z,now)){
                p.sendSystemMessage(Component.literal("潮眼即将退去，不再发起新追猎。"));
            }else if(e.phase()==Phase.FORMING){
                p.sendSystemMessage(Component.literal("脚下潮眼正在凝聚。"+e.seconds()+" 秒后进入追猎期。")
                    .append(action("查潮眼","limbo shore")));
            }
        }
        if(e.warns()){
            var out=exit(e,p.getBlockX(),p.getBlockZ());
            if(warning!=e.tide()){
                warning=e.tide();
                p.playNotifySound(SoundEvents.AMETHYST_BLOCK_CHIME,SoundSource.AMBIENT,0.55f,0.5f);
            }
            p.displayClientMessage(Component.literal("潮眼将在 "+e.seconds()+" 秒后张开 · 向"+out.hint()+"，留意地形")
                .withStyle(ChatFormatting.YELLOW),true);
        }
        if(e.phase()!=Phase.OPEN && now%10<5){
            boolean forming=e.phase()==Phase.FORMING;
            double angle=(now%120)*Math.PI/60;
            double radius=forming?0.9+1.8*e.left()/LimboTide.HIGH:1.5;
            for(int i=0;i<3;i++){
                angle+=2*Math.PI/3;
                p.serverLevel().sendParticles(p,forming?ParticleTypes.REVERSE_PORTAL:ParticleTypes.END_ROD,false,
                    p.getX()+radius*Math.sin(angle),p.getY()+0.25,p.getZ()+radius*Math.cos(angle),2,0.08,0.07,0.08,0);
            }
        }
        return true;
    }
}
