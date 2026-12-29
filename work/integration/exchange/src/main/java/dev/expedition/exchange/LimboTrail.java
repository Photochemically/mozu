package dev.expedition.exchange;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.Exchange.fail;
import static dev.expedition.exchange.LimboShore.*;

/** Short-lived, viewer-local evidence. No world or inventory mutation. */
final class LimboTrail {
    private Watch watch;
    private Pair glimpse;
    private LimboTide.Region seen;
    private Pair seenPair;
    private long seenCycle=Long.MIN_VALUE,nextHint;
    private float yaw;
    private int frames,flight;
    boolean busy(){return watch!=null;}
    void stop(){watch=null;glimpse=null;frames=0;flight=0;}
    static void guide(ServerPlayer p,long now){
        var zone=LimboWeather.at(p,now);
        var r=zone.region();
        Pair pair=available(zone,p.getBlockX(),p.getBlockZ());
        int wait=waitTicks(zone);
        var heading=Component.literal(wait>0?"还有 "+((wait+19)/20)+" 秒退潮可观测":"退潮 · 还能开始 "+((opening(zone)+19)/20)+" 秒");
        if(pair!=null)heading.append(" · "+pair.title).append(action("观察合影","limbo echo"));
        p.sendSystemMessage(heading);
        p.sendSystemMessage(Component.literal("核心 X "+r.x()+" Z "+r.z()+" · 北 32 灯下听铃，东 32 鹿后有人，西 32 回头照客。绕过核心，勿直穿。"));
        p.sendSystemMessage(Component.literal("副手放普通书，面朝空处。灯下听铃和回头照客另备火把。")
            .append(action("遗物用途","limbo relics")));
    }
    static void relics(ServerPlayer p){
        var guard=LimboGuard.read(Exchange.ledger(p));
        if(guard.echoes()<0)fail(p,"合影记录异常，暂停收录及对应加成。");
        for(var pair:Pair.values()){
            String note=switch(pair){
                case BELL -> "哑门轴和同系科技两件，落块、铁砧与滴水石 −12%";
                case SHADOW -> "缝脸线和同系神秘两件，直接或间接魔法 −8%";
                case RETURN -> "回头针和同系潜水头靴，溺水 −12%";
            };
            var type=switch(pair){
                case BELL -> Weaves.Effect.DEBRIS;
                case SHADOW -> Weaves.Effect.ARCANE;
                case RETURN -> Weaves.Effect.DROWN;
            };
            String state=!pair.found(guard.echoes())?"未录":!guard.earned(type)?"缺遗物":"已解锁";
            p.sendSystemMessage(Component.literal(state+" · "+pair.title+" · "+note)
                .withStyle(guard.earned(type)?ChatFormatting.AQUA:ChatFormatting.GRAY));
        }
        var sets=Exchange.loaded.sets();
        if(sets.parts().isEmpty())fail(p,"防具混搭未启用，合影仍可收录。");
        else p.sendSystemMessage(Component.literal("当前合影防护 · "+guard.summary(SuitEffects.worn(p,sets).resolve())+"。与寂静装备同类取高。")
            .append(action("试搭","gear set")));
    }
    int begin(ServerPlayer p,long now,LimboSurvey.Input input){
        var z=LimboWeather.at(p,now);
        var pair=available(z,p.getBlockX(),p.getBlockZ());
        if(pair==null){guide(p,now);return 0;}
        if(read(Exchange.ledger(p))<0)return fail(p,"合影记录异常。");
        if(!p.getOffhandItem().is(Items.BOOK))return fail(p,"副手放一本普通书，观察不会消耗它。");
        if(pair.needsLight() && !input.light())return fail(p,"先在主手举起火把或提灯。");
        clear(p);
        watch=new Watch(pair,z.region(),input);
        p.sendSystemMessage(Component.literal(pair.title+" · 站在原地，每步保持一秒。收起副手书可退出。")
            .append(action("退出","limbo leave")));
        return 1;
    }
    private void clear(ServerPlayer p){stop();LimboImages.hide(p.getUUID());}
    boolean observe(ServerPlayer p,long now,LimboSurvey.Input input){
        var pair=watch.pair;
        int before=watch.phase();
        var result=watch.step(LimboWeather.at(p,now),input,p.getOffhandItem().is(Items.BOOK));
        if(result==Result.WAIT){
            if(watch.phase()!=before)p.playNotifySound(SoundEvents.BOOK_PAGE_TURN,SoundSource.AMBIENT,.55f,.86f);
            project(p,pair,watch.age(),watch.phase(),watch.origin.yaw(),input);
            p.displayClientMessage(Component.literal(pair.title+" · "+watch.hint()).withStyle(ChatFormatting.AQUA),true);
            return true;
        }
        stop();
        if(result==Result.CANCELLED)LimboImages.hide(p.getUUID());
        else LimboImages.depart(p,result==Result.FINISHED);
        if(result==Result.FINISHED){
            var tag=Exchange.ledger(p);
            boolean fresh=collect(tag,pair);
            if(fresh)p.getPersistentData().put(Player.PERSISTED_NBT_TAG,tag);
            if(read(tag)<0)fail(p,"记录异常，未写入合影。");
            else p.sendSystemMessage(Component.literal((fresh?"记下合影 · ":"已记录 · ")+pair.title)
                .append(action("查看用途","limbo relics")));
        }else p.displayClientMessage(Component.literal(result==Result.EXPIRED?"合影淡去了。":"合影中止，未消耗书。"),true);
        return false;
    }
    boolean glimpse(ServerPlayer p,long now,LimboSurvey.Input input,LimboTide.Zone z){
        if(LimboShore.warning(z)){
            if(flight==0){clear(p);yaw=input.yaw();}
            var exit=LimboShore.exit(z,p.getBlockX(),p.getBlockZ());
            boolean hart=z.region().kind()==LimboTide.Kind.KNOCK;
            int row=hart?LimboImages.HART:LimboImages.MOTH;
            LimboImages.show(p,row,flight,exit.fleeingYaw(yaw,flight),2.7+Math.min(40,flight)*.1,hart ? 0.38 : 1.32);
            flight++;
            return true;
        }
        if(flight!=0){stop();LimboImages.depart(p,false);return true;}
        var pair=available(z,p.getBlockX(),p.getBlockZ());
        if(glimpse!=null && (glimpse!=pair || !z.region().equals(seen) || frames>=16)){
            stop();LimboImages.depart(p,false);return true;
        }
        if(pair==null || !input.standing() && glimpse==null)return false;
        if(glimpse==null){
            long cycle=Math.floorDiv(now,LimboTide.PERIOD);
            if(cycle==seenCycle && seenPair==pair && z.region().equals(seen))return false;
            if(pair.found(read(Exchange.ledger(p))))return false;
            seenCycle=cycle;seenPair=glimpse=pair;seen=z.region();yaw=input.yaw();
            p.displayClientMessage(Component.literal("退潮 · "+pair.title+" · 副手持普通书，点击观察合影").withStyle(ChatFormatting.AQUA),true);
            if(now>=nextHint){
                nextHint=now+400;
                p.sendSystemMessage(Component.literal(pair.title+" · "+pair.first.name+"遇见"+pair.second.name)
                    .append(action("观察合影","limbo echo")).append(action("找潮痕","limbo shore")));
            }
        }
        project(p,pair,frames++,0,yaw,input);
        return true;
    }
    private static void project(ServerPlayer p,Pair pair,int frame,int phase,float yaw,LimboSurvey.Input input){
        // The moth follows light, the hart lowers its antlers, the guest closes in when unseen.
        for(int i=0;i<2;i++){
            var k=i==0?pair.first:pair.second;
            double offset=i==0?-16:16;
            if(phase>0)offset*=.6;
            double angle=Math.toRadians(yaw+offset);
            double d=switch(k){
                case MOTH -> input.light()?2.8:4.2;
                case HART -> input.crouch()?3.4:4.5;
                case GUEST -> Math.cos(Math.toRadians(input.yaw()-yaw))<0?2.2:3.9;
            };
            double h=k==LimboSurvey.Kind.MOTH?1.35+.12*Math.sin(frame*.52):.38;
            if(k==LimboSurvey.Kind.HART && input.crouch())h-=.2;
            LimboImages.place(p,i,k.ordinal(),0,input.x()-Math.sin(angle)*d,input.y()+h,input.z()+Math.cos(angle)*d);
        }
    }
}
