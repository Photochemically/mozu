package dev.expedition.exchange;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.util.FakePlayer;
import static com.mojang.brigadier.arguments.IntegerArgumentType.*;
import static net.minecraft.commands.Commands.*;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.LoadoutFrame.Pick;

/** Buttons carry inventory positions only. A click always rechecks what is in those positions now. */
final class LoadoutDesk {
    private LoadoutDesk(){}
    private static final String ROOT="gear swap";
    private static final int LAST=LoadoutFrame.OFFHAND+1,PAGES=(LAST+LoadoutReview.PAGE-1)/LoadoutReview.PAGE;
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var first=argument("slot",integer(1,LAST));
        var second=argument("other",integer(1,LAST));
        for(boolean pair:new boolean[]{false,true}){
            var node=pair?second:first;
            for(boolean mix:new boolean[]{false,true}){
                var alt=literal("mix");
                for(boolean details:new boolean[]{false,true}){
                    com.mojang.brigadier.Command<CommandSourceStack> run=c->open(c.getSource().getPlayerOrException(),
                        getInteger(c,"slot"),pair?getInteger(c,"other"):0,0,mix,details);
                    if(details){
                        var detail=literal("details").executes(run);
                        if(mix)alt.then(detail);else node.then(detail);
                    }else if(mix)alt.executes(run);else node.executes(run);
                }
                (mix?alt:node).then(literal("mark").executes(c->open(c.getSource().getPlayerOrException(),
                    getInteger(c,"slot"),pair?getInteger(c,"other"):0,0,mix,false,true)));
                if(mix)node.then(alt);
            }
        }
        first.then(second).then(literal("with").then(argument("page",integer(1,PAGES)).executes(c->
            open(c.getSource().getPlayerOrException(),getInteger(c,"slot"),0,getInteger(c,"page"),false,false))));
        return literal("swap").executes(c->open(c.getSource().getPlayerOrException(),0,0,1,false,false))
            .then(literal("page").then(argument("page",integer(1,PAGES)).executes(c->
                open(c.getSource().getPlayerOrException(),0,0,getInteger(c,"page"),false,false))))
            .then(first);
    }

    private static int open(ServerPlayer p,int first,int second,int page,boolean mix,boolean details){
        return open(p,first,second,page,mix,details,false);
    }
    private static int open(ServerPlayer p,int first,int second,int page,boolean mix,boolean details,boolean mark){
        if(!Exchange.loaded.loadout())return Exchange.fail(p,"换装对照未启用。");
        if(p instanceof FakePlayer || p.isSpectator())return Exchange.fail(p,"请由玩家在非旁观模式查看。");
        if(mix && !Exchange.loaded.roster())return Exchange.fail(p,"整套维修未启用。");
        try{
            var scan=new LoadoutScan(p);
            var picks=new ArrayList<Pick>();
            for(int n:new int[]{first,second})if(n>0){
                var candidate=scan.candidate(n-1);
                if(candidate==null)return Exchange.fail(p,"第 "+n+" 格已变化或不可试换。请检查槽位、耐久、部件及绑定。");
                picks.add(candidate);
            }
            if(page>0)return page(scan,picks.isEmpty()?null:picks.get(0),page);
            if(picks.size()==2 && !LoadoutFrame.compatible(picks.get(0),picks.get(1)))
                return Exchange.fail(p,"一起试换时，请选两个不同部位的防具。");
            if(mark)return GearReceipt.fromSwap(scan,picks,mix);
            return show(scan,picks,mix,details);
        }catch(RuntimeException invalid){
            return Exchange.fail(p,"未能完整读取装备。请核对物品数据和模组配置。");
        }
    }
    static MutableComponent item(ItemStack raw){
        if(raw.isEmpty())return Component.literal("空位");
        if(!RepairWatch.safe(raw))return Component.literal("数据过大");
        var copy=raw.copy();
        var name=Component.empty().append(copy.getItem().getDescription());
        var wear=RepairWatch.inspect(copy);
        if(wear!=null)name.append(" "+LoadoutReview.wear(wear));
        else if(copy.isDamageableItem())name.append("（耐久待核）");
        if(copy.isEnchanted())name.append(" · 附魔");
        if(copy.getTag()!=null && copy.getTag().contains("affix_data")){
            var data=copy.getTag().get("affix_data");
            name.append(" · 神化");
            if(EnhancementSafety.gems(data)==EnhancementSafety.State.INLAID)name.append("已镶嵌");
        }
        return name;
    }
    private static int page(LoadoutScan scan,Pick anchor,int page){
        var p=scan.player;
        var options=new ArrayList<Pick>();
        for(int i=0;i<=LoadoutFrame.OFFHAND;i++){
            var pick=scan.candidate(i);
            if(pick!=null && (anchor==null || LoadoutFrame.compatible(anchor,pick)))options.add(pick);
        }
        int pages=Math.max(1,(options.size()+LoadoutReview.PAGE-1)/LoadoutReview.PAGE);
        int current=Math.min(page,pages);
        var nav=anchor==null?ROOT+" page ":ROOT+" "+anchor.number()+" with ";
        var line=Component.literal((anchor==null?"背包试换":"再选一件 · 已选"+anchor.position())+" "+current+"/"+pages);
        if(current>1)line.append(action("上一页",nav+(current-1)));
        if(current<pages)line.append(action("下一页",nav+(current+1)));
        if(anchor!=null)line.append(action("重选",ROOT));
        if(PartFit.enabled())line.append(action("部件试装","gear fit"));
        p.sendSystemMessage(line);
        if(options.isEmpty())p.sendSystemMessage(Component.literal("没有符合条件的备选。已跳过绑定、损坏和不兼容的物品。"));
        for(var pick:options.stream().skip((long)(current-1)*LoadoutReview.PAGE).limit(LoadoutReview.PAGE).toList()){
            var cmd=ROOT+" "+(anchor==null?"":anchor.number()+" ")+pick.number();
            p.sendSystemMessage(action(pick.position()+" · "+RepairWatch.place(pick.target()),cmd)
                .append(" ").append(item(scan.before.source(pick.index()))));
        }
        p.sendSystemMessage(Component.literal("点击查看该格当前物品。只做对照，不换装。").withStyle(ChatFormatting.GRAY));
        return 1;
    }
    private static void parts(ServerPlayer p,String label,ItemStack stack){
        if(stack.isEmpty() || !SilentParts.accepts(SilentParts.key(stack)))return;
        var view=SilentParts.inspect(stack,true);
        if(view==null){
            p.sendSystemMessage(Component.literal(label+" · 未计寂静专长").withStyle(ChatFormatting.GRAY));
            return;
        }
        p.sendSystemMessage(Component.literal(label+" · "+GearRepair.quality(stack)+" · "+
            PartGuide.label(view.layout())+" · "+PartGuide.stats(view)).withStyle(ChatFormatting.GRAY));
    }
    record Estimate(LoadoutReview.Effects effects,LimboGuard guard,LoadoutCost.Summary service){}
    static Estimate compare(LoadoutScan scan,LoadoutFrame<ItemStack> after,List<Pick> picks,boolean mix,boolean details){
        var p=scan.player;
        var before=scan.before;
        var a=scan.inspect(before);
        var b=scan.inspect(after);
        var changes=LoadoutReview.diff(a,b,scan.rules,scan.guard);
        for(var pick:picks){
            p.sendSystemMessage(Component.literal("试换"+RepairWatch.place(pick.target())+"（"+pick.position()+"） ")
                .append(item(before.at(pick.target()))).append(" → ").append(item(after.at(pick.target()))));
        }
        if(changes.isEmpty())p.sendSystemMessage(Component.literal("已核对的套装、材料专长、观测与储气效果不变。"));
        for(var change:changes)p.sendSystemMessage(Component.literal(change.text())
            .withStyle(change.lost()?ChatFormatting.GOLD:ChatFormatting.AQUA));
        for(var pick:picks){
            String label=RepairWatch.place(pick.target());
            if(details)GearFeedback.previewSlot(p,pick.target(),before.at(pick.target()),after.at(pick.target()));
            parts(p,label+"原件",before.at(pick.target()));
            parts(p,label+"备选",after.at(pick.target()));
            if(pick.target().isArmor() && (pick.index()==before.selected() || pick.index()==LoadoutFrame.OFFHAND))
                p.sendSystemMessage(Component.literal("换下的装备回到"+(pick.index()==before.selected()?"主手":"副手")+"，仍计入双手检查。"));
        }
        if(details){
            p.sendSystemMessage(Component.literal("当前 · "+SuitGuide.summary(a.suit())));
            p.sendSystemMessage(Component.literal("试换 · "+SuitGuide.summary(b.suit())));
            if(b.suit().mixed() || !b.suit().counts().equals(a.suit().counts()))
                p.sendSystemMessage(Component.literal(SuitGuide.advice(b.suit())));
            p.sendSystemMessage(Component.literal("试换后材料防护 · "+b.armor().description(scan.rules)));
            if(b.tool()!=null)p.sendSystemMessage(Component.literal("主手 · "+PartGuide.outcome(scan.rules,b.tool(),b.job())));
            if(!b.surveys().isEmpty())p.sendSystemMessage(Component.literal("可观测 · "+String.join("、",
                Arrays.stream(FieldKits.Mode.values()).filter(b.surveys()::contains).map(m->m.title).toList())));
        }
        if(Exchange.loaded.roster())return new Estimate(b,scan.guard,LoadoutCost.show(scan,after,a,b,mix,details));
        p.sendSystemMessage(Component.literal("整套维修未启用，费用未比较。"));
        return new Estimate(b,scan.guard,null);
    }
    private static int show(LoadoutScan scan,List<Pick> picks,boolean mix,boolean details){
        var p=scan.player;
        compare(scan,scan.before.preview(picks),picks,mix,details);
        String cmd=ROOT;
        for(var pick:picks)cmd+=" "+pick.number();
        var links=action("重选",ROOT);
        if(GearReceipt.enabled())links.append(action("记下整件替换",cmd+(mix?" mix":"")+" mark"));
        if(picks.size()==1 && picks.get(0).target().isArmor())links.append(action("再试一件",cmd+" with 1"));
        if(picks.size()==1 && GearPlanMenu.enabled()){
            var pick=picks.get(0);
            if(GearPlanScan.sameKind(pick.target(),scan.before.at(pick.target()),scan.before.source(pick.index())))
                links.append(action("三案对照",GearPlanMenu.slotCommand(pick.target())+" "+pick.number()+(mix?" mix":"")));
        }
        if(Exchange.loaded.roster())links.append(action(mix?"只用普通料":"比较替代",cmd+(mix?"":" mix")+(details?" details":"")));
        links.append(action(details?"简表":"明细",cmd+(mix?" mix":"")+(details?"":" details")));
        p.sendSystemMessage(links);
        p.sendSystemMessage(Component.literal(details?"未换装。属性只计所在格，省耗按生存模式估算。原生效果和触发词缀另查。":
            "未换装。省耗按生存模式估算。附魔、神化孔位和单件属性可看明细。").withStyle(ChatFormatting.GRAY));
        return 1;
    }
}
