package dev.expedition.exchange;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.fml.ModList;

import static dev.expedition.exchange.FirstSteps.*;
import static dev.expedition.exchange.SurvivalFlow.recorded;
import static dev.expedition.exchange.FirstSteps.Good.*;
import static dev.expedition.exchange.Exchange.action;
import static net.minecraft.commands.Commands.literal;

/** Voluntary first outing. No task state, reward writes, or dependency on a running portal service. */
final class FirstDesk {
    private FirstDesk(){}
    private static final String VISIT=FieldPath.BASE+"early_expedition";
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("start").executes(c->show(c.getSource().getPlayerOrException(),"auto"));
        root.then(ReturnDesk.commands(false)).then(SpendDesk.commands());
        var kit=literal("kit").executes(c->show(c.getSource().getPlayerOrException(),"kit"));
        for(String id:new String[]{"craft","field"})
            kit.then(literal(id).executes(c->show(c.getSource().getPlayerOrException(),"kit",id)));
        root.then(kit);
        for(String key:new String[]{"craft","camp","door"})
            root.then(literal(key).executes(c->show(c.getSource().getPlayerOrException(),key)));
        return root;
    }
    static boolean enabled(ServerPlayer p){
        return Exchange.loaded.firstSteps().enabled() && FieldPath.available(p);
    }
    static boolean useful(ServerPlayer p,Catalog.Node n){
        return (n.id().equals("field")||n.id().equals("craft")) && enabled(p)
            && (!use(n.gear().item()).isEmpty()||!use(n.materials().item()).isEmpty());
    }
    private static boolean recipe(ServerPlayer p,String id){
        return p.server.getRecipeManager().byKey(ResourceLocation.parse(id)).isPresent();
    }
    private static boolean bridge(ServerPlayer p){
        return ModList.get().isLoaded("expedition_bridge") &&
            p.server.getAdvancements().getAdvancement(ResourceLocation.parse(VISIT))!=null;
    }
    private static boolean pocket(ServerPlayer p){
        return p.level().dimension().location().toString().equals("dimdoors:dungeon_pockets");
    }
    static boolean defer(ServerPlayer p,Catalog.Node node){
        return node.id().equals("field")&&enabled(p)&&!bridge(p);
    }
    private static Hint camp(ServerPlayer p,Bag b,Trail.Route hearth){
        boolean light=recorded(hearth,"light")||b.has(HOME_LIGHT);
        return settle(b,light,recorded(hearth,"meal"),light||DepartureLights.torch(p));
    }
    private static Hint craft(ServerPlayer p,Bag b,Trail.Route route){
        return workshop(b,recorded(route,"fiber"),recorded(route,"alloy"),recipe(p,"create:crafting/materials/andesite_alloy"));
    }
    static MutableComponent home(ServerPlayer p,Catalog.Stage stage,Growth.Milestone next,Trail.Route task){
        if(!enabled(p))return null;
        if(pocket(p))return Component.literal("先记住出口，留好返程的路。").append(action("看退路","start door"));
        if(JourneyDesk.active(p))return JourneyDesk.onRoad();
        if(p.level().dimension()!=Level.OVERWORLD)return null;
        boolean entered=Exchange.done(p,VISIT),started=next!=null&&next.started();
        if(entered && stage==Catalog.Stage.EARLY && !started && !Exchange.done(p,FieldPath.BASE+"early_crafting")){
            var b=FirstBag.read(p,false);
            if(b.n(PIECE)>=9&&recipe(p,"born_in_chaos_v1:pileof_dark_metal_d"))
                return Component.literal("带回的暗金属碎片能在工作台摆满九格，做成一堆。").append(action("整理收获",ReturnDesk.BAG));
        }
        if(!introductory(stage,entered,started,task))return null;
        var hearth=Trail.route(p,FieldPath.BASE+"hearth");
        if(stage==Catalog.Stage.START&&!hearth.finished()){
            var hint=camp(p,FirstBag.read(p,true),hearth);
            return Component.literal(hint.title()+" · "+hint.detail()).append(action("落脚","start camp"));
        }
        var hand=Trail.route(p,FieldPath.BASE+"handwork");
        if(stage==Catalog.Stage.START && hand.total()>0&&!hand.finished()){
            var hint=craft(p,FirstBag.read(p,false),hand);
            return Component.literal("工坊起步 · "+hint.title()).append(action("看做法","start craft"))
                .append(bridge(p)?action("先去探索","start door"):Component.empty());
        }
        if(bridge(p) && Exchange.rewardState(p,"field")==Claims.Status.LOCKED)
            return Component.literal("想去地牢？先看看随身带了什么。").append(action("进门准备","start door"));
        return null;
    }
    private static int show(ServerPlayer p,String key){return show(p,key,"");}
    private static int show(ServerPlayer p,String key,String focus){
        if(!enabled(p))return Exchange.fail(p,"当前未启用起步建议。");
        boolean live=JourneyDesk.active(p);
        if(key.equals("auto")){
            var kit=SurvivalFlow.readyKit(Exchange.rewardState(p,"field"),Exchange.rewardState(p,"craft"));
            var choice=SurvivalFlow.home(pocket(p),live,Trail.route(p,FieldPath.BASE+"hearth"),
                Trail.route(p,FieldPath.BASE+"handwork"),!kit.isEmpty(),
                bridge(p),Exchange.done(p,VISIT));
            switch(choice){
                case TRIP -> {p.sendSystemMessage(JourneyDesk.onRoad());return 1;}
                case CLAIM -> {key="kit";focus=kit;}
                case FREE -> {
                    var row=Component.literal("起步已完成。").append(action("整理背包",ReturnDesk.BAG));
                    if(Exchange.loaded.departure().enabled())row.append(action("准备出发","trip"));
                    p.sendSystemMessage(row.append(action("回看落脚","start camp")).append(action("首页","")));
                    return 1;
                }
                case POCKET,DOOR -> key="door";
                case CAMP -> key="camp";
                case CRAFT -> key="craft";
            }
        }
        if(key.equals("camp")&&pocket(p))key="door";
        var b=FirstBag.read(p,!pocket(p)&&(key.equals("camp")||key.equals("door")));
        var title=Component.literal(switch(key){
            case "craft" -> "工坊起步";
            case "door" -> pocket(p)?"地牢里的退路":"进门准备 · 仅供参考";
            case "kit" -> "补给用途";
            default -> "落脚";
        }).withStyle(ChatFormatting.GOLD);
        if(!key.equals("camp")&&!pocket(p)&&!live)title.append(action("落脚","start camp"));
        if(!key.equals("craft")&&!pocket(p)&&!live&&Trail.route(p,FieldPath.BASE+"handwork").total()>0)
            title.append(action("工坊","start craft"));
        if((!key.equals("kit")||!focus.isEmpty())&&(Exchange.reward("craft")!=null||Exchange.reward("field")!=null))
            title.append(action("全部补给","start kit"));
        if(!key.equals("door")&&(pocket(p)||bridge(p)&&!live))title.append(action(pocket(p)?"退路":"进门","start door"));
        if(live)title.append(action("途中余量","trip status"));
        else if(!pocket(p))title.append(action("整理",ReturnDesk.BAG));
        p.sendSystemMessage(title.append(action("首页","")));
        switch(key){
            case "craft" -> workshopPage(p,b);
            case "door" -> doorPage(p,b);
            case "kit" -> kit(p,b,focus);
            default -> {
                var route=Trail.route(p,FieldPath.BASE+"hearth");
                tip(p,camp(p,b,route));
                p.sendSystemMessage(Component.literal("手记 · "+(recorded(route,"light")?"照明已记":"待记普通火把或灯笼")
                    +" · "+(recorded(route,"meal")?"口粮已记":"待记面包等口粮")).append(action("生活手记","path")));
                line(p,"随身照明 "+b.n(LIGHT)+" · 旅粮 "+b.n(MEAL)+" · "+stations(b));
            }
        }
        return 1;
    }
    private static String stations(Bag b){
        var items=new java.util.StringJoiner(" · ");
        if(b.has(BENCH))items.add("附近有工作台");
        else if(b.has(CARRIED_BENCH))items.add("随身有工作台");
        if(b.has(FURNACE))items.add("附近有熔炉");
        else if(b.has(CARRIED_FURNACE))items.add("随身有熔炉");
        return items.length()==0?"未见工作台或熔炉":items.toString();
    }
    private static void line(ServerPlayer p,String s){p.sendSystemMessage(Component.literal(s));}
    private static void tip(ServerPlayer p,Hint h){
        p.sendSystemMessage(Component.literal(h.title()).withStyle(ChatFormatting.YELLOW)
            .append(Component.literal(" · "+h.detail()).withStyle(ChatFormatting.WHITE)));
    }
    private static void workshopPage(ServerPlayer p,Bag b){
        var hand=Trail.route(p,FieldPath.BASE+"handwork");
        if(hand.total()>0){
            if(!hand.finished())tip(p,craft(p,b,hand));
            p.sendSystemMessage(Component.literal(SurvivalFlow.craftStatus(b,hand)).append(action("手记","path")));
        }else line(p,"当前未启用工坊起步手记。");
        if(hand.finished()||b.has(PIECE)||b.has(PILE)||b.has(INGOT))dark(p,b);
        rewardStep(p,"craft");
    }
    private static void rewardStep(ServerPlayer p,String id){
        var state=Exchange.rewardState(p,id);
        if(state==Claims.Status.READY||state==Claims.Status.INVALID)
            p.sendSystemMessage(Component.literal(Exchange.reward(id).title()).append(Exchange.rewardLink(p,id)));
        else if(state==Claims.Status.CLAIMED&&useful(p,Exchange.reward(id)))
            p.sendSystemMessage(Component.literal("已选补给").append(action("怎么用","start kit "+id)));
    }
    private static void doorPage(ServerPlayer p,Bag b){
        var r=Exchange.loaded.firstSteps();
        tip(p,pocket(p)?inside(b,r):door(b,r,b.n(LIGHT)>=r.lights()||DepartureLights.torch(p)));
        if(pocket(p)){
            if(bridge(p))rewardStep(p,"field");
            return;
        }
        var counts=Component.empty();
        count(counts,"照明",b.n(LIGHT),r.lights());
        count(counts,"旅粮",b.n(MEAL),r.meals());
        count(counts,"垫脚",b.n(BLOCK),r.blocks());
        count(counts,"空格",b.n(SPACE),r.slots());
        p.sendSystemMessage(counts.append(action("重查","start door")));
        var note=Component.literal("背包与副手的常规物资，空格只算主背包。");
        if(Exchange.loaded.departure().enabled()&&!JourneyDesk.active(p))note.append(action("选目的地","trip"));
        p.sendSystemMessage(note);
        if(bridge(p)){
            if(!Exchange.done(p,VISIT))line(p,"先选低阶门，首次进入探索门才登记。奖励门和落入边狱不计。");
            else rewardStep(p,"field");
        }
    }
    private static void count(MutableComponent row,String label,int have,int want){
        row.append(Component.literal(label+" "+have+"/"+want+"  ").withStyle(have>=want?ChatFormatting.GREEN:ChatFormatting.YELLOW));
    }
    private static void dark(ServerPlayer p,Bag b){
        if(!bridge(p)&&!b.has(PIECE)&&!b.has(PILE)&&!b.has(INGOT))return;
        var text=metal(b,Exchange.done(p,VISIT),Exchange.done(p,FieldPath.BASE+"mid_processing"),
            recipe(p,"born_in_chaos_v1:pileof_dark_metal_d"),recipe(p,"born_in_chaos_v1:dark_metalngot_k"));
        if(!text.isEmpty())line(p,text);
    }
    private static void kit(ServerPlayer p,Bag b,String focus){
        boolean shown=false;
        for(String id:new String[]{"craft","field"}){
            var n=Exchange.reward(id);
            if(n==null||!useful(p,n)||!focus.isEmpty()&&!focus.equals(id))continue;
            var state=Exchange.rewardState(p,id);
            if(defer(p,n)&&state==Claims.Status.LOCKED)continue;
            shown=true;
            var chosen=state==Claims.Status.CLAIMED?Exchange.ledger(p).getCompound(Claims.KEY).getString(id):"";
            var row=Component.literal(n.title()+" ").withStyle(ChatFormatting.GOLD);
            if(state==Claims.Status.CLAIMED)row.append("已领");
            else row.append(Exchange.rewardLink(p,id));
            if(state==Claims.Status.READY||state==Claims.Status.LOCKED)row.append(" · 二选一");
            p.sendSystemMessage(row);
            if(state==Claims.Status.INVALID)continue;
            for(var pick:new String[]{"gear","materials"}){
                if(!SurvivalFlow.showReward(focus,id,state,chosen,pick))continue;
                var reward=n.reward(pick);
                String item=reward.item(),hint=use(item);
                if(hint.isEmpty())continue;
                int count=switch(item){
                    case "create:goggles" -> b.n(GOGGLES);
                    case "minecraft:shield" -> b.n(SHIELD);
                    case "create:brass_ingot" -> b.n(BRASS);
                    case "immersiveengineering:hemp_fabric" -> b.n(CLOTH);
                    default -> 0;
                };
                if(item.equals("create:brass_ingot")&&recipe(p,"create:item_application/brass_casing_from_log"))
                    hint=(b.has(STRIPPED)?"放下去皮原木":"给原木去皮")+"，拿一锭黄铜右击它做机壳。";
                if(item.equals("immersiveengineering:hemp_fabric")&&recipe(p,"expedition:library_cloth"))
                    hint="一块布配三张纸，在工作盆里压成书。随身纸 "+b.n(PAPER)+"。";
                p.sendSystemMessage(Component.literal("随身 "+count+" · ").append(Exchange.stack(reward).getHoverName()).append(" · "+hint));
            }
        }
        if(!shown)line(p,"当前没有对应的起步补给。");
        if(!focus.isEmpty())return;
        dark(p,b);
        if(b.has(BLANK)&&recipe(p,"expedition:sigil_unnaming_mixing"))
            line(p,"符石坯片 "+b.n(BLANK)+"/6 · 留到六片，配三枚燧石，加热搅拌出七枚除名符石。");
        var provision=Trail.route(p,FieldPath.BASE+"provision");
        if(provision.total()>0&&!provision.finished())
            p.sendSystemMessage(Component.literal("拿过黄铜机壳和坚韧布料，再吃一份远征行粮，可记下远行前夜。").append(action("手记","path")));
    }
}
