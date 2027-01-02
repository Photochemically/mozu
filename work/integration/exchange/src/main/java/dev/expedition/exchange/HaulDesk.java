package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.HaulMarket.*;
import static dev.expedition.exchange.HaulPlan.Reason;
import static net.minecraft.commands.Commands.*;

final class HaulDesk {
    private HaulDesk(){}
    static boolean enabled(){return JourneyLog.enabled() && loaded.haulPage()>0;}
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("sort");
        root.then(ReturnDesk.commands(true));
        routes(root,false);
        var key=argument("receipt",StringArgumentType.word());
        routes(key,true);
        root.then(literal("from").then(key));
        return root;
    }
    private static String expected(CommandContext<CommandSourceStack> c,boolean bound){
        return bound?StringArgumentType.getString(c,"receipt"):null;
    }
    private static void routes(ArgumentBuilder<CommandSourceStack,?> root,boolean bound){
        root.executes(c->show(c.getSource().getPlayerOrException(),"all",1,null,expected(c,bound)));
        for(var kind:List.of("all","keep","work","trade")){
            root.then(literal(kind).executes(c->show(c.getSource().getPlayerOrException(),kind,1,null,expected(c,bound)))
                .then(argument("page",IntegerArgumentType.integer(1,100)).executes(c->
                    show(c.getSource().getPlayerOrException(),kind,IntegerArgumentType.getInteger(c,"page"),null,expected(c,bound)))));
        }
        root.then(literal("item").then(argument("id",ResourceLocationArgument.id()).executes(c->
            show(c.getSource().getPlayerOrException(),"item",1,ResourceLocationArgument.getId(c,"id").toString(),expected(c,bound)))));
        root.then(literal("hand").executes(c->{
            var p=c.getSource().getPlayerOrException();
            return p.getMainHandItem().isEmpty()?fail(p,"主手拿一件上次带回的物品。"):
                show(p,"item",1,SilentParts.key(p.getMainHandItem()),expected(c,bound));
        }));
    }
    private static Component label(String id){
        var stack=stack(HaulPlan.unit(id));
        return stack.isEmpty()?Component.literal(id):stack.getItem().getDescription();
    }
    private static String reason(Reason reason){
        return switch(reason){
            case SAMPLE -> "拓印";
            case TOOL -> "工具";
            case CRAFT -> "工具用料";
            case LIGHT -> "照明";
            case MEAL -> "行粮";
            case FLUID -> "待供液";
            case POWDER -> "显迹粉";
        };
    }
    private static boolean related(Bid b,String id){
        return b.costs().stream().anyMatch(k->k.item().equals(id));
    }
    private static int show(ServerPlayer p,String kind,int page,String id,String expected){
        if(!enabled() || !JourneyLog.eligible(p))return fail(p,"回程整理或出发清单未启用，或当前不能查单。");
        if(!JourneyDesk.clearHands(p))return fail(p,"请先收起合成栏与鼠标上的物品，关闭菜单。");
        var data=ledger(p);
        if(data!=null && data.contains(JourneyBook.LIVE))return fail(p,"还有行程未收队。请回程后先用 /mozu trip return 清点。");
        try{
            var trip=JourneyBook.get(data,p.getUUID(),true);
            if(expected!=null&&!SurvivalFlow.matches(trip,expected))return fail(p,"这条整理入口已过期。请重新查回程记录。");
            if(trip==null && kind.equals("all") && page==1 && id==null && FirstDesk.enabled(p))return ReturnDesk.bag(p);
            if(trip==null)return fail(p,"请先完成一趟远征，再来整理收获。");
            if(trip.changes().stream().noneMatch(c->c.delta()>0))return fail(p,"扣除自动补货后，上次行程没有净增物资。");
            var bag=HaulBag.inspect(p,trip);
            var haul=bag.plan();
            if(id!=null && !haul.gains().containsKey(id))return fail(p,"最新回程记录中没有这一种净增物资。");
            var bids=HaulDeals.catalogBids(haul);
            var basket=plan(bids,haul.returned());
            var all=new ArrayList<>(haul.gains().keySet());
            all.sort(Comparator.<String>comparingInt(k->bag.samples().containsKey(k)?0:bag.keep(k)?1:
                bag.work(k)?2:haul.total(k)>0?3:4).thenComparing(Comparator.<String>comparingInt(haul.gains()::get).reversed())
                .thenComparing(Comparator.naturalOrder()));
            var keep=all.stream().filter(bag::keep).toList();
            var work=all.stream().filter(bag::work).toList();
            String cmd="trip sort from "+trip.key();
            var header=Component.literal("回程 · "+DepartureDesk.title(trip.mode())+(trip.extended()?"长途":"短途"))
                .withStyle(ChatFormatting.GOLD).append(action("全部 "+all.size(),cmd));
            if(!keep.isEmpty())header.append(action("先留 "+keep.size(),cmd+" keep"));
            if(!work.isEmpty())header.append(action("加工 "+work.size(),cmd+" work"));
            if(!bids.isEmpty())header.append(action("交易 "+bids.size(),cmd+" trade"));
            header.append(action("主手",cmd+" hand"));
            if(FirstDesk.enabled(p))header.append(action("分三类",ReturnDesk.LAST+" from "+trip.key()));
            header.append(OutlookDesk.link(trip.extended())).append(PackingDesk.current()).append(SourceDesk.current(p));
            if(TravelDesk.enabled())header.append(action("本趟见闻","trip notes last 1 "+trip.key()));
            p.sendSystemMessage(header);
            if(bag.badNotes())p.sendSystemMessage(Component.literal("有收藏记录异常，已保留原记录。请先核对收藏再处理材料。")
                .withStyle(ChatFormatting.YELLOW));
            if(trip.start().deaths()!=trip.end().deaths() || trip.start().skipped()+trip.end().skipped()>0)
                p.sendSystemMessage(Component.literal("途中有死亡或未计入的物件，本次净增可能不完整。").withStyle(ChatFormatting.YELLOW));
            if(id!=null)return detail(p,trip,bag,id,bids,basket);
            boolean trade=kind.equals("trade");
            var items=switch(kind){case "keep" -> keep; case "work" -> work; default -> all;};
            int count=trade?bids.size():items.size();
            int size=loaded.haulPage();
            int pages=Math.max(1,(count+size-1)/size);
            page=Math.min(page,pages);
            if(trade){
                p.sendSystemMessage(Component.literal("按目录原价、满库存配单，合计 "+basket.total()+" 绿宝石。开店时再核现价。"));
                p.sendSystemMessage(Component.literal("只相加「配单」。单独交货或搭旧料属于替代方案，不能叠加。").withStyle(ChatFormatting.GRAY));
            }else{
                p.sendSystemMessage(Component.literal("净增含交换与制作。余量只算主背包，先留样品与同路线备料。").withStyle(ChatFormatting.GRAY));
                var tip=Component.literal("只给建议，不会动背包。点物品看详情。");
                if(!bag.samples().isEmpty())tip.append(action("看拓印","traces"));
                if(basket.total()>0)tip.append(action("配单约 "+basket.total()+" 绿宝石",cmd+" trade"));
                p.sendSystemMessage(tip);
            }
            if(count==0)return fail(p,trade?"上次余料没有可比对的职业房收购单。":"当前分类下没有需要处理的物件。");
            for(int i=(page-1)*size;i<Math.min(count,page*size);i++){
                if(trade)p.sendSystemMessage(HaulDeals.quote(bids.get(i),haul,basket));
                else{
                    String key=items.get(i);
                    var row=line(bag,key,cmd);
                    if(bag.work(key))row.append(" · 查加工");
                    if(bids.stream().anyMatch(b->related(b,key)))row.append(" · 有收购");
                    p.sendSystemMessage(row);
                }
            }
            var links=Component.literal(page+"/"+pages);
            if(page>1)links.append(action("上页",cmd+" "+kind+" "+(page-1)));
            if(page<pages)links.append(action("下页",cmd+" "+kind+" "+(page+1)));
            links.append(action("回程原单","trip log last "+trip.key())).append(action("备料",TripCrew.key(trip.mode(),trip.extended())));
            p.sendSystemMessage(links);
            return 1;
        }catch(RuntimeException | LinkageError invalid){
            com.mojang.logging.LogUtils.getLogger().debug("Cannot inspect return receipt",invalid);
            return fail(p,"未能核对上次行程或当前材料。原记录未改动。");
        }
    }
    private static MutableComponent line(HaulBag bag,String id,String cmd){
        var haul=bag.plan();
        var text=Component.empty().append(cmd==null?label(id):action(label(id),cmd+" item "+id))
            .append(" +"+haul.gains().get(id));
        if(HaulPlan.treasure(id))text.append(" · 收藏");
        if(bag.samples().containsKey(id))text.append(haul.held(id,Reason.SAMPLE)==0 && !HaulPlan.treasure(id)?" · 可用其他留样拓印":" · 可拓印");
        for(var reason:Reason.values()){
            int n=haul.held(id,reason);
            if(n>0)text.append(" · "+reason(reason)+"留 "+n);
        }
        if(haul.total(id)>haul.raw(id))text.append(" · 含分级材料");
        if(haul.unsorted(id)>0)text.append(" · 特殊件另看");
        if(haul.carried().getOrDefault(id,0)==0)return text.append(" · 不在主背包");
        return text.append(" · 余 "+haul.total(id));
    }
    private static int detail(ServerPlayer p,JourneyBook trip,HaulBag bag,String id,List<Bid> bids,Basket basket){
        var plan=bag.plan();
        p.sendSystemMessage(line(bag,id,null));
        p.sendSystemMessage(Component.literal("主背包现有 "+plan.carried().getOrDefault(id,0)+" 件。旧料、特殊件和预留量不计入本趟余量。"));
        var grades=Component.literal("可用余量");
        int normal=plan.raw(id);
        if(plan.total(id)>normal){
            if(normal>0)grades.append(" · 普通 "+normal);
            for(var grade:Weaves.Quality.values()){
                if(grade==Weaves.Quality.NONE)continue;
                int count=plan.returned().getOrDefault(new Catalog.Bundle(id,1,grade),0);
                if(count>0)grades.append(" · "+grade.suffix()+" "+count);
            }
            p.sendSystemMessage(grades.append("。不同品级分开核价。"));
        }
        if(plan.held(id,Reason.LIGHT)+plan.held(id,Reason.MEAL)+plan.held(id,Reason.POWDER)>0){
            var next=Component.literal("下趟同路线预留").append(action("查出发清单",TripCrew.key(trip.mode(),trip.extended())));
            if(plan.held(id,Reason.MEAL)>0)next.append(action("行粮","food "+trip.mode().key()));
            if(plan.held(id,Reason.POWDER)>0)next.append(action("显迹粉","finds "+trip.mode().key()));
            p.sendSystemMessage(next);
        }
        var sites=bag.samples().get(id);
        if(sites!=null){
            var clue=Component.literal("原件可保留。");
            for(var site:sites)clue.append(action(loaded.discovery().pages().get(site).place(),DiscoveryDesk.link(site)));
            p.sendSystemMessage(clue.append(action("拾遗录","traces")));
        }
        var sources=bag.sources(id);
        if(!sources.isEmpty()){
            var hint=Component.literal("异闻录已辨明的相关生物");
            for(var source:sources)hint.append(action(BestiaryDesk.name(source),BestiaryDesk.link(Bestiary.Section.of(source),source)));
            p.sendSystemMessage(hint);
        }
        if(plan.raw(id)>0)process(p,bag,id);
        int shown=0;
        for(var row:bids)if(related(row,id)){
            if(++shown>3){p.sendSystemMessage(action("其余报价","trip sort from "+trip.key()+" trade"));break;}
            p.sendSystemMessage(HaulDeals.quote(row,plan,basket));
        }
        if(shown>0)p.sendSystemMessage(Component.literal("目录按原价满库估算。加工和交货共用同一批余料。").withStyle(ChatFormatting.GRAY));
        if(plan.unsorted(id)>0)p.sendSystemMessage(Component.literal("有附加数据、装备或非标准物件。请先核对品质、耐久和收藏用途。"));
        return 1;
    }
    private static void process(ServerPlayer p,HaulBag bag,String id){
        var plan=bag.plan();
        int available=plan.raw(id);
        var grind=bag.grinding().get(id);
        if(grind!=null){
            for(var f:FieldFind.values())if(f.sources.contains(grind.source())){
                var text=Component.literal(f.mode.title+"显迹粉 · ");
                if(grind.possible()>0){
                    text.append("可制 "+available*grind.source().count()+" 份");
                    if(grind.mill())text.append(" · 石磨");
                    if(grind.energy()>0)text.append((grind.mill()?" 或 ":" · ")+"粉碎机 "+(long)grind.energy()*available+" FE");
                }else text.append("配方未核实，暂不估算");
                p.sendSystemMessage(text.append(action("查原料","finds "+f.mode.key())));
            }
        }
        var recipe=HaulBag.food(id);
        if(recipe!=null || loaded.rations() && FieldRation.WRAP.equals(id)){
            for(var r:FieldRation.values()){
                if(recipe!=null && r!=recipe)continue;
                if(!RationRecipes.food(p,r))continue;
                for(var route:FieldRation.Route.values()){
                    if(!r.ingredients(route).contains(id) || !RationRecipes.valid(p,r,route))continue;
                    int n=plan.servings(r,route,id);
                    var line=Component.literal(r.label+"行粮 · "+(route==FieldRation.Route.MIX?"加热搅拌":"手作")
                        +" · 配现有余料可制 "+n+" 份");
                    if(n==0)for(var missing:plan.missing(r,route,id))line.append(" · 缺 ").append(offerLabel(missing));
                    p.sendSystemMessage(line.append(action("备料","food "+r.mode.key())));
                }
            }
            p.sendSystemMessage(Component.literal("各工艺单独估算。麻纤维、食物等辅料不能重复使用。").withStyle(ChatFormatting.GRAY));
        }
        if(id.equals("born_in_chaos_v1:pieceofdarkmetal")){
            var recipes=p.server.getRecipeManager();
            if(recipes.byKey(ResourceLocation.parse("expedition:dark_metal_pile_compacting")).isPresent()
                && recipes.byKey(ResourceLocation.parse("expedition:dark_metal_arc_smelting")).isPresent())
                p.sendSystemMessage(Component.literal("工作盆压堆后可查电弧炉工艺。按原配方每堆 9 片，现有余料够 "+
                    available/9+" 堆，余 "+available%9+" 片。实际以当前配方为准。"));
        }else if(grind==null && recipe==null && !FieldRation.WRAP.equals(id)){
            var message=YieldPreview.haul(p,id,available);
            if(message!=null)p.sendSystemMessage(message);
        }
    }
}
