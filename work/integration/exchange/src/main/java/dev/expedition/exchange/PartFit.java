package dev.expedition.exchange;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.util.FakePlayer;
import static com.mojang.brigadier.arguments.IntegerArgumentType.*;
import static net.minecraft.commands.Commands.*;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.LoadoutFrame.Pick;
import static dev.expedition.exchange.PartFitPlan.Input;

/** Native part fitting in a detached grid. Actual assembly and equipping stay with the player. */
final class PartFit {
    private PartFit(){}
    private static final String ROOT="gear fit";
    private static final int PAGE=LoadoutReview.PAGE,LAST=LoadoutFrame.OFFHAND+1,PAGES=(LAST+PAGE-1)/PAGE;
    static boolean enabled(){return Exchange.loaded.fitting() && Exchange.loaded.loadout() && SilentParts.active();}
    private static com.mojang.brigadier.Command<CommandSourceStack> select(boolean pair,boolean wear,
            boolean mix,boolean details,boolean mark){
        return c->open(c.getSource().getPlayerOrException(),getInteger(c,"part"),pair?getInteger(c,"next"):0,
            0,wear?getInteger(c,"armor"):0,mix,details,mark);
    }
    private static void modes(com.mojang.brigadier.builder.ArgumentBuilder<CommandSourceStack,?> node,boolean pair,boolean wear){
        for(boolean mix:new boolean[]{false,true}){
            var branch=mix?literal("mix"):node;
            branch.executes(select(pair,wear,mix,false,false));
            branch.then(literal("details").executes(select(pair,wear,mix,true,false)));
            branch.then(literal("mark").executes(select(pair,wear,mix,false,true)));
            if(mix)node.then(branch);
        }
    }
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var first=argument("part",integer(1,LAST));
        var second=argument("next",integer(1,LAST));
        for(boolean pair:new boolean[]{false,true}){
            var node=pair?second:first;
            var armor=argument("armor",integer(1,LAST));
            modes(node,pair,false);
            modes(armor,pair,true);
            node.then(literal("wear").then(armor).then(literal("page").then(argument("page",integer(1,PAGES)).executes(c->
                open(c.getSource().getPlayerOrException(),getInteger(c,"part"),pair?getInteger(c,"next"):0,
                    getInteger(c,"page"),-1,false,false,false)))));
        }
        first.then(second).then(literal("with").then(argument("page",integer(1,PAGES)).executes(c->
            open(c.getSource().getPlayerOrException(),getInteger(c,"part"),0,getInteger(c,"page"),0,false,false,false))));
        return literal("fit").executes(c->open(c.getSource().getPlayerOrException(),0,0,1,0,false,false,false))
            .then(literal("page").then(argument("page",integer(1,PAGES)).executes(c->
                open(c.getSource().getPlayerOrException(),0,0,getInteger(c,"page"),0,false,false,false))))
            .then(literal("check").executes(c->open(c.getSource().getPlayerOrException(),-1,0,0,0,false,false,false)))
            .then(literal("clear").executes(c->{
                var p=c.getSource().getPlayerOrException();
                FitReceipt.forget(p.getUUID());
                p.sendSystemMessage(Component.literal("已清除试装记录。"));
                return 1;
            })).then(first);
    }
    static Map<Integer,Weaves.Part> stock(LoadoutFrame<ItemStack> frame){
        return stock(frame,false);
    }
    static Map<Integer,Weaves.Part> stock(LoadoutFrame<ItemStack> frame,boolean includeHand){
        var available=new TreeMap<Integer,Weaves.Part>();
        for(int i=0;i<LAST;i++)if(includeHand || i!=frame.selected()){
            var part=SilentParts.loose(frame.source(i));
            if(part!=null)available.put(i,part);
        }
        return available;
    }
    static String position(Input input){
        // Only the physical inventory position is used here, not an equipment destination.
        return (input.index()==LoadoutFrame.OFFHAND?"副手":new Pick(input.index(),EquipmentSlot.MAINHAND).position())
            +" #"+input.number()+" · "+input.part().label();
    }
    private static int browse(ServerPlayer p,Map<Integer,Weaves.Part> stock,boolean tool,List<Input> selected,int page){
        var options=stock.entrySet().stream().filter(e->e.getValue().slot().accepts(tool))
            .filter(e->selected.isEmpty() || selected.get(0).part().slot()!=e.getValue().slot())
            .map(e->new Input(e.getKey(),e.getValue())).toList();
        int pages=Math.max(1,(options.size()+PAGE-1)/PAGE);
        int current=Math.min(page,pages);
        String prefix=PartFitPlan.command(selected),nav=prefix+(selected.isEmpty()?" page ":" with ");
        var header=Component.literal((selected.isEmpty()?"部件试装":"再选一件 · "+position(selected.get(0)))+" "+current+"/"+pages);
        if(current>1)header.append(action("上一页",nav+(current-1)));
        if(current<pages)header.append(action("下一页",nav+(current+1)));
        if(!selected.isEmpty())header.append(action("重选",ROOT));
        p.sendSystemMessage(header);
        for(var row:options.stream().skip((long)(current-1)*PAGE).limit(PAGE).toList())
            p.sendSystemMessage(action(position(row),prefix+" "+row.number()));
        if(options.isEmpty())p.sendSystemMessage(Component.literal("没找到可选部件。只列适配的专长纯料成品及突变肢骨，主体不能换。"));
        p.sendSystemMessage(Component.literal("按当前格各取一份试算，实际换件请用工作台。").append(action("专长建议","gear parts bag")));
        return 1;
    }
    private static int partners(LoadoutScan scan,EquipmentSlot where,PartFitPlan plan,int page){
        var options=new ArrayList<Pick>();
        for(int i=0;i<LAST;i++){
            var pick=scan.candidate(i);
            if(plan.canPair(scan.before.selected(),where,pick))options.add(pick);
        }
        var p=scan.player;
        int pages=Math.max(1,(options.size()+PAGE-1)/PAGE),current=Math.min(page,pages);
        var cmd=PartFitPlan.command(plan.inputs());
        var nav=cmd+" wear page ";
        var line=Component.literal("一起试穿 · 另一个部位 "+current+"/"+pages);
        if(current>1)line.append(action("上一页",nav+(current-1)));
        if(current<pages)line.append(action("下一页",nav+(current+1)));
        p.sendSystemMessage(line.append(action("只装部件",cmd)));
        if(options.isEmpty())p.sendSystemMessage(Component.literal("没有合适的另一件防具。"));
        for(var pick:options.stream().skip((long)(current-1)*PAGE).limit(PAGE).toList())
            p.sendSystemMessage(action(pick.position()+" · "+RepairWatch.place(pick.target()),cmd+" wear "+pick.number())
                .append(" ").append(LoadoutDesk.item(scan.before.source(pick.index()))));
        return 1;
    }
    private static int open(ServerPlayer p,int first,int second,int page,int armor,boolean mix,boolean details,boolean mark){
        if(!enabled())return Exchange.fail(p,"请先启用寂静装备、部件专长、换装对照和部件试装。");
        if(p instanceof FakePlayer || p.isSpectator())return Exchange.fail(p,"请由玩家在非旁观模式查看。");
        if(mix && !Exchange.loaded.roster())return Exchange.fail(p,"整套维修未启用。");
        try{
            if(first<0)return FitReceipt.check(p);
            if(first==0 && FitReceipt.lookup(p)!=null)p.sendSystemMessage(action("核对上次成品",ROOT+" check")
                .append(action("清除试装",ROOT+" clear")));
            var scan=new LoadoutScan(p);
            var base=scan.before.at(EquipmentSlot.MAINHAND);
            var view=SilentParts.inspect(base,true);
            if(view==null)return PartGuide.invalid(p);
            var to=LoadoutScan.target(base.copy());
            if(to==null || !view.layout().tool() && (!to.isArmor() || !SilentParts.ARMOR.get(to.getIndex()).equals(SilentParts.key(base)))
                    || view.layout().tool() && to!=EquipmentSlot.MAINHAND || !RepairWatch.safe(scan.before.at(to))
                    || SuitBag.bound(base.copy()) || to.isArmor() && SuitBag.bound(scan.before.at(to).copy()))
                return Exchange.fail(p,"请检查原件、穿戴位置或绑定状态。");
            var selected=new ArrayList<Input>();
            for(int n:new int[]{first,second})if(n>0){
                var part=SilentParts.loose(scan.before.source(n-1));
                if(part==null || !part.slot().accepts(view.layout().tool()))
                    return Exchange.fail(p,"第 "+n+" 格不可用。请重新选择适配的纯料部件。");
                selected.add(new Input(n-1,part));
            }
            if(page>0 && armor==0)return browse(p,stock(scan.before),view.layout().tool(),selected,page);
            if(selected.size()==2 && selected.get(0).part().slot()==selected.get(1).part().slot())
                return Exchange.fail(p,"请选两个不同部位，不能把两件装到同一位置。");
            var plan=PartFitPlan.build(scan.before.selected(),view.layout(),selected);
            if(armor<0)return partners(scan,to,plan,page);
            var spare=armor==0?null:scan.candidate(armor-1);
            if(armor>0 && !plan.canPair(scan.before.selected(),to,spare))
                return Exchange.fail(p,"请另选一件不同部位的防具，不能与原件或部件共用同一格。");
            var result=PartRecipe.run(scan,plan);
            if(result==null)return Exchange.fail(p,"未得到可核对的寂静换件成品。请检查原配方、部件限制、损坏或强化冲突。");
            var product=result.product();
            if(LoadoutScan.target(product.copy())!=to || !product.copy().canEquip(to,p) || SuitBag.bound(product.copy()))
                return Exchange.fail(p,"成品不能放到目标位置，已停止试装。");
            var old=FitReceipt.Sample.read(base,view);
            var now=FitReceipt.Sample.read(product,result.view());
            if(!old.accepts(now))return Exchange.fail(p,"原件编号或类型变化，已停止试装。");
            var after=scan.before.fitted(product,to,result.leftover());
            var pick=new Pick(scan.before.selected(),to);
            if(spare!=null)after=after.preview(List.of(spare));
            String baseCmd=PartFitPlan.command(selected);
            String cmd=baseCmd+(spare==null?"":" wear "+armor);
            p.sendSystemMessage(Component.literal("工作台 · 主手原件 ＋ "+String.join(" ＋ ",
                selected.stream().map(PartFit::position).toList())+"（各一件）"));
            p.sendSystemMessage(Component.literal("原件 → 成品 · ").append(LoadoutDesk.item(base)).append(" → ").append(LoadoutDesk.item(product)));
            if(to.isArmor())p.sendSystemMessage(Component.literal(PartGuide.label(view.layout())+" → "+PartGuide.label(result.view().layout())));
            FitReceipt.diff(p,old,now,details);
            var line=Component.literal("工作台余件 · "+(result.returns().isEmpty()?"无":"暂不计入维修库存"));
            for(var returned:result.returns()){
                var part=SilentParts.loose(returned);
                line.append(" ").append(part==null?Component.empty().append(returned.getItem().getDescription()):
                    Component.literal(part.label())).append(" ×"+returned.getCount());
            }
            p.sendSystemMessage(line);
            var estimate=LoadoutDesk.compare(scan,after,spare==null?List.of(pick):List.of(pick,spare),mix,details);
            var links=action("重选",ROOT);
            if(selected.size()==1 && spare==null)links.append(action("再加部件",baseCmd+" with 1"));
            links.append(action(spare==null?"搭配防具":"只装部件",spare==null?baseCmd+" wear page 1":baseCmd));
            String mode=mix?" mix":"";
            if(GearPlanMenu.enabled() && spare==null)links.append(action("三案对照",GearPlanMenu.fitLink(to,selected)+mode));
            if(Exchange.loaded.roster())links.append(action(mix?"只用普通料":"比较替代",cmd+(mix?"":" mix")+(details?" details":"")));
            links.append(action(details?"简表":"明细",cmd+mode+(details?"":" details")));
            if(mark){
                FitReceipt.save(scan,to,old,now,plan,estimate,mix);
                p.sendSystemMessage(Component.literal("已记下当前方案。取件后核对，约十分钟有效。换维度、重生、重载或离线会清除。"));
                links.append(action("核对成品",ROOT+" check"));
            }else links.append(action("记下方案",cmd+mode+" mark"));
            p.sendSystemMessage(links);
            p.sendSystemMessage(Component.literal("试装未扣料。按上方顺序在工作台换件。每次点击都重读当前槽位。").withStyle(ChatFormatting.GRAY));
            return 1;
        }catch(RuntimeException bad){
            return Exchange.fail(p,"未能核对原配方或整套装备。请检查部件和物品数据。");
        }
    }
}
