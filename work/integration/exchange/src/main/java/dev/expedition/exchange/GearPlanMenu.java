package dev.expedition.exchange;

import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.util.*;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraftforge.common.util.FakePlayer;
import static com.mojang.brigadier.arguments.IntegerArgumentType.*;
import static com.mojang.brigadier.arguments.StringArgumentType.*;
import static net.minecraft.commands.Commands.*;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.LoadoutFrame.Pick;
import static dev.expedition.exchange.PartFitPlan.Input;

/** Slot numbers are the entire input. No player identifier, raw stack or saved order in chat. */
final class GearPlanMenu {
    private GearPlanMenu(){}
    static final String ROOT="gear plan";
    static final int LAST=LoadoutFrame.OFFHAND+1,PAGE=LoadoutReview.PAGE,PAGES=(LAST+PAGE-1)/PAGE;
    static final List<String> TARGETS=List.of("head","chest","legs","feet","hand","offhand","held");
    static boolean enabled(){return Exchange.loaded.decisions() && Exchange.loaded.loadout() && Exchange.loaded.roster();}
    static String key(EquipmentSlot slot){return TARGETS.get(RepairWatch.SLOTS.indexOf(slot));}
    static String slotCommand(EquipmentSlot slot){return ROOT+" "+key(slot);}
    static String fitLink(EquipmentSlot target,List<Input> parts){
        return new Query(target.isArmor()?"held":"hand",0,parts.get(0).number(),
            parts.size()==1?0:parts.get(1).number()).path();
    }
    record Query(String target,int spare,int first,int second){
        Query {
            if(!TARGETS.contains(target) || spare<0 || spare>LAST || first<0 || first>LAST || second<0 || second>LAST
                    || first==0 && second!=0)throw new IllegalArgumentException("Invalid plan");
        }
        String path(){
            return ROOT+" "+target+(spare==0 && first==0?"":" "+spare)+(first==0?"":" "+first)+(second==0?"":" "+second);
        }
        Query pick(String menu,int n){
            return switch(menu){
                case "spare" ->new Query(target,n,first,second);
                case "part" ->new Query(target,spare,n,0);
                case "plus" ->new Query(target,spare,first,n);
                default->throw new IllegalArgumentException("Unknown choice");
            };
        }
        String mode(boolean mix){return path()+(mix?" mix":"");}
    }
    static Query query(CommandContext<CommandSourceStack> c,int count){
        return new Query(getString(c,"place"),count>=1?getInteger(c,"item"):0,
            count>=2?getInteger(c,"first"):0,count>=3?getInteger(c,"second"):0);
    }
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var slot=argument("place",word()).suggests((c,b)->SharedSuggestionProvider.suggest(TARGETS,b));
        var item=argument("item",integer(0,LAST));
        var first=argument("first",integer(1,LAST));
        var second=argument("second",integer(1,LAST));
        configure(slot,0);
        configure(item,1);
        configure(first,2);
        configure(second,3);
        return literal("plan").executes(c->index(c.getSource().getPlayerOrException()))
            .then(literal("check").executes(c->GearReceipt.check(c.getSource().getPlayerOrException(),false))
                .then(literal("details").executes(c->GearReceipt.check(c.getSource().getPlayerOrException(),true))))
            .then(literal("clear").executes(c->GearReceipt.remove(c.getSource().getPlayerOrException())))
            .then(slot.then(item.then(first.then(second))));
    }
    private static void configure(ArgumentBuilder<CommandSourceStack,?> node,int count){
        for(boolean mix:new boolean[]{false,true}){
            var branch=mix?literal("mix"):node;
            branch.executes(c->open(c,count,mix,"show"));
            for(var command:List.of("details","mark","repair","replace"))
                branch.then(literal(command).executes(c->open(c,count,mix,command)));
            for(var menu:List.of("spare","part","plus")){
                if(menu.equals("plus") && count!=2)continue;
                branch.then(literal(menu).then(argument("page",integer(1,PAGES)).executes(c->open(c,count,mix,menu))));
            }
            if(mix)node.then(branch);
        }
    }
    private static boolean allowed(ServerPlayer p){
        if(!enabled()){Exchange.fail(p,"请先启用装备方案、换装对照和整套维修。");return false;}
        if(p instanceof FakePlayer || p.isSpectator()){Exchange.fail(p,"请由玩家在非旁观模式查看。");return false;}
        return true;
    }
    private static int index(ServerPlayer p){
        if(!allowed(p))return 0;
        var scan=new LoadoutScan(p);
        GearReceipt.link(p);
        int count=0;
        p.sendSystemMessage(Component.literal("维修、换件还是换整件？先选要处理的装备。"));
        for(var slot:RepairWatch.SLOTS){
            var item=scan.before.at(slot);
            try{
                var candidate=slot==EquipmentSlot.MAINHAND?scan.candidate(scan.before.selected()):null;
                boolean held=candidate!=null && candidate.target().isArmor();
                if(!held && !GearPlanScan.suitable(slot,item))continue;
                if(held && !GearPlanScan.suitable(candidate.target(),item))continue;
                p.sendSystemMessage(action(held?"主手防具试穿":RepairWatch.place(slot),held?ROOT+" held":slotCommand(slot))
                    .append(" ").append(LoadoutDesk.item(item)));
                count++;
            }catch(RuntimeException invalid){/* One unreadable entry should not hide the other five. */}
        }
        if(count==0)return Exchange.fail(p,"请穿戴可核验耐久的防具，主手拿镐、锹、锄或备用防具，或副手拿盾牌。");
        p.sendSystemMessage(Component.literal("先按普通料比较。点击后可指定备品和部件。仅供备料，不会换装或扣料。"));
        return 1;
    }
    private static int open(CommandContext<CommandSourceStack> c,int count,boolean mix,String mode)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException{
        var p=c.getSource().getPlayerOrException();
        if(!allowed(p))return 0;
        if(!TARGETS.contains(getString(c,"place")))return Exchange.fail(p,"请用 /mozu gear plan 选装备。");
        try{
            var request=query(c,count);
            int pos=TARGETS.indexOf(request.target());
            var scan=new GearPlanScan(new LoadoutScan(p),pos==6?null:RepairWatch.SLOTS.get(pos),mix);
            return switch(mode){
                case "repair","replace" ->GearReceipt.fromPlan(scan,request,mode.equals("replace"));
                case "spare","part","plus" ->browse(scan,request,mode,getInteger(c,"page"));
                default->GearPlanReport.show(scan,request,mode.equals("details"),mode.equals("mark"));
            };
        }catch(RuntimeException bad){
            return Exchange.fail(p,"原件或位置无法核对。请检查耐久、绑定和穿戴部位，再用 /mozu gear plan 重选。");
        }
    }
    private static int browse(GearPlanScan scan,Query q,String menu,int page){
        var p=scan.scan.player;
        var rows=new ArrayList<Component>();
        if(menu.equals("spare")){
            for(var spare:scan.spares){
                var pick=new Pick(spare.index(),scan.target);
                rows.add(action(pick.position()+" #"+pick.number(),q.pick(menu,pick.number()).mode(scan.mix))
                    .append(" ").append(LoadoutDesk.item(scan.start.source(pick.index()))));
            }
        }else{
            if(scan.view==null)return Exchange.fail(p,"这件装备不支持部件试装。");
            var anchor=scan.parts.get(q.first()-1);
            if(menu.equals("plus") && (anchor==null || !anchor.slot().accepts(scan.view.layout().tool())))
                return Exchange.fail(p,"首个部件已变化，请重新选择。");
            for(var entry:scan.parts.entrySet()){
                var part=entry.getValue();
                if(!part.slot().accepts(scan.view.layout().tool()) || menu.equals("plus") && part.slot()==anchor.slot())continue;
                var input=new Input(entry.getKey(),part);
                rows.add(action(PartFit.position(input),q.pick(menu,input.number()).mode(scan.mix)));
            }
        }
        int pages=Math.max(1,(rows.size()+PAGE-1)/PAGE),here=Math.min(page,pages);
        var title=Component.literal((menu.equals("spare")?"同位置备品":menu.equals("plus")?"第二个部件":"首个部件")+" "+here+"/"+pages);
        var path=q.mode(scan.mix)+" "+menu+" ";
        if(here>1)title.append(action("上一页",path+(here-1)));
        if(here<pages)title.append(action("下一页",path+(here+1)));
        p.sendSystemMessage(title.append(action("返回",q.mode(scan.mix))));
        if(rows.isEmpty())p.sendSystemMessage(Component.literal("没有可选物品。"));
        rows.stream().skip((long)(here-1)*PAGE).limit(PAGE).forEach(p::sendSystemMessage);
        return 1;
    }
}
