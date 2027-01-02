package dev.expedition.exchange;

import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.WorldChapter.Mark;

/** No bag, container, job, party, claim or route scan on the adventure home. */
final class AdventureDesk {
    private static final String EXTENDED="expedition_assist";
    static boolean opted(CompoundTag tag){
        return tag!=null && tag.contains(EXTENDED,Tag.TAG_BYTE) && tag.getByte(EXTENDED)==1;
    }
    static boolean assists(ServerPlayer p){return opted(ledger(p));}
    static boolean choose(CompoundTag tag,boolean on){
        if(tag==null || tag.contains(EXTENDED) && (!tag.contains(EXTENDED,Tag.TAG_BYTE)
                || tag.getByte(EXTENDED)!=0 && tag.getByte(EXTENDED)!=1))return false;
        if(on)tag.putBoolean(EXTENDED,true);
        else tag.remove(EXTENDED);
        return true;
    }
    static int switchMode(ServerPlayer p,boolean on){
        var tag=ledger(p);
        if(!choose(tag,on)){
            p.sendSystemMessage(Component.literal("个人设置无法读取，已保留原记录。"));
            return 0;
        }
        p.getPersistentData().put(Player.PERSISTED_NBT_TAG,tag);
        Exchange.clearNotices(p);
        p.sendSystemMessage(Component.literal(on?"已开启个人补给提醒与备料建议。":"已关闭额外提醒。原有奖励和行程保留。"));
        return on?Exchange.menu(p):home(p);
    }
    static int home(ServerPlayer p){
        var state=WorldEvents.get(p.server);
        var lights=LightCourt.history(p.serverLevel());
        String next=state.valid() && lights.valid() && lights.count()==0 && !state.has(Mark.SEA) && !state.has(Mark.ASH)
                && !state.has(Mark.END) && !state.has(Mark.NAME)?"入夜后，去城里的空街或旧遗迹找最后一扇亮窗。":EchoStory.next(p,state);
        p.sendSystemMessage(Component.literal(next).withStyle(ChatFormatting.GOLD).append(action("首领","boss")));
        var line=Component.empty();
        if(MidDesk.available(p))line.append(action("工坊","path mid"));
        if(MasterDesk.available(p))line.append(action("研习","path master"));
        if(BestiaryDesk.enabled())line.append(action("异闻","notes"));
        p.sendSystemMessage(line.append(action("装备","gear")).append(action("工具","tools")));
        return 1;
    }
    static int gear(ServerPlayer p){
        if(assists(p))return GearCheck.inspect(p,"show");
        var line=Component.literal("装备").append(action("主手","gear show"));
        if(SilentParts.active())line.append(action("部件专长","gear parts"));
        if(!loaded.sets().parts().isEmpty())line.append(action("防具混搭","gear set"));
        if(!loaded.tempering().targets().isEmpty())line.append(action("铁砧强化","gear enhance"));
        p.sendSystemMessage(line);
        return 1;
    }
    static int tools(ServerPlayer p){
        if(assists(p))return Exchange.menu(p);
        var links=Component.literal("可选工具");
        if(!catalog().nodes().isEmpty())links.append(action("旧奖励","rewards"));
        if(DepotDesk.enabled())links.append(action("配送","depot"));
        if(JourneyLog.enabled())links.append(action("行程","trip"));
        p.sendSystemMessage(links.append(action("全部","tools all")));
        p.sendSystemMessage(Component.literal("需要备料建议和补给提醒时再").append(action("开启辅助","tools on")));
        return 1;
    }
    static int boss(ServerPlayer p){
        var state=WorldEvents.get(p.server);
        if(!state.valid())return home(p);
        p.sendSystemMessage(Component.literal("世界见闻 · 同一世界共享，挑战顺序自由").withStyle(ChatFormatting.GOLD));
        var lights=LightCourt.history(p.serverLevel());
        String lead=!lights.valid()?"街区记录无法读取，已保留原件。":
            lights.count()==0?"夜里在空街或遗迹旁，站进窗下影圈。主手持火把，蹲下对空右键。":
            lights.count()+" 处街区已亮灯。夜里进灯圈，循金迹疾行。举火把可再战。";
        p.sendSystemMessage(Component.literal((lights.count()>0?"◆ ":"◇ ")+"城里最后一盏灯 · "+lead)
            .withStyle(lights.count()>0?ChatFormatting.AQUA:ChatFormatting.GRAY));
        var kit=CounterKit.worn(p);
        for(var mark:Mark.values()){
            if(mark==Mark.NAME && !LimboField.shore() && !state.has(mark))continue;
            String hint=switch(mark){
                case SEA -> "海底神殿，击败一位即可";
                case ASH -> "在主世界、下界或末地迎战";
                case END -> "在末地主岛结束龙战";
                case NAME -> "边狱深处，有人在点名";
            };
            var line=Component.literal((state.has(mark)?"◆ ":"◇ ")+mark.title+" · "+
                (state.has(mark)?mark.gift(loaded.rations()):hint))
                .withStyle(state.has(mark)?ChatFormatting.AQUA:ChatFormatting.GRAY);
            if(mark==Mark.SEA || mark==Mark.ASH){
                var details=Component.literal(CounterTell.notes(mark==Mark.SEA,kit,!loaded.sets().parts().isEmpty()));
                line.append(Component.literal(" [接招]").withStyle(style->style.withColor(ChatFormatting.GOLD)
                    .withHoverEvent(new net.minecraft.network.chat.HoverEvent(net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT,details))));
            }
            if(mark==Mark.END && state.has(mark) && (LimboField.shore() || EchoStory.trip(p)!=null))
                line.append(Component.literal(" [白门]").withStyle(style->style.withColor(ChatFormatting.LIGHT_PURPLE)
                    .withHoverEvent(new net.minecraft.network.chat.HoverEvent(net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT,
                        Component.literal(EchoStory.detail(p))))));
            if(mark==Mark.NAME && LimboField.shore()){
                if(Vacancy.open(state,LimboField.archive(),false)){
                    var description=Component.literal(VacantWatch.clue(p,state));
                    line.append(Component.literal(" [空席]").withStyle(style->style.withColor(ChatFormatting.GOLD)
                        .withHoverEvent(new net.minecraft.network.chat.HoverEvent(net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT,description))));
                    if(p.level().dimension().equals(LimboField.DIM))line.append(action("遗址图","limbo map"));
                }
                line.append(action("边狱","limbo"));
            }
            p.sendSystemMessage(line);
        }
        if(state.has(Mark.END))p.sendSystemMessage(Component.literal(EchoStory.next(p,state)+
                (state.resonance()?" 海与灰已共鸣，遗物冷却缩短。":" 海与灰能缩短遗物冷却。")));
        return 1;
    }
}
