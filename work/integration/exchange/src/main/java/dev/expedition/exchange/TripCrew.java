package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import static net.minecraft.commands.Commands.*;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.FieldKits.Mode;

/** Private, expiring rendezvous. No unsolicited invitations, remote requests or public inventory reports. */
public final class TripCrew {
    private TripCrew(){}
    private static final SupplyTeams teams=new SupplyTeams();
    private static final String JOIN="trip join ";
    static void reset(){teams.clear();}
    static long now(){return System.nanoTime()/1_000_000L;}
    private static void remove(PlayerEvent e){if(e.getEntity() instanceof ServerPlayer p)teams.leave(p.getUUID());}
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){remove(e);}
    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent e){remove(e);}
    @SubscribeEvent public static void travel(PlayerEvent.PlayerChangedDimensionEvent e){remove(e);}
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void death(LivingDeathEvent e){
        if(e.getEntity() instanceof ServerPlayer p)teams.leave(p.getUUID());
    }

    static boolean enabled(){return loaded.departure().enabled() && loaded.logistics().enabled();}
    static boolean eligible(ServerPlayer p){
        return p!=null && !(p instanceof FakePlayer) && !p.isSpectator() && p.isAlive() && !p.isRemoved()
            && p.server.getPlayerList().getPlayer(p.getUUID())==p;
    }
    static boolean near(ServerPlayer viewer,UUID leader,UUID id){
        var players=viewer.server.getPlayerList();
        var a=players.getPlayer(leader);
        var b=players.getPlayer(id);
        int range=loaded.logistics().range();
        return eligible(a) && eligible(b) && a.level()==b.level() && a.distanceToSqr(b)<=range*range;
    }
    static void register(LiteralArgumentBuilder<CommandSourceStack> root){
        root.then(literal("crew").executes(c->report(c.getSource().getPlayerOrException())));
        root.then(CrewDesk.commands(teams));
        root.then(literal("leave").executes(c->leave(c.getSource().getPlayerOrException())));
        root.then(literal("join").then(argument("code",StringArgumentType.word())
            .executes(c->join(c.getSource().getPlayerOrException(),StringArgumentType.getString(c,"code"),false))
            .then(literal("confirm").executes(c->join(c.getSource().getPlayerOrException(),
                StringArgumentType.getString(c,"code"),true)))));
    }
    static LiteralArgumentBuilder<CommandSourceStack> route(Mode m,boolean extended){
        return literal("crew").executes(c->start(c.getSource().getPlayerOrException(),m,extended,false))
            .then(literal("confirm").executes(c->start(c.getSource().getPlayerOrException(),m,extended,true)));
    }
    static String key(Mode m,boolean extended){return "trip "+m.key()+(extended?" long":"");}
    private static void explain(ServerPlayer p,Mode mode,boolean extended,String host,String cmd){
        var rules=loaded.logistics();
        p.sendSystemMessage(Component.literal(DepartureDesk.title(mode)+(extended?"长途":"短途")+" · "+host
            +" · 最多 "+rules.members()+" 人，队长周围 "+rules.range()+" 格，建队后 "+rules.minutes()+" 分钟内有效。"));
        p.sendSystemMessage(Component.literal("仅在队员查单时合计随身补给、相关材料与待查供气人数。队员能推算余缺，请只与信任的人组队。")
            .withStyle(ChatFormatting.YELLOW));
        if(CrewDesk.enabled())p.sendSystemMessage(Component.literal("小队约定仅限本队查阅。方向与分工自愿公开，新人加入会清空约定。"));
        p.sendSystemMessage(Component.literal("不自动取放。退出用 /mozu trip leave。")
            .append(action("同意并"+(cmd.startsWith(JOIN)?"加入":"建队"),cmd+" confirm")));
    }
    private static int start(ServerPlayer p,Mode mode,boolean extended,boolean confirm){
        if(!enabled() || !eligible(p))return fail(p,"协作未启用或当前无法建队");
        if(teams.current(p.getUUID(),now())!=null)return report(p);
        if(!confirm){
            explain(p,mode,extended,"邀请附近同伴",key(mode,extended)+" crew");
            return 1;
        }
        if(teams.create(p.getUUID(),mode,extended,now(),loaded.logistics())==null)return fail(p,"无法建队");
        return report(p);
    }
    private static int join(ServerPlayer p,String code,boolean confirm){
        if(!enabled() || !eligible(p) || !code.matches("[0-9a-f]{12}"))return fail(p,"当前无法加入");
        String denied="邀请码失效、距离过远、队伍已满或你已在队中";
        if(!confirm){
            var group=teams.preview(p.getUUID(),code,now(),loaded.logistics(),(a,b)->near(p,a,b));
            if(group==null)return fail(p,denied);
            var owner=p.server.getPlayerList().getPlayer(group.leader());
            explain(p,group.mode(),group.extended(),"队长 "+owner.getGameProfile().getName(),JOIN+code);
            return 1;
        }
        if(teams.join(p.getUUID(),code,now(),loaded.logistics(),(a,b)->near(p,a,b))==null)return fail(p,denied);
        return report(p);
    }
    private static int leave(ServerPlayer p){
        if(!teams.leave(p.getUUID()))return fail(p,"当前没有参与分料");
        p.sendSystemMessage(Component.literal("已停止共享。队长退出时整队解散。"));
        return 1;
    }
    private static int report(ServerPlayer p){
        if(!enabled() || !eligible(p))return fail(p,"当前无法查队伍");
        var g=teams.refresh(p.getUUID(),now(),(a,b)->near(p,a,b));
        if(g==null)return fail(p,"没有有效队伍。可在出发清单建队或输入 /mozu trip join 邀请码");
        var members=g.members().stream().map(p.server.getPlayerList()::getPlayer).toList();
        var names=new StringJoiner("、");
        for(var member:members)names.add(member.getGameProfile().getName());
        var header=Component.literal("共同备料 · "+names+" · 剩余 "+Math.max(0,(g.until()-now())/1000)+" 秒")
            .append(action("重算","trip crew")).append(action("退出","trip leave"));
        if(CrewDesk.enabled())header.append(CrewDesk.link());
        p.sendSystemMessage(header);
        if(g.leader().equals(p.getUUID())){
            p.sendSystemMessage(Component.literal("私发给同伴 · "+g.code()).append(Component.literal(" [复制加入指令]")
                .withStyle(s->s.withColor(ChatFormatting.AQUA)
                    .withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD,"/mozu "+JOIN+g.code())))));
        }
        return SupplyDesk.report(p,g.mode(),g.extended(),members,true);
    }
}
