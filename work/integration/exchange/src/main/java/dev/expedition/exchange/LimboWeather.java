package dev.expedition.exchange;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.player.Player;
import static dev.expedition.exchange.LimboTide.*;

/** One weather state per current visit. Attacks expire on evacuation, never chase into other dimensions. */
final class LimboWeather {
    private long ready;
    private Region previous;
    private Hunt hunt;
    private boolean high,inEye;
    private long warnedCycle=Long.MIN_VALUE;
    private Region warnedRegion;
    LimboWeather(long now){ready=now+GRACE;}
    boolean busy(){return hunt!=null;}
    private final LimboHorizon.Accent accent=new LimboHorizon.Accent();
    void landscape(ServerPlayer p,long now){
        var v=LimboHorizon.read(p.serverLevel().getSeed(),p.getX(),p.getZ(),now);
        LimboImages.landscape(p,v);
        if(!accent.changed(v,now) || busy())return;
        // Local textures of sand, turning paper and crystal. No simulated door knock or bell count.
        var sound=switch(v.air()){
            case HUSH -> SoundEvents.SOUL_SAND_STEP;
            case CINDER -> SoundEvents.SAND_FALL;
            case SHORE -> SoundEvents.AMETHYST_BLOCK_CHIME;
            default -> SoundEvents.BOOK_PAGE_TURN;
        };
        p.playNotifySound(sound,SoundSource.AMBIENT,.26f,v.cue()==3?.76f:.92f);
    }
    void rest(long now){hunt=null;ready=Math.max(ready,now+GRACE);}
    static Zone at(ServerPlayer p,long now){
        long seed=p.serverLevel().getSeed();
        return LimboField.currents()?LimboDrift.at(seed,p.getBlockX(),p.getBlockZ(),now)
            :zone(seed,p.getBlockX(),p.getBlockZ(),now);
    }
    boolean due(ServerPlayer p,long now){
        return now>=ready && p.level().getDifficulty()!=Difficulty.PEACEFUL && LimboDrift.canStart(at(p,now),now);
    }
    static int marks(ServerPlayer p){
        return LimboField.hazards()?read(Exchange.ledger(p)):0;
    }
    static void info(ServerPlayer p,boolean inside,long now,LimboWeather visit){
        relics(p);
        if(inside)forecast(p,now,visit);
    }
    static void relics(ServerPlayer p){
        var relics=Component.literal("潮汐遗物 · ");
        int mask=marks(p);
        if(mask<0)relics.append("记录异常，暂停加成。");
        else for(Kind k:Kind.values()){
            relics.append(Component.literal(" "+k.relic).withStyle(k.earned(mask)?ChatFormatting.GOLD:ChatFormatting.GRAY));
            if(k.earned(mask))relics.append(LimboImages.icon(LimboImages.SIGNS,k.ordinal()+2));
        }
        p.sendSystemMessage(relics.append(" · 铁砧维护效率，主手持防具用 /mozu service 核对。"));
    }
    static void forecast(ServerPlayer p,long now,LimboWeather visit){
        if(LimboField.currents()){
            var view=LimboHorizon.read(p.serverLevel().getSeed(),p.getX(),p.getZ(),now);
            p.sendSystemMessage(Component.literal("此地 · "+LimboHorizon.legend(view)).withStyle(ChatFormatting.GRAY));
            LimboCurrent.forecast(p,now);
        }
        var area=at(p,now);
        var r=area.region();
        String state=area.eye()?"潮眼 · "+r.kind().weather:area.dangerous()?"危险 · "+r.kind().weather:"静区";
        p.sendSystemMessage(Component.literal(state+" · "+((area.ticksToChange()+19)/20)
            +(area.surge()?" 秒后退潮":" 秒后涨潮")+"。核心 "+r.location()+"，另一处 "
            +other(r,p.getBlockX(),p.getBlockZ()).location()+"。仅供辨向，请绕开悬崖。"));
        if(LimboField.shore()){
            var exit=LimboShore.exit(area,p.getBlockX(),p.getBlockZ());
            if(exit!=null)p.sendSystemMessage(Component.literal("潮界 · "+exit.hint()+"。只测平面距离，先看脚下。"));
        }
        if(p.level().getDifficulty()==Difficulty.PEACEFUL)
            p.sendSystemMessage(Component.literal("和平难度只显示潮汐，不触发猎杀。"));
        else {
            String wait=visit!=null && visit.ready>now?"约 "+((visit.ready-now+19)/20)+" 秒内不会被追猎。":"撤离可避开袭击。";
            p.sendSystemMessage(Component.literal("核心 32×32 格常危，涨潮时沿四边各扩 32 格。"+wait));
        }
    }
    static void wound(ServerPlayer p,boolean boss){
        if(!p.level().dimension().equals(LimboField.DIM) || !LimboTrial.eligible(p) || p.level().getDifficulty()==Difficulty.PEACEFUL || p.isInvulnerable())return;
        float amount=harm(p.getHealth(),boss);
        if(amount>0)p.hurt(p.damageSources().generic(),amount);
    }
    int still(ServerPlayer p,long now,String token){
        if(hunt==null || !hunt.accepts(token,at(p,now)) || p.level().getDifficulty()==Difficulty.PEACEFUL)
            return Exchange.fail(p,"追猎已结束或已离开险区，不扣泪晶。");
        if(!LimboCurrent.pay(p,now))return Exchange.fail(p,"可用泪晶不足，离开险区也可脱身。");
        rest(now);
        LimboImages.depart(p,false);
        p.sendSystemMessage(Component.literal("止潮 · 本次追猎结束，30 秒内免追猎。"+LimboCurrent.balance(p)));
        return 1;
    }
    void escapeOption(ServerPlayer p,long now){
        if(hunt!=null && LimboField.currents() && LimboReserve.canSpend(Exchange.ledger(p),now))
            p.sendSystemMessage(Component.literal("离开险区免费，或").append(Exchange.action("消耗 1 晶止潮","limbo still confirm "+hunt.request)));
    }
    boolean tick(ServerPlayer p,long now,LimboSurvey.Input s){
        var area=at(p,now);
        var site=area.region();
        boolean hostile=p.level().getDifficulty()!=Difficulty.PEACEFUL;
        if(area.dangerous()){
            if(!site.equals(previous) || high!=area.surge() || inEye!=area.eye()){
                previous=site;high=area.surge();inEye=area.eye();
                p.displayClientMessage(Component.empty().append(LimboImages.icon(LimboImages.SIGNS,site.kind().ordinal())).append(" "+site.kind().weather+(inEye?" · 潮眼":high?" · 涨潮":" · 核心")+
                    (hostile?"，可离开险区躲避":" · 和平")).withStyle(ChatFormatting.RED),true);
            }
            if(now%10<5)weather(p,site.kind(),area.surge(),now);
        }else{
            if(previous!=null)p.displayClientMessage(Component.literal("雾退了，已离开险区。"),true);
            previous=null;
        }
        if(hunt==null && LimboField.shore() && LimboShore.warning(area)){
            long cycle=Math.floorDiv(now,PERIOD);
            int seconds=(area.ticksToChange()+19)/20;
            if(cycle!=warnedCycle || !site.equals(warnedRegion) || seconds<=3){
                warnedCycle=cycle;warnedRegion=site;
                var exit=LimboShore.exit(area,p.getBlockX(),p.getBlockZ());
                var animal=site.kind()==Kind.KNOCK?LimboSurvey.Kind.HART:LimboSurvey.Kind.MOTH;
                String signal=animal==LimboSurvey.Kind.HART?"丧铃鹿避潮":"灯腹蛾避雨";
                p.displayClientMessage(Component.empty().append(LimboImages.icon(animal.ordinal(),0))
                    .append(" "+signal+" · "+seconds+" 秒后涨潮 · 潮界在"+exit.hint()+"，当心脚下")
                    .withStyle(ChatFormatting.YELLOW),true);
            }
        }
        if(hunt==null){
            if(!hostile || !LimboDrift.canStart(area,now) || now<ready || !s.standing())return false;
            // Clear both actors if a retreating player stepped straight into the core.
            LimboImages.hide(p.getUUID());
            hunt=new Hunt(site,s.yaw(),1+p.getRandom().nextInt(3),area.eye());
            var exit=LimboField.shore()?LimboShore.exit(area,p.getBlockX(),p.getBlockZ()):null;
            p.sendSystemMessage(Component.literal(site.kind().weather+" · "+site.kind().creature+
                (site.kind()==Kind.KNOCK?"在叩门。等敲完再用潜行回应。":"在借你的脸。等它摘面再低头。")+
                (exit==null?"离开险区可避开。":"潮界在"+exit.hint()+"，留意地形。")).withStyle(ChatFormatting.RED));
            escapeOption(p,now);
        }
        var result=hostile?hunt.step(area,s):Result.ESCAPED;
        var k=hunt.site.kind();
        boolean fromEye=hunt.eye;
        if(result!=Result.ACTIVE){
            hunt=null;ready=now+(result==Result.ESCAPED?GRACE:REST);
            LimboImages.depart(p,result==Result.CLEARED);
            if(result==Result.CLEARED){
                var tag=Exchange.ledger(p);
                if(collect(tag,k)){
                    p.getPersistentData().put(Player.PERSISTED_NBT_TAG,tag);
                    p.sendSystemMessage(Component.literal("收容 "+k.creature+" · 获得 "+k.relic+"。"
                        +k.use+"工业维护每份修复量提高约一成。").withStyle(ChatFormatting.GOLD));
                }else if(!LimboField.currents())p.sendSystemMessage(Component.literal(read(tag)<0?"遗物记录异常，未改写。":"异象消散，已有遗物不会叠加。"));
                if(LimboField.currents())LimboCurrent.grant(p,k,now,fromEye?LimboReserve.Source.EYE:LimboReserve.Source.HUNT);
            }else if(result==Result.HIT){
                p.displayClientMessage(Component.literal(k.creature+"撕去了你的影子。").withStyle(ChatFormatting.RED),true);
                wound(p,false);
            }else p.displayClientMessage(Component.literal("异象失去了你的踪迹。"),true);
            return true;
        }
        if(k==Kind.KNOCK && hunt.beat())
            p.playNotifySound(SoundEvents.WOODEN_DOOR_CLOSE,SoundSource.AMBIENT,0.6f,0.52f);
        if(hunt.age()==Hunt.WARNING+1)
            p.playNotifySound(SoundEvents.BOOK_PAGE_TURN,SoundSource.AMBIENT,0.65f,0.6f);
        double range=hunt.warning()?5.6-hunt.age()*0.055:4.28-(hunt.age()-Hunt.WARNING)*0.09;
        LimboImages.showCue(p,k==Kind.KNOCK?LimboImages.KNOCK:LimboImages.MIRROR,hunt.age(),hunt.yaw,range,0.45,hunt.visualCue());
        p.displayClientMessage(Component.literal(k.creature+" · "+hunt.hint()+" · "+hunt.seconds()+" 秒")
            .withStyle(hunt.warning()?ChatFormatting.YELLOW:ChatFormatting.RED),true);
        return true;
    }
    private static void weather(ServerPlayer p,Kind kind,boolean high,long now){
        var level=p.serverLevel();
        if(kind==Kind.MIRROR){
            level.sendParticles(p,ParticleTypes.WHITE_ASH,false,p.getX(),p.getY()+2.15,p.getZ(),high?12:6,2,0.8,2,0.015);
        }else{
            double a=(now%160)*Math.PI/80;
            for(int side:new int[]{-1,1})
                level.sendParticles(p,ParticleTypes.SMOKE,false,p.getX()+side*2*Math.cos(a),p.getY()+0.32,
                    p.getZ()+side*2*Math.sin(a),high?5:2,0.12,0.14,0.12,0.003);
        }
    }
}
