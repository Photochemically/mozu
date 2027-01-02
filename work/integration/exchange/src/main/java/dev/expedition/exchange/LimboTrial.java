package dev.expedition.exchange;

import com.google.gson.JsonElement;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.logging.LogUtils;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.stats.Stats;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import static net.minecraft.commands.Commands.literal;
import static net.minecraft.commands.Commands.argument;
import static com.mojang.brigadier.arguments.StringArgumentType.word;
import static com.mojang.brigadier.arguments.StringArgumentType.getString;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.Exchange.fail;
import static dev.expedition.exchange.LimboRecord.*;
import static dev.expedition.exchange.LimboEncounter.*;

/** A single world encounter with personal projections. No mob scans, chunk tickets or portal hooks. */
public final class LimboTrial {
    private static volatile boolean enabled;
    private static LimboTrial active;
    private final LimboEncounter fight;
    private int frame;
    private final LimboScene scene=new LimboScene();
    private boolean pressure=LimboField.hazards(),linked=LimboField.shore(),phased=LimboField.archive();
    private LimboTrial(boolean reverse){fight=new LimboEncounter(new Random(),reverse);}
    private final Map<UUID,LimboInk> ink=new HashMap<>();
    private boolean verdict=LimboField.currents();
    private final Map<UUID,Long> receipts=new HashMap<>();
    private final Map<UUID,Integer> teleportsAtJoin=new HashMap<>();
    private static final ResourceLocation MONOLITH=ResourceLocation.parse("dimdoors:times_teleported_by_monolith");
    // Read only at entry and on OUT. Never register a missing custom stat or rewrite its value.
    private static int teleports(ServerPlayer p){
        var stat=BuiltInRegistries.CUSTOM_STAT.getOptional(MONOLITH);
        return stat.isPresent()?p.getStats().getValue(Stats.CUSTOM,stat.get()):-1;
    }
    private final ServerBossEvent bar=new ServerBossEvent(Component.literal("边狱 · 点名人"),
        BossEvent.BossBarColor.PURPLE,BossEvent.BossBarOverlay.NOTCHED_6);

    static void configure(JsonElement data) {
        boolean ready=false;
        try {
            ready=LimboRecord.enabled(data);
        } catch(RuntimeException ex) {
            LogUtils.getLogger().error("Expedition Exchange disabled Limbo trial",ex);
        }
        enabled=ready;
        LimboField.configure(ready?data.getAsJsonObject().get("schema").getAsInt():0);
        // A data reload cannot turn a pre-existing paid session into a damage trial.
        if(active!=null && active.verdict && !LimboField.currents()){
            active.verdict=false;
            active.ink.clear();
            active.scene.legacy();
        }
        if(active!=null && active.phased && !LimboField.archive()){
            active.phased=false;active.scene.classic();
            active.bar.setColor(BossEvent.BossBarColor.PURPLE);
        }
        if(active!=null && !LimboField.shore())active.linked=false;
        if(active!=null && !LimboField.hazards()){
            active.pressure=false;
            for(var id:active.fight.players()){active.scene.remove(id);LimboImages.hide(id);}
        }
        if(!ready || active!=null && active.fight.reverse && !LimboField.active()){
            if(active!=null)for(var p:active.bar.getPlayers())say(p,"边狱事件已停用，本场结束。");
            clear();
        }
    }
    static void stop(){ enabled=false; clear();LimboField.configure(0);LimboImages.clear(); }
    private static void clear(){
        if(active!=null){
            for(var id:active.fight.players())LimboImages.hide(id);
            active.bar.removeAllPlayers();
        }
        active=null;
    }
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        return literal("limbo").executes(c->info(c.getSource().getPlayerOrException()))
            .then(literal("join").then(literal("confirm").executes(c->join(c.getSource().getPlayerOrException()))))
            .then(literal("assist").executes(c->assist(c.getSource().getPlayerOrException())))
            .then(literal("rules").executes(c->info(c.getSource().getPlayerOrException(),true)))
            .then(literal("map").executes(c->LimboField.map(c.getSource().getPlayerOrException())))
            .then(literal("journal").executes(c->LimboExcursion.journal(c.getSource().getPlayerOrException())))
            .then(literal("explore").executes(c->LimboField.explore(c.getSource().getPlayerOrException())))
            .then(literal("ink")
                .then(literal("confirm").then(argument("ticket",word()).executes(c->
                    ink(c.getSource().getPlayerOrException(),getString(c,"ticket"),true))))
                .then(literal("cancel").then(argument("ticket",word()).executes(c->
                    ink(c.getSource().getPlayerOrException(),getString(c,"ticket"),false)))))
            .then(literal("sift").executes(c->LimboField.sift(c.getSource().getPlayerOrException())))
            .then(literal("still").then(literal("confirm").then(argument("ticket",word()).executes(c->
                LimboField.still(c.getSource().getPlayerOrException(),getString(c,"ticket"))))))
            .then(literal("shore").executes(c->LimboField.route(c.getSource().getPlayerOrException())))
            .then(literal("echo").executes(c->LimboField.echo(c.getSource().getPlayerOrException())))
            .then(literal("relics").executes(c->LimboField.relics(c.getSource().getPlayerOrException())))
            .then(literal("survey").executes(c->LimboField.begin(c.getSource().getPlayerOrException())))
            .then(literal("read").executes(c->LimboField.readPage(c.getSource().getPlayerOrException(),1))
                .then(argument("page",com.mojang.brigadier.arguments.IntegerArgumentType.integer(1,32)).executes(c->
                    LimboField.readPage(c.getSource().getPlayerOrException(),com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c,"page")))))
            .then(literal("book").executes(c->LimboField.book(c.getSource().getPlayerOrException())))
            .then(literal("reverse").executes(c->reverse(c.getSource().getPlayerOrException())))
            .then(literal("leave").executes(c->leave(c.getSource().getPlayerOrException())))
            .then(literal("claim")
                .then(literal("mechanisms").executes(c->claim(c.getSource().getPlayerOrException(),"gear")))
                .then(literal("steel").executes(c->claim(c.getSource().getPlayerOrException(),"materials"))));
    }
    private static boolean limbo(ServerPlayer p){
        return p.level().dimension().location().toString().equals("dimdoors:limbo");
    }
    private static long clock(ServerPlayer p){ return p.server.overworld().getGameTime(); }
    private static State status(ServerPlayer p){ return state(Exchange.ledger(p),clock(p)); }
    static boolean pastVictory(ServerPlayer p){
        if(!enabled)return false;
        var previous=status(p);
        return previous==State.WON || previous==State.CLAIMED;
    }
    static boolean prizePending(ServerPlayer p){return enabled && status(p)==State.WON;}
    static boolean member(ServerPlayer p){ return active!=null && active.fight.has(p.getUUID()); }
    /** Used by the optional DD goal, server-side only. Keep its existing selection predicate. */
    public static Predicate<LivingEntity> gazeTargets(Predicate<LivingEntity> original){
        return original.and(entity->!guardedFromGaze(entity));
    }
    public static boolean guardedFromGaze(LivingEntity entity){
        if(!(entity instanceof ServerPlayer p) || !enabled || active==null || !active.verdict)return false;
        return active.fight.sheltered(p.getUUID(),p.getX(),p.getY(),p.getZ())
            && p.level().dimension().equals(LimboField.DIM) && !p.isSleeping() && eligible(p);
    }
    static boolean eligible(ServerPlayer p){
        return !(p instanceof FakePlayer) && p.isAlive() && !p.isRemoved() && !p.isPassenger()
            && p.gameMode.getGameModeForPlayer()==GameType.SURVIVAL
            && p.server.getPlayerList().getPlayer(p.getUUID())==p;
    }
    private static Pose pose(ServerPlayer p){
        return new Pose(p.getX(),p.getY(),p.getZ(),p.getXRot(),p.isShiftKeyDown(),p.onGround(),
            p.getDeltaMovement().horizontalDistanceSqr()>0.0025);
    }
    private static void say(ServerPlayer p,String s){ p.sendSystemMessage(Component.literal(s)); }
    private static int ink(ServerPlayer p,String token,boolean request){
        if(!member(p) || !active.verdict || !limbo(p) || !eligible(p) || p.containerMenu!=p.inventoryMenu)
            return fail(p,"请先加入启用潮眼的校对。");
        var note=active.ink.get(p.getUUID());
        if(request && !LimboReserve.canSpend(Exchange.ledger(p),clock(p)))return fail(p,"没有可用泪晶。");
        if(note==null || !note.request(token,active.fight.cue(),request))return fail(p,"按钮过期或已终审，预约未变。");
        if(request)p.sendSystemMessage(Component.literal("终审首张缺注时才用 1 晶。第五页开始前可以取消。")
            .append(action("取消补注","limbo ink cancel "+note.ticket)));
        else say(p,"已取消补注，没有消耗泪晶。");
        return 1;
    }
    private void offerInk(ServerPlayer p){
        var note=ink.get(p.getUUID());
        if(!verdict || note==null || fight.cue()!=null && fight.cue().round()>=5)return;
        if(note.queued())p.sendSystemMessage(Component.literal("已预约终审补注。").append(action("取消补注","limbo ink cancel "+note.ticket)));
        else if(LimboReserve.canSpend(Exchange.ledger(p),clock(p)))
            p.sendSystemMessage(Component.literal(LimboCurrent.balance(p)+" · 只补终审首张缺注，有免费提示不扣。")
                .append(action("预约补注 1 晶","limbo ink confirm "+note.ticket)));
    }
    private boolean annotation(ServerPlayer p,Cue cue){
        if(cue==null || !cue.echo())return false;
        boolean free=fight.annotated(p.getUUID(),cue);
        var note=ink.get(p.getUUID());
        if(!verdict || note==null || cue.round()<5)return free;
        boolean wasQueued=note.queued();
        var use=note.resolve(cue,free,()->LimboCurrent.pay(p,clock(p)));
        if(use==LimboInk.Use.BOUGHT)
            say(p,"补注第 "+cue.round()+" 页 · "+shortName(cue.rule())+" · "+LimboCurrent.balance(p)+"（−1）");
        if(use==LimboInk.Use.UNAVAILABLE)say(p,"泪晶不可用，本场继续，不扣费。");
        if(use==LimboInk.Use.FREE && wasQueued && !note.queued())say(p,"终审已有免费提示，未消耗泪晶。");
        return free || use==LimboInk.Use.BOUGHT || use==LimboInk.Use.VISIBLE;
    }
    private static void offerPrize(ServerPlayer p,boolean details){
        var line=Component.literal("首胜任选一份")
            .append(action("精密构件 ×3","limbo claim mechanisms")).append(action("泰瑞恩钢锭 ×2","limbo claim steel"));
        if(details)line.append(action("详情","limbo"));
        p.sendSystemMessage(line);
    }
    private static int info(ServerPlayer p){return info(p,false);}
    private static int info(ServerPlayer p,boolean rules){
        if(!enabled)return fail(p,"边狱挑战未启用。");
        if(member(p)){
            if(active.fight.size()>1)say(p,active.fight.roster(p.getUUID()));
            active.offerInk(p);
            if(active.verdict && active.fight.lobby()>0)
                say(p,active.fight.reverse?"逆读倒计时仍有巨碑怪，封册后起点八格内受保护。":"起点八格内暂避巨碑怪，离场后恢复。");
            if(active.fight.helper(p.getUUID())){
                p.sendSystemMessage(Component.literal("陪读 · 可合注和反击，留在原地 8 格内。本次无另奖。")
                    .append(action("结束陪读","limbo leave")));
                return 1;
            }
            p.sendSystemMessage(Component.literal(active.fight.reverse?"逆读 · 站稳，按 3、2、1 复写，不可失误。":"留在起点 8 格内，脚不离地。后半场按前三页顺序重演。")
                .append(action(active.fight.reverse?"结束逆读":"放弃，不退还","limbo leave")));
            return 1;
        }
        if(!rules)LimboField.info(p);
        boolean compact=LimboField.shore() && !rules;
        if(compact && status(p)==State.OPEN){
            if(active!=null && !active.fight.reverse && active.fight.lobby()>0 && limbo(p))
                p.sendSystemMessage(Component.literal("初读招募还剩 "+((active.fight.lobby()+3)/4)+" 秒").append(action("查看报名费用","limbo rules")));
            return 1;
        }
        if(limbo(p) && active!=null && active.linked && active.fight.acceptingHelp()
                && (status(p)==State.WON || status(p)==State.CLAIMED))
            p.sendSystemMessage(Component.literal("初读招募中 · 免费助阵，不另发奖。").append(action("陪读","limbo assist")));
        if(!compact && LimboField.archive())say(p,"点名、折页、终审各两页。第四页读镜影或事先收齐三处遗址，第六页可原地潜行守印。守印不替代答题。");
        if(!compact && LimboField.shore())say(p,"第 2 页正面，第 4 页左侧，第 6 页右侧，逆读左右对换。反击可替一人挡下本次落笔。");
        if(!compact && LimboField.hazards())say(p,"偶数页开始时红眼落笔，正对挥主手、持续举盾或移开两格。命中可能受伤，不算错页。");
        if((status(p)==State.WON || status(p)==State.CLAIMED) && LimboSurvey.complete(LimboField.marks(p))){
            var challenge=Component.literal("逆读 · 倒计时先避开巨碑怪，倒序全对留金印。免费，无重复奖励。");
            if(limbo(p) && (active==null || active.fight.reverse && active.fight.lobby()>0))challenge.append(action("挑战逆读","limbo reverse"));
            p.sendSystemMessage(challenge);
        }
        switch(status(p)){
            case INVALID -> { return fail(p,"记录异常，已暂停挑战和领奖。"); }
            case CLAIMED -> say(p,"初读已完成。你已领取过这份奖励。");
            case WON -> offerPrize(p,false);
            case RESTING -> say(p,"下一次挑战还需 "+((Exchange.ledger(p).getLong(KEY)-clock(p)+19)/20)+" 秒游戏时间。");
            case OPEN -> {
                say(p,"边狱 · 点名人｜全服同场，请选择安全地面，校对本身不传送。前 3 页记住动作，后 3 页依次重演。");
                say(p,"每页准备 4 秒，判定 2 秒。站稳，做对至少 5 页。前半同页两人答对可留下提示。胜者任选精密构件 ×3 或泰瑞恩钢锭 ×2，仅一次。");
                say(p,"确认立即消耗主手 1 颗 "+ticket().getHoverName().getString()+"，限 8 格内。失败、离开、掉线或停服不退，冷却一个游戏日。");
                if(active!=null && (active.fight.reverse || active.fight.lobby()==0))say(p,"本场已封册，请稍后再试。");
                else if(limbo(p))p.sendSystemMessage(Component.literal("仅限生存模式，普通逃生无需参加。")
                    .append(action("确认消耗并参加","limbo join confirm")));
            }
        }
        return 1;
    }
    private static ItemStack ticket(){ return Exchange.stack(new Catalog.Bundle(TICKET,1)); }
    private static int assist(ServerPlayer p){
        if(!enabled || !LimboField.shore() || active==null || !active.linked || !limbo(p) || !eligible(p)
                || p.isSleeping() || p.containerMenu!=p.inventoryMenu || LimboField.occupied(p) || member(p)
                || !active.fight.assist(p.getUUID(),pose(p),status(p)))
            return fail(p,"陪读需已完成初读。请在有人报名后的 12 秒内站稳加入，最多 3 名陪读。");
        register(p,active);
        return info(p);
    }
    private static int reverse(ServerPlayer p){
        if(!enabled || !limbo(p) || !eligible(p) || p.isSleeping() || !p.onGround() || p.containerMenu!=p.inventoryMenu
                || !(status(p)==State.WON || status(p)==State.CLAIMED)
                || !LimboSurvey.complete(LimboField.marks(p)))
            return fail(p,"请先收录三异并赢得初读，再以生存模式在边狱站稳。");
        if(member(p) || LimboField.occupied(p))return fail(p,"请先结束当前事件。");
        var current=active==null?new LimboTrial(true):active;
        if(!current.fight.reverse || !current.fight.join(p.getUUID(),pose(p)))
            return fail(p,"当前场次无法加入逆读。");
        register(p,current);
        return info(p);
    }
    private static void register(ServerPlayer p,LimboTrial current){
        LimboField.pause(p);
        current.teleportsAtJoin.put(p.getUUID(),teleports(p));
        if(current.verdict)current.ink.put(p.getUUID(),new LimboInk());
        if(current.phased)current.scene.enroll(p.getUUID(),LimboArchive.read(Exchange.ledger(p)));
        current.fight.attune(p.getUUID(),LimboField.marks(p));
        if(!current.fight.reverse && !current.fight.helper(p.getUUID()) && EchoStory.trip(p)!=null
                && EchoStory.stage(p)==EchoThread.Chapter.REPLIED)
            EchoStory.say(p,"「白门外答过的那一位，往前站。」");
        active=current;
        current.bar.addPlayer(p);
    }
    private static int join(ServerPlayer p){
        if(!enabled || !limbo(p) || !eligible(p) || p.isSleeping() || !p.onGround() || p.containerMenu!=p.inventoryMenu)
            return fail(p,"请在边狱以生存模式站稳并关闭容器。");
        if(status(p)!=State.OPEN || member(p))return info(p);
        if(LimboField.occupied(p) || active!=null && active.fight.reverse)
            return fail(p,"请先结束观察或等待逆读结束。未扣材料。");
        ItemStack cost=ticket(), hand=p.getMainHandItem();
        if(cost.isEmpty() || Exchange.stack(PRIZE.gear()).isEmpty() || Exchange.stack(PRIZE.materials()).isEmpty())
            return fail(p,"材料或奖励不存在，挑战未开启。");
        if(!ItemStack.isSameItemSameTags(hand,cost))return fail(p,"请主手拿一颗无附加数据的 "+cost.getHoverName().getString()+"。");
        var current=active==null?new LimboTrial(false):active;
        if(!current.fight.join(p.getUUID(),pose(p)))return fail(p,"本场已封册或已满，未扣材料。");
        var tag=Exchange.ledger(p);
        long receipt=begin(tag,clock(p));
        if(receipt==0){ current.fight.remove(p.getUUID()); return fail(p,"未登记，未扣材料。"); }
        current.receipts.put(p.getUUID(),receipt);
        p.getPersistentData().put(Player.PERSISTED_NBT_TAG,tag);
        hand.shrink(1);
        p.getInventory().setChanged();
        p.inventoryMenu.broadcastChanges();
        register(p,current);
        return info(p);
    }
    private static int claim(ServerPlayer p,String choice){
        if(!enabled)return fail(p,"边狱挑战未启用。");
        String problem=claimProblem(status(p),eligible(p),p.containerMenu==p.inventoryMenu);
        if(problem!=null)return fail(p,problem);
        return Exchange.deliver(p,PRIZE,choice,key->status(p)==State.WON);
    }
    private static int leave(ServerPlayer p){
        if(active==null || !active.fight.remove(p.getUUID()))return LimboField.cancel(p);
        LimboImages.hide(p.getUUID());
        if(active.fight.lobby()==0)LimboField.afterFight(p);
        active.scene.remove(p.getUUID());
        active.ink.remove(p.getUUID());
        active.receipts.remove(p.getUUID());
        active.teleportsAtJoin.remove(p.getUUID());
        active.bar.removePlayer(p);
        if(active.fight.onlyHelpers()){
            for(var other:java.util.List.copyOf(active.bar.getPlayers())){
                if(active.fight.lobby()==0)LimboField.afterFight(other);
                say(other,"挑战者已离场，陪读结束。");
            }
            clear();
        }else if(active.fight.empty())clear();
        say(p,"已退出校对，本次挑战结束。");
        return 1;
    }
    @SubscribeEvent public static void change(PlayerEvent.PlayerChangedDimensionEvent e){
        if(e.getEntity() instanceof ServerPlayer p && enabled){
            if(member(p))leave(p);
            LimboField.remove(p.getUUID());
            LimboField.entered(p);
            if(!LimboField.active() && limbo(p) && eligible(p) && status(p)==State.OPEN)
                p.sendSystemMessage(Component.literal("边狱深处，有人在翻页。逃生无需参战。").append(action("查看规则","limbo")));
        }
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){
        if(e.getEntity() instanceof ServerPlayer p){ if(member(p))leave(p);LimboField.remove(p.getUUID()); }
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void death(LivingDeathEvent e){
        if(e.getEntity() instanceof ServerPlayer p){ if(member(p))leave(p);LimboField.remove(p.getUUID()); }
    }
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent e){
        if(!enabled || e.phase!=TickEvent.Phase.END)return;
        if(active!=null && active.pressure)active.scene.input(e.getServer().getPlayerList());
        if(e.getServer().getTickCount()%5!=0)return;
        LimboImages.sample();
        if(active!=null)active.advance(e.getServer().getPlayerList());
        LimboField.tick(e.getServer());
    }
    private void advance(net.minecraft.server.players.PlayerList online){
        var samples=new HashMap<UUID,Pose>();
        for(var id:fight.players()){
            ServerPlayer p=online.getPlayer(id);
            if(p!=null && eligible(p) && limbo(p) && !p.isSleeping())samples.put(id,pose(p));
        }
        var cue=fight.cue();
        int lobby=fight.lobby();
        var grace=new java.util.HashSet<UUID>();
        if(cue!=null && cue.holding() && cue.remaining()==1)
            for(var id:samples.keySet())if(fight.grace(id))grace.add(id);
        var results=fight.step(samples);
        frame++;
        if(cue!=null && !cue.holding() && cue.remaining()==TELL){
            String phase=cue.echo()?"复写第 "+fight.source(cue)+" 页":"初读";
            if(linked && !cue.echo())phase=shortName(cue.rule());
            String title=fight.reverse?"逆读":"点名人";
            if(phased){
                var act=LimboActs.phase(cue.round());
                title+=" · "+act.title;
                bar.setColor(switch(act){
                    case FIRST -> BossEvent.BossBarColor.BLUE;
                    case FOLD -> BossEvent.BossBarColor.PURPLE;
                    case SEAL -> BossEvent.BossBarColor.RED;
                });
            }
            bar.setName(Component.literal(title+" · 第 "+cue.round()+" 页 · "
                +phase+(linked && fight.size()>1?" · "+fight.size()+" 人":"")));
        }
        for(var entry:results.entrySet()){
            UUID id=entry.getKey();
            ServerPlayer p=online.getPlayer(id);
            Integer baseline=fight.has(id)?null:teleportsAtJoin.remove(id);
            if(!fight.has(id)){scene.remove(id);ink.remove(id);LimboImages.hide(id);}
            if(!fight.has(id))bar.getPlayers().stream().filter(v->v.getUUID().equals(id)).findFirst().ifPresent(bar::removePlayer);
            if(!fight.has(id) && entry.getValue()!=Result.WON)receipts.remove(id);
            if(p==null)continue;
            if(!fight.has(id) && cue!=null)LimboField.afterFight(p);
            boolean clue=fight.has(id) && annotation(p,cue);
            if(verdict && !fight.has(id))LimboFinale.close(p,entry.getValue(),fight.reverse);
            if(fight.has(id) && LimboField.active()){
                int form=cue!=null && cue.echo()?LimboImages.ECHO:LimboImages.READER;
                if(fight.reverse)form=LimboImages.SEAL;
                if(pressure){
                    if(scene.show(p,samples.get(id),fight.origin(id),cue,form,frame,
                            cue==null?"":prompt(cue,clue,fight.source(cue)),linked,fight.reverse))continue;
                }else LimboImages.showCue(p,form,frame,p.getYRot(),LimboRole.range(cue!=null && cue.holding()),LimboRole.FOOT,0);
            }
            if(grace.contains(id) && fight.has(id) && !fight.grace(id))
                say(p,"铜铃舌补上了一拍，本场不再生效。");
            switch(entry.getValue()){
                case WAIT -> p.displayClientMessage(Component.literal("封册 "+((lobby+3)/4)+" 秒 · "+fight.roster(id)),true);
                case TELL, HOLD -> signal(p,cue,fight.mistakes(id),clue,fight.source(cue));
                case PASSED -> {
                    if(linked)p.displayClientMessage(Component.literal("第 "+cue.round()+" 页吻合"+(fight.sharedNote(cue)?" · 已合注":"")).withStyle(ChatFormatting.GREEN),true);
                    else say(p,"第 "+cue.round()+" 页吻合。");
                }
                case MISSED -> say(p,"你的名字淡了一笔。再错一次便出局。");
                case WON -> {
                    if(fight.reverse){LimboField.seal(p);say(p,"逆读完成。合上书，才听见里面有人翻到第七页。");break;}
                    if(win(Exchange.ledger(p),receipts.getOrDefault(id,0L))){
                        WorldEvents.victory(p.server,WorldChapter.Mark.NAME);
                        say(p,"点名完毕。散了好一会儿，还有人替你答到。");
                        EchoStory.won(p);
                        offerPrize(p,true);
                    }
                    else fail(p,"校对记录异常，暂停发奖。");
                }
                case ASSISTED -> say(p,"陪读完毕。原有奖励和首胜记录未变。");
                case DISMISSED -> say(p,"挑战者已离场，陪读结束。");
                case LOST -> say(p,fight.reverse?"逆读中断，金印隐去。":"第二处错字。点到你时，纸上只剩一道白印。");
                case OUT -> say(p,departure(baseline==null?-1:baseline,teleports(p)));
            }
        }
        scene.finish(online,cue,linked,fight);
        // A page breaks once even when multiple readers pass. One bad page is forgivable.
        bar.setProgress(fight.empty()?0f:1f-fight.broken()/6f);
        if(fight.empty())clear();
    }
    private static String shortName(Rule rule){
        return switch(rule){
            case WATCH -> "仰面 · 站直仰视";
            case HIDE -> "藏脸 · 潜行低头";
            case STILL -> "立定 · 站直平视不动";
        };
    }
    private static String prompt(Cue cue,boolean clue,int source){
        String name=shortName(cue.rule());
        String prompt=cue.echo()?"复写第 "+source+" 页的动作":name;
        if(clue)prompt+=" · 注 "+name.substring(0,name.indexOf(' '));
        return prompt;
    }
    private void signal(ServerPlayer p,Cue cue,int errors,boolean clue,int source){
        String prompt=prompt(cue,clue,source);
        if(!LimboField.shore() && !cue.echo() && !cue.holding() && cue.remaining()==TELL)
            say(p,"第 "+cue.round()+" 页 · "+prompt);
        String line=scene.feedback(p.getUUID(),cue)+cue.round()+"/6 "+prompt+" ｜ "+(cue.holding()?"保持 ":"准备 ")+((cue.remaining()+3)/4)+" 秒"+(errors>0?" · 不可再错":"");
        if(verdict)line+=LimboFinale.clock(cue);
        p.displayClientMessage(Component.literal(line).withStyle(cue.holding()?ChatFormatting.GOLD:ChatFormatting.AQUA),true);
        if(cue.remaining()%2!=0)return;
        // Viewer-only projections. Text alone carries the entire rule, even on minimal particles.
        var particle=cue.echo()?ParticleTypes.ASH:switch(cue.rule()){
            case WATCH -> ParticleTypes.WHITE_ASH;
            case HIDE -> ParticleTypes.SMOKE;
            case STILL -> ParticleTypes.CRIMSON_SPORE;
        };
        double height=cue.echo()?1.45:switch(cue.rule()){ case WATCH->3.0; case HIDE->0.3; case STILL->1.4; };
        double yaw=Math.toRadians(p.getYRot());
        // A single watching eye, two footprints or a suspended row of three lights.
        int span=cue.echo() || cue.rule()==Rule.HIDE ? 1 : cue.rule()==Rule.WATCH ? 0 : 2;
        for(int side=-span;side<=span;side+=2){
            double dx=side*0.32, z=cue.echo()?1.8:1.3;
            p.serverLevel().sendParticles(p,particle,false,p.getX()+dx*Math.cos(yaw)-z*Math.sin(yaw),
                p.getY()+height,p.getZ()+dx*Math.sin(yaw)+z*Math.cos(yaw),3,0.07,0.06,0.07,0.005);
        }
    }
}
