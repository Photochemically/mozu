package dev.expedition.exchange;

import com.google.gson.JsonElement;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.logging.LogUtils;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.particles.ParticleTypes;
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
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.Exchange.fail;
import static dev.expedition.exchange.LimboRecord.*;
import static dev.expedition.exchange.LimboEncounter.*;

/** A single world encounter with personal projections. No mob scans, chunk tickets or portal hooks. */
public final class LimboTrial {
    private static volatile boolean enabled;
    private static LimboTrial active;
    private final LimboEncounter fight=new LimboEncounter(new Random());
    private final Map<UUID,Long> receipts=new HashMap<>();
    private final ServerBossEvent bar=new ServerBossEvent(Component.literal("边狱 · 校对者"),
        BossEvent.BossBarColor.PURPLE,BossEvent.BossBarOverlay.NOTCHED_6);

    static void configure(JsonElement data) {
        boolean ready=false;
        try {
            ready=LimboRecord.enabled(data);
        } catch(RuntimeException ex) {
            LogUtils.getLogger().error("Expedition Exchange disabled Limbo trial",ex);
        }
        enabled=ready;
        if(!ready){
            if(active!=null)for(var p:active.bar.getPlayers())say(p,"边狱事件已停用，本场结束。");
            clear();
        }
    }
    static void stop(){ enabled=false; clear(); }
    private static void clear(){
        if(active!=null)active.bar.removeAllPlayers();
        active=null;
    }
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        return literal("limbo").executes(c->info(c.getSource().getPlayerOrException()))
            .then(literal("join").then(literal("confirm").executes(c->join(c.getSource().getPlayerOrException()))))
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
    private static boolean member(ServerPlayer p){ return active!=null && active.fight.has(p.getUUID()); }
    private static boolean eligible(ServerPlayer p){
        return !(p instanceof FakePlayer) && p.isAlive() && !p.isRemoved() && !p.isPassenger()
            && p.gameMode.getGameModeForPlayer()==GameType.SURVIVAL
            && p.server.getPlayerList().getPlayer(p.getUUID())==p;
    }
    private static Pose pose(ServerPlayer p){
        return new Pose(p.getX(),p.getY(),p.getZ(),p.getXRot(),p.isShiftKeyDown(),p.onGround(),
            p.getDeltaMovement().horizontalDistanceSqr()>0.0025);
    }
    private static void say(ServerPlayer p,String s){ p.sendSystemMessage(Component.literal(s)); }
    private static int info(ServerPlayer p){
        if(!enabled)return fail(p,"边狱挑战未启用。");
        if(member(p)){
            p.sendSystemMessage(Component.literal("留在起点 8 格内，脚不离地。后半场按前三页顺序重演。")
                .append(action("放弃，不退还","limbo leave")));
            return 1;
        }
        switch(status(p)){
            case INVALID -> { return fail(p,"记录异常，已暂停挑战和领奖。"); }
            case CLAIMED -> say(p,"校对者已退场。你已领取过这份奖励。");
            case WON -> p.sendSystemMessage(Component.literal("校对完成。任选一份，每人限领一次。")
                .append(action("精密构件 ×3","limbo claim mechanisms")).append(action("泰瑞恩钢锭 ×2","limbo claim steel")));
            case RESTING -> say(p,"下一次挑战还需 "+((Exchange.ledger(p).getLong(KEY)-clock(p)+19)/20)+" 秒游戏时间。");
            case OPEN -> {
                say(p,"边狱 · 校对者｜全服同场，各自在脚下安全地面应对，不传送。前 3 页记住动作，后 3 页依次重演。");
                say(p,"每页准备 4 秒，判定 2 秒。站稳，做对至少 5 页。前半同页两人答对可留下提示。胜者任选精密构件 ×3 或泰瑞恩钢锭 ×2，仅一次。");
                say(p,"确认立即消耗主手 1 颗 "+ticket().getHoverName().getString()+"，限 8 格内。失败、离开、掉线或停服不退，冷却一个游戏日。");
                if(active!=null && active.fight.lobby()==0)say(p,"本场已封册，请稍后再试。");
                else if(limbo(p))p.sendSystemMessage(Component.literal("仅限生存模式，普通逃生无需参加。")
                    .append(action("确认消耗并参加","limbo join confirm")));
            }
        }
        return 1;
    }
    private static ItemStack ticket(){ return Exchange.stack(new Catalog.Bundle(TICKET,1)); }
    private static int join(ServerPlayer p){
        if(!enabled || !limbo(p) || !eligible(p) || !p.onGround() || p.containerMenu!=p.inventoryMenu)
            return fail(p,"请在边狱以生存模式站稳并关闭容器。");
        if(status(p)!=State.OPEN || member(p))return info(p);
        ItemStack cost=ticket(), hand=p.getMainHandItem();
        if(cost.isEmpty() || Exchange.stack(PRIZE.gear()).isEmpty() || Exchange.stack(PRIZE.materials()).isEmpty())
            return fail(p,"材料或奖励不存在，挑战未开启。");
        if(!ItemStack.isSameItemSameTags(hand,cost))return fail(p,"请主手拿一颗无附加数据的 "+cost.getHoverName().getString()+"。");
        var current=active==null?new LimboTrial():active;
        if(!current.fight.join(p.getUUID(),pose(p)))return fail(p,"本场已封册或已满，未扣材料。");
        var tag=Exchange.ledger(p);
        long receipt=begin(tag,clock(p));
        if(receipt==0){ current.fight.remove(p.getUUID()); return fail(p,"未登记，未扣材料。"); }
        current.receipts.put(p.getUUID(),receipt);
        p.getPersistentData().put(Player.PERSISTED_NBT_TAG,tag);
        hand.shrink(1);
        p.getInventory().setChanged();
        p.inventoryMenu.broadcastChanges();
        active=current;
        current.bar.addPlayer(p);
        return info(p);
    }
    private static int claim(ServerPlayer p,String choice){
        if(!enabled || !eligible(p) || status(p)!=State.WON || p.containerMenu!=p.inventoryMenu)
            return fail(p,"请先完成挑战，以生存模式关闭容器后领取。");
        return Exchange.deliver(p,PRIZE,choice,key->status(p)==State.WON);
    }
    private static int leave(ServerPlayer p){
        if(active==null || !active.fight.remove(p.getUUID()))return 0;
        active.receipts.remove(p.getUUID());
        active.bar.removePlayer(p);
        if(active.fight.empty())clear();
        say(p,"已退出校对，本次挑战结束。");
        return 1;
    }
    @SubscribeEvent public static void change(PlayerEvent.PlayerChangedDimensionEvent e){
        if(e.getEntity() instanceof ServerPlayer p && enabled){
            leave(p);
            if(limbo(p) && eligible(p) && status(p)==State.OPEN)
                p.sendSystemMessage(Component.literal("边狱深处，有人在翻页。逃生无需参战。").append(action("查看规则","limbo")));
        }
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){
        if(e.getEntity() instanceof ServerPlayer p)leave(p);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void death(LivingDeathEvent e){
        if(e.getEntity() instanceof ServerPlayer p)leave(p);
    }
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent e){
        if(active!=null && e.phase==TickEvent.Phase.END && e.getServer().getTickCount()%5==0)
            active.advance(e.getServer().getPlayerList());
    }
    private void advance(net.minecraft.server.players.PlayerList online){
        var samples=new HashMap<UUID,Pose>();
        for(var id:fight.players()){
            ServerPlayer p=online.getPlayer(id);
            if(p!=null && eligible(p) && limbo(p))samples.put(id,pose(p));
        }
        var cue=fight.cue();
        int lobby=fight.lobby();
        var results=fight.step(samples);
        if(cue!=null && !cue.holding() && cue.remaining()==TELL)
            bar.setName(Component.literal("校对者 · 第 "+cue.round()+" 页 · "+(cue.echo()?"复写":"初读")));
        for(var entry:results.entrySet()){
            UUID id=entry.getKey();
            ServerPlayer p=online.getPlayer(id);
            if(!fight.has(id))bar.getPlayers().stream().filter(v->v.getUUID().equals(id)).findFirst().ifPresent(bar::removePlayer);
            if(p==null)continue;
            switch(entry.getValue()){
                case WAIT -> p.displayClientMessage(Component.literal("封册倒计时 "+((lobby+3)/4)+" 秒 · 已登记 "+samples.size()+" 人"),true);
                case TELL, HOLD -> signal(p,cue,fight.mistakes(id),fight.helped(cue));
                case PASSED -> say(p,"第 "+cue.round()+" 页吻合。");
                case MISSED -> say(p,"有一处错字。再错一次便出局。");
                case WON -> {
                    if(win(Exchange.ledger(p),receipts.getOrDefault(id,0L)))info(p);
                    else fail(p,"校对记录异常，暂停发奖。");
                }
                case LOST -> say(p,"第二处错字。你被从书页上抹去了。");
                case OUT -> say(p,"离开校对范围，本次挑战结束。");
            }
        }
        // A page breaks once even when multiple readers pass. One bad page is forgivable.
        bar.setProgress(fight.empty()?0f:1f-fight.broken()/6f);
        if(fight.empty())clear();
    }
    private static void signal(ServerPlayer p,Cue cue,int errors,boolean clue){
        String name=switch(cue.rule()){
            case WATCH -> "望眼 · 站直仰视天空";
            case HIDE -> "背影 · 潜行低头看脚";
            case STILL -> "无足客 · 站直平视不动";
        };
        String prompt=cue.echo()?"复写第 "+(cue.round()-3)+" 页的动作":name;
        if(clue)prompt+=" · 合注 "+name.substring(0,name.indexOf(' '));
        if(!cue.echo() && !cue.holding() && cue.remaining()==TELL)
            say(p,"第 "+cue.round()+" 页 · "+name);
        String line=cue.round()+"/6 "+prompt+" ｜ "+(cue.holding()?"保持 ":"准备 ")+((cue.remaining()+3)/4)+" 秒"+(errors>0?" · 不可再错":"");
        p.displayClientMessage(Component.literal(line).withStyle(cue.holding()?ChatFormatting.GOLD:ChatFormatting.AQUA),true);
        if(cue.remaining()%2!=0)return;
        // Viewer-only projections. Text alone carries the entire rule, even on minimal particles.
        var particle=cue.echo()?ParticleTypes.REVERSE_PORTAL:switch(cue.rule()){
            case WATCH -> ParticleTypes.END_ROD;
            case HIDE -> ParticleTypes.SOUL_FIRE_FLAME;
            case STILL -> ParticleTypes.ENCHANT;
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
