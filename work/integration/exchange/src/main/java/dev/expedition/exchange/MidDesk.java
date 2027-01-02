package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import static net.minecraft.commands.Commands.literal;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.MidPlan.*;
import static dev.expedition.exchange.MidPlan.Way.*;

/** The common check and one branch are sufficient. Never mark a goal complete from inventory. */
final class MidDesk {
    private MidDesk(){}
    private static final String ROOT="path mid";
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var mid=literal("mid").executes(c->show(c.getSource().getPlayerOrException(),null,null));
        mid.then(literal("list").executes(c->show(c.getSource().getPlayerOrException(),null,null,false,null,true)));
        mid.then(literal("cancel").executes(c->MidCounter.cancel(c.getSource().getPlayerOrException())));
        for(var way:Way.values()){
            var page=route(way.key(),way,null);
            if(way==TRIP)for(var meal:FieldRation.values())page.then(route(meal.mode.key(),way,meal));
            mid.then(page);
        }
        return mid;
    }
    private static LiteralArgumentBuilder<CommandSourceStack> route(String key,Way way,FieldRation food){
        var page=literal(key).executes(c->show(c.getSource().getPlayerOrException(),way,food));
        page.then(literal("more").executes(c->show(c.getSource().getPlayerOrException(),way,food,false,null,true)));
        if(way==INDUSTRY||way==TRIP){
            var buy=literal("buy").executes(c->show(c.getSource().getPlayerOrException(),way,food,true,null));
            for(var good:MidSupply.Good.values())if(good.way==way)
                buy.then(literal(good.key()).executes(c->show(c.getSource().getPlayerOrException(),way,food,true,good)));
            page.then(buy);
        }
        return page;
    }
    private static String id(Way way){return FieldPath.BASE+way.goal;}

    static Set<Way> enabled(Catalog catalog,boolean meals){
        var works=catalog.nodes().stream().filter(n->n.id().equals("works")).findFirst().orElse(null);
        if(works==null || works.requirements().size()!=2 || !works.requirements().contains(List.of(id(BASE))))return Set.of();
        var enabled=EnumSet.of(BASE);
        for(var group:works.requirements())for(var way:List.of(INDUSTRY,ARCANA,TRIP))
            if(group.contains(id(way)) && (way!=TRIP || meals))enabled.add(way);
        return enabled.size()>1?enabled:Set.of();
    }

    static boolean available(ServerPlayer p){
        return FieldPath.available(p) && !enabled(Exchange.catalog(),Exchange.loaded.rations()).isEmpty();
    }

    static Set<String> pending(ServerPlayer p,Way way){
        var adv=p.server.getAdvancements().getAdvancement(ResourceLocation.parse(id(way)));
        if(adv==null || !way.matches(Arrays.stream(adv.getRequirements()).map(g->List.copyOf(Arrays.asList(g))).toList()))return null;
        for(String key:way.criteria){
            var criterion=adv.getCriteria().get(key);
            try{
                if(criterion==null || !MidGoal.agrees(key,criterion.serializeToJson().getAsJsonObject()))return null;
            }catch(RuntimeException custom){return null;}
        }
        var route=Trail.route(p,id(way));
        var missing=new HashSet<String>();
        for(var group:route.pending())missing.add(group.get(0));
        return missing;
    }

    static boolean commonPending(ServerPlayer p){
        if(!available(p))return false;
        var missing=pending(p,BASE);
        return missing!=null && !missing.isEmpty();
    }

    private static int show(ServerPlayer p,Way focus,FieldRation target){
        return show(p,focus,target,false,null);
    }
    private static int show(ServerPlayer p,Way focus,FieldRation target,boolean buy,MidSupply.Good good){
        return show(p,focus,target,buy,good,false);
    }
    private static int show(ServerPlayer p,Way focus,FieldRation target,boolean buy,MidSupply.Good good,boolean more){
        if(p instanceof net.minecraftforge.common.util.FakePlayer||p.isSpectator()||!p.isAlive()||p.isRemoved()
                ||!JourneyDesk.clearHands(p))return Exchange.fail(p,"请收好物品，关闭菜单后再核对工坊。");
        var todo=new EnumMap<Way,Set<String>>(Way.class);
        var active=enabled(Exchange.catalog(),Exchange.loaded.rations());
        if(focus==null && !more && !AdventureDesk.assists(p) && FieldPath.available(p) && !active.isEmpty()){
            var row=Component.literal("想做什么？");
            for(var way:Way.values())if(active.contains(way))row.append(action(switch(way){
                case BASE -> "织物与暗金属";
                case INDUSTRY -> "电子管与零件";
                case ARCANA -> "珍珠与宝石工台";
                case TRIP -> "行粮";
            },ROOT+" "+way.key()));
            p.sendSystemMessage(row.append(action("比较","path mid list")));
            return 1;
        }
        if(FieldPath.available(p))for(var way:active){
            var missing=pending(p,way);
            if(missing!=null)todo.put(way,missing);
        }
        if(todo.size()!=active.size() || !todo.containsKey(BASE) || todo.size()<2 || (focus!=null && !todo.containsKey(focus))){
            var line=Component.literal("该路线未启用或进度条件不匹配。");
            if(!Exchange.catalog().nodes().isEmpty())line.append(action("按原条件查看","rewards"));
            p.sendSystemMessage(line);
            return 0;
        }
        boolean complete=todo.get(BASE).isEmpty();
        boolean extra=todo.entrySet().stream().anyMatch(row->row.getKey()!=BASE && row.getValue().isEmpty());
        boolean needMeals=(focus==null || focus==TRIP) && todo.containsKey(TRIP) && todo.get(TRIP).contains("ration");
        var stock=MidProbe.read(p,needMeals);
        var plans=new EnumMap<Way,List<Quote>>(Way.class);
        todo.forEach((way,missing)->{
            if(focus==null || way==focus || way==BASE)plans.put(way,options(way,missing,stock,complete,target));
        });
        StudyView.care(p,stock.care().urgent(),Map.of(),stock.care().limited());
        if(buy)return MidCounter.show(p,stock,best(plans.get(focus)),todo.get(focus),complete,good);
        if(focus==null)overview(p,plans,complete,extra,stock);
        else if(more||todo.get(focus).isEmpty())detail(p,plans,focus,stock,complete,extra,todo.get(focus),target);
        else WorkshopDesk.show(p,stock,plans.get(focus),todo.get(focus),complete,extra,target);
        return 1;
    }

    private static MutableComponent link(Way way){
        return action(way.title,ROOT+" "+way.key());
    }
    static MutableComponent hover(MutableComponent line,Component info){
        return line.withStyle(s->s.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,info)));
    }
    static Component name(String key){
        if(MasterGoods.TAGS.containsKey(key))return Component.literal(MasterGoods.TAGS.get(key));
        if(TAGS.containsKey(key))return Component.literal(TAGS.get(key));
        var friendly=switch(key){
            case PRINT -> "制作组件蓝图";
            case LOOM -> "维度门织机";
            case FABRIC_ID -> "稳定织物";
            case DARK -> "暗金属锭";
            case THREAD -> "世界纤维";
            case PEARL_ID -> "裂隙珍珠";
            case HAND -> "手工";
            case PRESS_LINE -> "辊压机和工作盆";
            case MIX_LINE -> "加热搅拌";
            case BLUEPRINT -> "装配台和制作组件蓝图";
            default -> null;
        };
        if(friendly!=null || !key.contains(":"))return Component.literal(friendly==null?key:friendly);
        var stack=ForgeGuide.sample(key);
        return stack.isEmpty()?Component.literal(key):stack.getHoverName();
    }
    static MutableComponent bill(Map<String,Integer> amounts){
        if(amounts.containsKey(HEMP) && amounts.containsKey(FieldRation.WRAP)){
            amounts=new LinkedHashMap<>(amounts);
            amounts.merge(HEMP,amounts.remove(FieldRation.WRAP),Integer::sum);
        }
        var line=Component.empty();
        int i=0;
        for(var e:amounts.entrySet()){
            if(i++>0)line.append("、");
            line.append(name(e.getKey())).append("×"+e.getValue());
        }
        return line;
    }
    private static MutableComponent devices(Set<String> keys){
        var line=Component.empty();
        int i=0;
        for(String key:keys){
            if(i++>0)line.append("、");
            line.append(name(key));
        }
        return line;
    }
    private static MutableComponent state(Quote q){
        if(q.done())return Component.literal("已达成").withStyle(ChatFormatting.GREEN);
        if(q.prepared())return Component.literal(q.jobs().isEmpty()?"待操作":
                q.setup()==WorkFloor.Level.VERIFY?"料齐，核对工位":"可以备制").withStyle(ChatFormatting.AQUA);
        var text=Component.empty();
        if(!q.missing().isEmpty())text.append("缺 "+q.missing().size()+" 种材料");
        if(!q.equipment().isEmpty())text.append(" 待核 "+q.equipment().size()+" 项");
        if(q.blocked()&&q.equipment().isEmpty())text.append(q.setup()==WorkFloor.Level.PLACE?" 先摆放":" 调整工位");
        return text.withStyle(ChatFormatting.YELLOW);
    }
    static MutableComponent summary(Quote q){
        var info=Component.empty();
        if(!q.missing().isEmpty())info.append("还缺 ").append(bill(q.missing())).append("\n");
        if(!q.equipment().isEmpty())info.append("未见 ").append(devices(q.equipment())).append("\n");
        for(var job:q.jobs())info.append(name(job.station())).append(" → ").append(name(job.product()))
                .append(" ×"+(job.station().equals(MIX_LINE)?2:job.runs())+"\n");
        if(q.meal()!=null)info.append("吃一份 ").append(name(q.meal().item)).append("\n");
        for(String note:q.notes())info.append(note+"\n");
        return info.append("按随身普通材料和可见工具估算，未扣物品。");
    }

    private static void overview(ServerPlayer p,Map<Way,List<Quote>> plans,boolean base,boolean extra,Stock stock){
        var state=Exchange.rewardState(p,"works");
        boolean optional=state==Claims.Status.CLAIMED || state==Claims.Status.READY;
        var title=Component.literal(optional?"成熟工坊 · 其余可选":"成熟工坊 · 成熟产线加任选一条路线").withStyle(ChatFormatting.GOLD)
                .append(Exchange.rewardLink(p,"works"));
        p.sendSystemMessage(title);
        var quotes=plans.values().stream().map(MidPlan::best).toList();
        for(var q:quotes){
            var text=switch(q.way()){
                case BASE -> "织物 "+Math.min(stock.count(FABRIC_ID),4)+"/4"
                        +(stock.count(FABRIC_ID)>=4 && stock.biggestFabric()<4?"（需合堆）":"")+" · 暗金属锭 "+Math.min(stock.count(DARK),1)+"/1";
                case INDUSTRY -> "电子管与机械零件";
                case ARCANA -> "裂隙珍珠与宝石工台";
                case TRIP -> "布料、机壳与行粮";
            };
            if(q.done() && q.way()==BASE)text="成熟产线";
            var line=Component.empty().append(link(q.way())).append(" "+text+"  ").append(state(q));
            p.sendSystemMessage(hover(line,summary(q)));
        }
        if(optional){
            if(Exchange.reward("master")!=null)p.sendSystemMessage(StudyView.link(p,stock));
        }else if(state==Claims.Status.LOCKED && !(base && extra)){
            var suggested=suggest(quotes);
            var line=Component.literal("建议先看").append(link(suggested));
            if(extra)line.append(" 分支已达成，只差成熟产线。");
            else if(!base)line.append(" 稳定织物要合成一叠，与暗金属锭同时持有。");
            else line.append(" 成熟产线已登记，材料用掉也算。");
            p.sendSystemMessage(line);
            if(!base && !extra && suggested==BASE){
                var pair=closest(plans,stock);
                var hint=Component.literal("搭配").append(link(pair.way())).append(" 一起准备 · ").append(state(pair));
                p.sendSystemMessage(hover(hint,Component.literal("共用物料 ").append(bill(pair.total())).append("\n").append(summary(pair))));
            }
        }
        p.sendSystemMessage(Component.literal("各行独立估算。点名称看合并清单，悬停看缺口。").withStyle(ChatFormatting.GRAY));
    }

    private static void nextTools(ServerPlayer p,Quote q){
        boolean create=net.minecraftforge.fml.ModList.get().isLoaded("create");
        var links=Component.empty();
        switch(q.way()){
            case BASE -> {
                if(DepotDesk.enabled())links.append(action("基地配送","depot"));
            }
            case INDUSTRY -> {
                if(create){
                    if(q.jobs().stream().anyMatch(j->j.product().equals(TUBE_ID)))
                        links.append(action("做电子管","precision parts tube"));
                    for(var plate:List.of(IRON,STEEL)){
                        int n=q.missing().getOrDefault(plate,0);
                        if(n>0)links.append(action("补"+n+(plate.equals(IRON)?"块铁板":"块钢板"),
                                "precision parts "+(plate.equals(IRON)?"iron":"steel")+"_plate "+n));
                    }
                    if(links.getSiblings().isEmpty())links.append(action("后续装配","precision"));
                }
                if(Exchange.catalog().professions().contains("machinist"))links.append(action("看机械师","orders machinist"));
            }
            case ARCANA -> {
                if(ShelfGuide.available(p))links.append(action("附魔备料","shelves"));
                if(ForgeGuide.available(p))links.append(action("以太备料","forge"));
            }
            case TRIP -> {
                if(create && q.jobs().stream().anyMatch(j->j.product().equals(CASING)))
                    links.append(action("做黄铜机壳","precision parts brass"));
                if(BrewDesk.enabled() && q.meal()!=null)links.append(BrewDesk.link(q.meal().mode,false));
                if(q.meal()==null && Exchange.loaded.departure().enabled()){
                    var live=WorkshopFlow.active(p);
                    links.append(action("出发清单",live==null?"trip":TripCrew.key(live.mode(),live.extended())));
                }
            }
        }
        if(!links.getSiblings().isEmpty())p.sendSystemMessage(links);
    }

    static String method(Quote q){
        var labels=new ArrayList<String>();
        for(var job:q.jobs()){
            switch(job.product()){
                case IRON_ID, STEEL_ID -> {
                    String metal=job.product().equals(IRON_ID)?"铁":"钢";
                    boolean scrap=job.bill().keySet().stream().anyMatch(id->id.contains("nugget"));
                    labels.add(metal+(scrap?"粒":"板")+switch(job.station()){
                        case CRAFTER -> "动力";
                        case BLUEPRINT -> "蓝图";
                        default -> "手作";
                    });
                }
                case TUBE_ID -> labels.add("手制电子管");
                case PEARL_ID -> labels.add("织珍珠");
                case CLOTH_ID -> labels.add("制布");
                case PRINT -> labels.add("自制蓝图");
                case HEAP -> labels.add(job.station().equals(PRESS_LINE)?"压堆":"手作堆");
                case FABRIC_ID -> labels.add(job.station().equals(LOOM)?"织":"压");
                case DARK -> labels.add(job.station().equals(BENCH)?"粒":"炼");
                case CUTTER -> labels.add("切割台");
                case SALVAGE -> labels.add("回收台");
                case CASING -> labels.add(job.bill().containsKey("#forge:stripped_logs")?"原木":"去皮木");
                default -> {
                    if(q.meal()!=null && job.product().equals(q.meal().item))labels.add(job.station().equals(HAND)?"手制":"搅拌");
                }
            }
        }
        return labels.isEmpty()?(q.total().isEmpty()?"核对成品":"直接备成品"):String.join("·",labels);
    }

    private static void detail(ServerPlayer p,Map<Way,List<Quote>> plans,Way way,Stock stock,boolean complete,boolean extra,Set<String> pending,FieldRation target){
        var choices=plans.get(way);
        var q=best(choices);
        var title=Component.literal(way.title+" · "+q.earned()+"/"+q.size()+"  ").withStyle(ChatFormatting.GOLD)
                .append(state(q)).append(action("路线比较",ROOT)).append(Exchange.rewardLink(p,"works"));
        if(!q.done())title.append(action("下一步",WorkshopDesk.path(way,target)));
        p.sendSystemMessage(title);
        if(q.done()){
            p.sendSystemMessage(Component.literal("本项已经登记，不必重做。"));
            if(!complete)p.sendSystemMessage(Component.literal("接下来凑齐成熟产线。").append(link(BASE)));
            else if(extra&&Exchange.reward("master")!=null)p.sendSystemMessage(StudyView.link(p,stock));
            nextTools(p,q);
            return;
        }
        if(way!=BASE && extra)p.sendSystemMessage(Component.literal("已有其他分支达成。下面是可选做法，不会多发补给。"));
        if(way==BASE&&(stock.count(FABRIC_ID)<4||!stock.has(DARK)))
            p.sendSystemMessage(Component.literal("先把 4 个稳定织物放在一格，再把 1 个暗金属锭拿到背包。"));
        MidView.steps(p,stock,q,pending,complete);
        MidCounter.hint(p,stock,q,pending,complete);
        if(q.meal()!=null){
            boolean ready=stock.has(q.meal().item);
            var eat=ready?WorkshopFlow.eat(p,q.meal()):Component.literal("备好后吃一份 ").append(name(q.meal().item))
                .append(" · "+q.meal().label).append(action("做法","food "+q.meal().mode.key()));
            if(!ready && Exchange.loaded.departure().enabled())eat.append(action("出发","trip "+q.meal().mode.key()));
            p.sendSystemMessage(eat);
        }
        if(way==TRIP && q.meal()!=null){
            var choose=Component.literal("按目的地选行粮");
            for(var meal:FieldRation.values())if(stock.edible().contains(meal))
                choose.append(action(meal.mode.title,ROOT+" trip "+meal.mode.key()));
            p.sendSystemMessage(choose);
        }
        for(String note:q.notes())p.sendSystemMessage(Component.literal(note).withStyle(ChatFormatting.YELLOW));
        if(!q.total().isEmpty())p.sendSystemMessage(Component.literal("本项备料 ").append(bill(q.total())));
        if(!q.missing().isEmpty())p.sendSystemMessage(Component.literal("本项还缺 ").append(bill(q.missing())).withStyle(ChatFormatting.YELLOW));
        if(!q.equipment().isEmpty())p.sendSystemMessage(Component.literal("未见 ").append(devices(q.equipment())));
        var alt=Component.literal("其他做法");
        int alternatives=0;
        var methods=new HashSet<String>();
        methods.add(method(q));
        for(var other:choices){
            if(alternatives>=3)break;
            if(other==q)continue;
            if(other.meal()!=q.meal() || other.jobs().isEmpty())continue;
            String label=method(other);
            if(label.isEmpty() || !methods.add(label))continue;
            alternatives++;
            alt.append(hover(Component.literal(" ["+label+"]").withStyle(other.prepared()?ChatFormatting.GREEN:ChatFormatting.AQUA),
                Component.literal("本项备料 ").append(bill(other.total())).append("\n").append(state(other)).append("\n").append(summary(other)).append(MidView.locations(stock,other))));
        }
        if(alternatives>0)p.sendSystemMessage(alt);
        if(way!=BASE && !complete){
            var joint=together(plans.get(BASE),choices,stock);
            var text=Component.literal("合并择优（含成熟产线）· ").append(state(joint));
            var info=Component.literal("合并备料 ").append(bill(joint.total())).append("\n").append(summary(joint));
            p.sendSystemMessage(hover(text,info).append(link(BASE)));
        }
        if(way==BASE){
            p.sendSystemMessage(Component.literal("世界纤维可留意维度门原生地牢箱，暗金属碎片可留意唤骨者掉落。均非必得。")
                    .withStyle(ChatFormatting.GRAY));
            if(Exchange.catalog().professions().contains("outfitter")){
                var reserve=MidReserve.read(p);
                p.sendSystemMessage(Component.literal("交易前建议留稳定织物 "+reserve.fabric()+"、世界纤维 "+reserve.threads()+"，只计主背包。")
                        .append(action("查皮肤商","orders outfitter")));
            }
        }
        nextTools(p,q);
        var end=Component.literal("按随身与各方向 4 格内已加载工位估算，未查机内库存和后续供能。").withStyle(ChatFormatting.GRAY);
        if(way!=BASE && DepotDesk.enabled())end.append(action("基地配送","depot"));
        p.sendSystemMessage(end);
    }
}
