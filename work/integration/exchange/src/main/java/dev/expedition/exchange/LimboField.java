package dev.expedition.exchange;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.Exchange.fail;
import static dev.expedition.exchange.LimboSurvey.*;

/** Sightings are harmless. Only a player asking to observe gets a timed task. */
final class LimboField {
    static final ResourceKey<Level> DIM=ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse("dimdoors:limbo"));
    private static final Map<UUID,Visit> visits=new HashMap<>();
    private static boolean enabled,hazards,shore,archive,currents;
    private static final class Visit {
        final BlockPos entry;
        final LimboWeather weather;
        final Reading reading=new Reading();
        final LimboTrail trail=new LimboTrail();
        final LimboExcursion excursion=new LimboExcursion();
        final LimboCurrent current=new LimboCurrent();
        Cell seen;
        long next;
        int glimpse,approach;
        float yaw;
        Observation focus;
        Visit(ServerPlayer p){entry=p.blockPosition();next=now(p)+60;weather=new LimboWeather(now(p));}
    }
    static void configure(int profile){
        if(profile<2 || hazards!=(profile>=3) || shore!=(profile>=4) || archive!=(profile>=5) || currents!=(profile==6)){
            for(var id:visits.keySet())LimboImages.forget(id);
            visits.clear();
        }
        enabled=profile>=2;hazards=profile>=3;shore=profile>=4;archive=profile>=5;currents=profile==6;
    }
    static boolean currents(){return currents;}
    static boolean archive(){return archive;}
    static boolean shore(){return shore;}
    static boolean hazards(){return hazards;}
    static boolean active(){return enabled;}
    static int marks(ServerPlayer p){return enabled?read(Exchange.ledger(p)):0;}
    static boolean glimpsing(ServerPlayer p){
        var v=visits.get(p.getUUID());
        return v!=null && v.glimpse>0;
    }
    static boolean occupied(ServerPlayer p){
        var visit=visits.get(p.getUUID());
        return visit!=null && (visit.focus!=null || visit.current.busy() || visit.excursion.busy() || visit.trail.busy() || visit.weather.busy());
    }
    static void entered(ServerPlayer p){
        if(enabled && p.level().dimension().equals(DIM)){
            visits.put(p.getUUID(),new Visit(p));
            if(LimboTrial.eligible(p))p.sendSystemMessage(Component.literal("边狱三异 · 副手持普通书，潜行两秒观察。")
                .append(action("翻阅同行簿","limbo")));
            if(hazards && LimboTrial.eligible(p))p.sendSystemMessage(Component.literal("静潮与灰雨中会被追猎。前 30 秒免追猎，撤离险区可避开。"));
        }
    }
    static void remove(UUID id){
        visits.remove(id);LimboImages.forget(id);
    }
    static void afterFight(ServerPlayer p){
        var v=visits.get(p.getUUID());
        if(v!=null){
            v.weather.rest(now(p));
            v.next=now(p)+400;
            v.reading.ready(false);
        }
    }
    static void pause(ServerPlayer p){reset(p);LimboImages.hide(p.getUUID());}
    private static void reset(ServerPlayer p){
        var v=visits.get(p.getUUID());
        if(v!=null){v.focus=null;v.trail.stop();v.excursion.stop();v.current.cancel();v.glimpse=0;v.next=now(p)+400;}
    }
    private static long now(ServerPlayer p){return p.server.overworld().getGameTime();}
    private static Cell cell(ServerPlayer p){return Cell.at(p.getBlockX(),p.getBlockZ());}
    private static Input sample(ServerPlayer p){
        var s=p.getMainHandItem();
        return new Input(p.getX(),p.getY(),p.getZ(),p.getYRot(),p.getXRot(),p.onGround()&&!p.isSleeping()&&p.containerMenu==p.inventoryMenu,
            p.isShiftKeyDown(),s.is(Items.TORCH)||s.is(Items.SOUL_TORCH)||s.is(Items.LANTERN)||s.is(Items.SOUL_LANTERN),s.isEmpty());
    }
    private static void journal(ServerPlayer p,int value){
        var tag=Exchange.ledger(p);
        if(tag==null)return;
        tag.putInt(KEY,value);
        p.getPersistentData().put(Player.PERSISTED_NBT_TAG,tag);
    }
    static void seal(ServerPlayer p){
        var tag=Exchange.ledger(p);
        if(imprint(tag)){
            journal(p,read(tag));
            p.sendSystemMessage(Component.literal("同行簿上多了一枚金印。逆读完成，原有领奖次数不变。").withStyle(ChatFormatting.GOLD));
        }
    }
    static int sift(ServerPlayer p){
        if(!currents || !p.level().dimension().equals(DIM) || !LimboTrial.eligible(p) || !sample(p).standing())
            return fail(p,"请在启用潮眼的边狱以生存模式站稳。");
        if(LimboTrial.member(p) || occupied(p))return fail(p,"请先完成当前事件。");
        var v=visits.computeIfAbsent(p.getUUID(),id->new Visit(p));
        int result=v.current.start(p,now(p),sample(p));
        if(result==1){
            v.trail.stop();v.reading.consume();v.glimpse=0;v.next=now(p)+400;
            LimboImages.hide(p.getUUID());
        }
        return result;
    }
    static int still(ServerPlayer p,String token){
        if(!currents || !p.level().dimension().equals(DIM) || !LimboTrial.eligible(p)
                || LimboTrial.member(p) || !hunted(p))return fail(p,"当前没有可中止的追猎。");
        return visits.get(p.getUUID()).weather.still(p,now(p),token);
    }
    static int map(ServerPlayer p){return LimboExcursion.map(p,now(p));}
    static int explore(ServerPlayer p){
        if(!archive || !p.level().dimension().equals(DIM) || !LimboTrial.eligible(p) || !sample(p).standing())
            return fail(p,"请在边狱遗址内以生存模式站稳并关闭容器。");
        if(LimboTrial.member(p) || occupied(p))return fail(p,"请先完成当前事件。");
        if(!LimboExcursion.canRead(p))return fail(p,"遗址记录异常。");
        var v=visits.computeIfAbsent(p.getUUID(),id->new Visit(p));
        int started=v.excursion.enter(p,now(p),sample(p));
        if(started==1){
            v.trail.stop();v.reading.consume();v.glimpse=0;v.next=now(p)+400;
        }
        return started;
    }
    static int echo(ServerPlayer p){
        if(!shore || !p.level().dimension().equals(DIM) || !LimboTrial.eligible(p) || !sample(p).standing())
            return fail(p,"请在启用退潮合影的边狱以生存模式站稳。");
        if(LimboTrial.member(p) || occupied(p))return fail(p,"请先完成当前事件。");
        var v=visits.computeIfAbsent(p.getUUID(),id->new Visit(p));
        int result=v.trail.begin(p,now(p),sample(p));
        if(result==1){v.glimpse=0;v.next=now(p)+400;}
        return result;
    }
    static int route(ServerPlayer p){
        if(!shore || !p.level().dimension().equals(DIM))return fail(p,"请到边狱查看潮痕。");
        var visit=visits.get(p.getUUID());
        LimboWeather.forecast(p,now(p),visit==null?null:visit.weather);
        LimboTrail.guide(p,now(p));
        return 1;
    }
    static int relics(ServerPlayer p){
        if(!shore)return fail(p,"合影未启用。");
        LimboWeather.relics(p);
        LimboTrail.relics(p);
        if(currents)LimboCurrent.info(p,now(p));
        return 1;
    }
    private static void bookOffer(ServerPlayer p,int mask,MutableComponent line){
        if(!complete(mask))return;
        line.append(action("翻阅","limbo read"));
        var state=Claims.status(Exchange.ledger(p),BOOK,id->true);
        if(state==Claims.Status.READY)line.append(action("领取图鉴","limbo book"));
        else if(state==Claims.Status.INVALID)line.append(" · 图鉴记录异常");
    }
    static void info(ServerPlayer p){
        if(!enabled)return;
        int mask=marks(p);
        if(mask<0){fail(p,"同行簿异常，暂停观测和发放。");return;}
        var line=Component.literal("同行簿 "+Integer.bitCount(mask&ALL)+"/3"+((mask&SEAL)!=0?" · 逆读金印":""));
        for(var k:Kind.values()){
            line.append(Component.literal(" "+(k.found(mask)?k.relic:k.name))
                .withStyle(k.found(mask)?ChatFormatting.AQUA:ChatFormatting.GRAY));
        }
        bookOffer(p,mask,line);
        if((mask&SEAL)!=0)line.append(" ").append(LimboImages.icon(LimboImages.RELIC,3));
        p.sendSystemMessage(line);
        if(shore){
            int echoes=LimboShore.read(Exchange.ledger(p));
            var shortcuts=Component.literal(echoes<0?"合影记录异常":"合影 "+Integer.bitCount(echoes)+"/3").append(action("遗物","limbo relics")).append(action("点名人","limbo rules"));
            if(p.level().dimension().equals(DIM)){
                shortcuts.append(action("潮汐","limbo shore"));
                if(!occupied(p) && LimboShore.available(LimboWeather.at(p,now(p)),p.getBlockX(),p.getBlockZ())!=null)
                    shortcuts.append(action("合影","limbo echo"));
            }
            p.sendSystemMessage(shortcuts);
            if(archive)LimboExcursion.summary(p,now(p));
            if(currents)LimboCurrent.info(p,now(p));
        }else if(hazards){
            var v=visits.get(p.getUUID());
            LimboWeather.info(p,p.level().dimension().equals(DIM),now(p),v==null?null:v.weather);
        }
        if(!p.level().dimension().equals(DIM))return;
        var cell=cell(p);
        long seed=p.serverLevel().getSeed();
        Kind here=cell.kind(seed);
        var local=Component.literal("此地 · "+here.name);
        if(!here.found(mask))local.append(here==Kind.MOTH?"（备好火把）":"");
        if(hunted(p)){
            local.append(" · 离开险区即可脱身");
            visits.get(p.getUUID()).weather.escapeOption(p,now(p));
        }
        else if(occupied(p))local.append(action("放弃观察","limbo leave"));
        else if(!LimboTrial.member(p))local.append(action("开始观察","limbo survey"));
        String directions=cell.bearings(seed,mask);
        if(!directions.isEmpty())local.append("。沿当前 Z 寻找，"+directions+"，请自行绕开危险地形。");
        p.sendSystemMessage(local);
        if(Kind.GUEST.found(mask)){
            Visit v=visits.get(p.getUUID());
            if(v!=null)p.sendSystemMessage(Component.literal("回头针 · 入境或重登点 · "+
                heading(v.entry.getX()-p.getBlockX(),v.entry.getZ()-p.getBlockZ())+"，高度 "+v.entry.getY()+"。仅作路标。"));
        }
    }
    static int begin(ServerPlayer p){
        if(!enabled || !p.level().dimension().equals(DIM) || !LimboTrial.eligible(p) || !sample(p).standing())
            return fail(p,"请以生存模式在边狱站稳，关闭容器。");
        if(LimboTrial.member(p)||occupied(p))return fail(p,"请先完成当前事件。");
        var existing=visits.get(p.getUUID());
        if(hazards && existing!=null && existing.weather.due(p,now(p)))return fail(p,"异象即将出现，请先撤离或应对。");
        if(marks(p)<0)return fail(p,"同行簿异常。");
        var kind=cell(p).kind(p.serverLevel().getSeed());
        if(kind==Kind.MOTH && !sample(p).light())return fail(p,"先在主手举起火把或提灯，观察不会消耗它。");
        Visit v=visits.computeIfAbsent(p.getUUID(),id->new Visit(p));
        v.trail.stop();LimboImages.hide(p.getUUID());
        v.focus=new Observation(kind,sample(p));v.glimpse=0;v.seen=cell(p);
        p.sendSystemMessage(Component.literal(kind.name+" · 15 秒内在原地应对，别离开起点 6 格。"+v.focus.prompt())
            .append(action("取消","limbo leave")));
        return 1;
    }
    private static boolean hunted(ServerPlayer p){
        var v=visits.get(p.getUUID());return v!=null && v.weather.busy();
    }
    static int cancel(ServerPlayer p){
        if(hunted(p))return fail(p,"异象正在追猎，离开险区即可脱身。");
        if(!occupied(p))return 0;
        pause(p);p.sendSystemMessage(Component.literal("已停止观察。"));return 1;
    }
    static void tick(MinecraftServer server){
        if(!enabled)return;
        var level=server.getLevel(DIM);
        if(level==null)return;
        for(var p:level.players()){
            if(LimboTrial.member(p))continue;
            if(!LimboTrial.eligible(p)){
                if(visits.containsKey(p.getUUID()))remove(p.getUUID());
                continue;
            }
            var v=visits.computeIfAbsent(p.getUUID(),id->new Visit(p));
            long time=now(p);
            var input=sample(p);
            boolean reading=p.getOffhandItem().is(Items.BOOK) && input.standing() && input.crouch();
            boolean started=v.reading.ready(reading);
            if(currents && !v.excursion.busy() && !v.trail.busy() && v.focus==null)
                v.weather.landscape(p,time);
            if(v.current.busy()){
                if(reading)v.reading.consume();
                if(v.current.sample(p,time,input))continue;
                v.next=time+400;
                v.weather.tick(p,time,input);
                continue;
            }
            if(v.excursion.busy()){
                if(reading)v.reading.consume();
                if(v.excursion.play(p,input))continue;
                v.next=time+400;
                v.weather.tick(p,time,input);
                continue;
            }
            if(v.trail.busy()){
                if(reading)v.reading.consume();
                if(v.trail.observe(p,time,input))continue;
                v.next=time+400;
                // Leaving for the core never suppresses a due hunt.
                if(hazards)v.weather.tick(p,time,input);
                continue;
            }
            if(currents && v.focus!=null && v.weather.due(p,time)){
                pause(p);
                p.sendSystemMessage(Component.literal("追猎已到，观察中止。离开险区可避开。"));
            }
            if(hazards && v.focus==null && v.weather.tick(p,time,input)){
                v.reading.ready(false);v.glimpse=0;v.trail.stop();v.next=time+400;continue;
            }
            if(started && v.focus==null){
                if(!cell(p).kind(level.getSeed()).found(marks(p))){begin(p);continue;}
                if(shore && LimboShore.available(LimboWeather.at(p,time),p.getBlockX(),p.getBlockZ())!=null){
                    echo(p);continue;
                }
            }
            if(v.focus!=null){observe(p,v);continue;}
            if(shore){
                var zone=LimboWeather.at(p,time);
                boolean eye=currents && v.current.signal(p,time,zone);
                if(archive && !eye && zone.distance()>=2 && v.glimpse==0)v.excursion.notice(p,time,input);
                if(LimboShore.warning(zone))v.glimpse=0;
                if(v.glimpse==0 && v.trail.glimpse(p,time,input,zone))continue;
            }
            if(v.glimpse>0 || time>=v.next)glimpse(p,v);
        }
    }
    private static void glimpse(ServerPlayer p,Visit v){
        if(v.glimpse==0){
            v.next=now(p)+40;
            Cell here=cell(p);
            if(here.equals(v.seen)||!sample(p).standing())return;
            v.seen=here;v.next=now(p)+400;
            if(here.kind(p.serverLevel().getSeed()).found(marks(p)))return;
            v.glimpse=16;v.approach=0;v.yaw=p.getYRot()+25;
            String name=here.kind(p.serverLevel().getSeed()).name;
            p.displayClientMessage(Component.literal("余光中出现了"+name+" · /mozu limbo"),true);
        }
        if(--v.glimpse==0 || !cell(p).equals(v.seen)){
            v.glimpse=0;LimboImages.depart(p,false);return;
        }
        var kind=v.seen.kind(p.serverLevel().getSeed());
        boolean unseen=Math.cos(Math.toRadians(p.getYRot()-v.yaw))<0;
        if(kind==Kind.GUEST && unseen && v.approach<8)v.approach++;
        double distance=switch(kind){
            case MOTH -> sample(p).light()?2.5:4.5;
            case HART -> p.isShiftKeyDown()?3.5:4.0+(16-v.glimpse)*0.22;
            case GUEST -> 4.8-v.approach*0.24;
        };
        LimboImages.show(p,kind.ordinal(),v.glimpse,v.yaw,distance,kind==Kind.MOTH?1.4:0.45);
    }
    private static void observe(ServerPlayer p,Visit visit){
        var o=visit.focus;
        int before=o.phase();
        var outcome=o.step(sample(p));
        if(outcome!=Outcome.ACTIVE){
            reset(p);
            if(outcome==Outcome.OUTSIDE)LimboImages.hide(p.getUUID());
            else LimboImages.depart(p,outcome==Outcome.FOUND);
            var tag=Exchange.ledger(p);
            boolean added=outcome==Outcome.FOUND && record(tag,o.kind);
            int mask=read(tag);
            if(mask<0){fail(p,"同行簿异常，暂停观测和发放。");return;}
            if(added)journal(p,mask);
            // Keep the departing figure visible. The full journal stays one click away.
            var result=Component.literal(added?"收录 "+o.kind.name+" · "+o.kind.relic:switch(outcome){
                case FOUND -> "观察完毕，未重复发放";
                case CAUGHT -> "跟脚客追上了你的影子，又消失了";
                case EXPIRED -> "书页褪色了，可以再次观察";
                default -> "超出范围，观察已停止";
            });
            if(added)result.withStyle(s->s.withColor(ChatFormatting.GREEN)
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,Component.literal(o.kind.power+"。"))));
            result.append(" · "+Integer.bitCount(mask&ALL)+"/3");
            bookOffer(p,mask,result);
            p.sendSystemMessage(result.append(action("详情","limbo")));
            return;
        }
        if(o.kind==Kind.GUEST && o.phase()!=before)
            p.playNotifySound(SoundEvents.BOOK_PAGE_TURN,SoundSource.AMBIENT,0.5f,0.75f);
        if(o.kind==Kind.HART && (before!=o.phase() || o.age()==1))
            p.playNotifySound(SoundEvents.NOTE_BLOCK_CHIME.value(),SoundSource.AMBIENT,0.5f,o.low()?0.7f:1.4f);
        double distance=switch(o.kind){
            case MOTH -> o.phase()==0?4.2:2.4;
            case HART -> 3.6;
            case GUEST -> o.phase()==0?5:3.4-o.closing()*0.1;
        };
        var yaw=o.origin.yaw();
        if(o.kind==Kind.MOTH)yaw+=8*Math.sin(o.age()*0.25);
        LimboImages.showCue(p,o.kind.ordinal(),o.age(),yaw,distance,o.kind==Kind.MOTH?1.1:0.35,0);
        p.displayClientMessage(Component.literal(o.kind.name+" · "+o.prompt()+" · "+o.left()+" 秒")
            .withStyle(o.left()<=4?ChatFormatting.GOLD:ChatFormatting.AQUA),true);
    }
    static int book(ServerPlayer p){
        if(!enabled || !complete(marks(p)) || !LimboTrial.eligible(p) || p.containerMenu!=p.inventoryMenu)
            return fail(p,"先集齐三件遗物，以生存模式关闭容器后再领。");
        var volume=Exchange.stack(BOOK.gear());
        var tag=volume.getOrCreateTag();
        tag.putString("title",LimboNotes.TITLE);tag.putString("author",LimboNotes.AUTHOR);
        tag.putInt("generation",2);tag.putBoolean("resolved",true);
        var pages=new ListTag();
        for(var page:chapters())pages.add(StringTag.valueOf(Component.Serializer.toJson(page)));
        tag.put("pages",pages);
        return Exchange.deliver(p,BOOK,"gear",key->complete(marks(p)),volume);
    }
    // Old books keep their original text. Reading the current edition never reissues an item.
    static int readPage(ServerPlayer p,int number){
        if(!enabled || !complete(marks(p)))return fail(p,"先记下三种异象，才能翻阅《同行簿》。");
        var pages=chapters();
        if(number<1 || number>pages.size())return fail(p,"这本书里没有这一页。");
        var nav=Component.literal("《同行簿》 "+number+"/"+pages.size());
        if(number>1)nav.append(action("上一页","limbo read "+(number-1)));
        if(number<pages.size())nav.append(action("下一页","limbo read "+(number+1)));
        p.sendSystemMessage(pages.get(number-1));
        p.sendSystemMessage(nav.append(action("合上","limbo")));
        return 1;
    }
    private static java.util.List<Component> chapters(){
        var pages=new java.util.ArrayList<Component>();
        for(Kind k:Kind.values()){
            String story=LimboNotes.entry(k);
            var page=Component.literal(k.name+"  ").append(LimboImages.icon(k.ordinal(),0))
                .append("\n\n"+story+"\n\n").append(LimboImages.icon(LimboImages.RELIC,k.ordinal()))
                .append(" "+k.relic+"\n"+k.power+"。");
            pages.add(page);
        }
        var last=Component.literal("点名人  ").append(LimboImages.icon(LimboImages.READER,0))
            .append("\n\n念到我，答了两声。第二声离我很近。\n\n记住前三页，照原序复写。集齐遗物并获胜后可试逆读。\n\n")
            .append(Component.literal("查看我的记录").withStyle(s->s.withColor(ChatFormatting.DARK_AQUA)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,"/mozu limbo"))));
        pages.add(last);
        if(hazards){
            pages.add(Component.literal(LimboNotes.KNOCK));
            pages.add(Component.literal(LimboNotes.FACE));
        }
        if(shore){
            var water=Component.literal("潮水退去以后\n\n核心仍危险。退潮首分钟，沿核心外的十字浅滩找两道身影。副手持普通书，站稳观察。\n\n")
                .append(action("查潮汐","limbo shore")).append("\n").append(action("观察合影","limbo echo"));
            var gifts=Component.literal("退潮时的合影\n\n北 · 灯下听铃，记得带灯。\n东 · 鹿后有人，伏、背、回身。\n西 · 回头照客，回头时举灯。\n\n合影可与遗物、防具配合。\n")
                .append(action("我的遗物","limbo relics"));
            pages.add(water);
            pages.add(gifts);
        }
        if(archive){
            var page=Component.literal("潮外遗址\n\n站台跟灯，钟廊听序，书库寻孤本。原地转身即可，无需跳跃。\n\n退潮另有两种奇遇。开放时抵达，进入后可从容作答。\n\n")
                .append(action("遗址图","limbo map")).append("\n").append(action("回看残章","limbo journal"));
            pages.add(page);
        }
        if(currents){
            var page=Component.literal("潮眼与泪晶\n\n外围潮眼逐潮移位。追猎时收容可得两晶，已有对应遗物也可等余潮采一晶。每潮仅收一次。\n\n止潮或终审补注各用一晶。原遗物不会消失。\n")
                .append(action("查潮眼","limbo shore"));
            pages.add(page);
        }
        pages.add(Component.literal(LimboNotes.LAST));
        return java.util.List.copyOf(pages);
    }
    private LimboField(){}
}
