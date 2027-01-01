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
import static dev.expedition.exchange.FirstSteps.Good.*;
import static dev.expedition.exchange.Exchange.action;
import static net.minecraft.commands.Commands.literal;

/** Voluntary first outing. No task state, reward writes, or dependency on a running portal service. */
final class FirstDesk {
    private FirstDesk(){}
    private static final String VISIT=FieldPath.BASE+"early_expedition";
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("start").executes(c->show(c.getSource().getPlayerOrException(),"camp"));
        root.then(ReturnDesk.commands(false)).then(SpendDesk.commands());
        for(String key:new String[]{"craft","kit","door"})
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
    private static boolean recorded(Trail.Route route,String key){
        return route.total()>0 && route.pending().stream().noneMatch(row->row.contains(key));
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
        if(!enabled(p)||p.level().dimension()!=Level.OVERWORLD)return null;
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
            return Component.literal(hint.title()+" · "+hint.detail()).append(action("落脚","start"));
        }
        var hand=Trail.route(p,FieldPath.BASE+"handwork");
        if(stage==Catalog.Stage.START && hand.total()>0&&!hand.finished()){
            var hint=craft(p,FirstBag.read(p,false),hand);
            return Component.literal("工坊起步 · "+hint.title()).append(action("看做法","start craft"))
                .append(action("先去探索","start door"));
        }
        if(bridge(p) && Exchange.rewardState(p,"field")==Claims.Status.LOCKED)
            return Component.literal("想去地牢？先看看随身带了什么。").append(action("进门准备","start door")).append(action("补给用途","start kit"));
        return null;
    }
    private static int show(ServerPlayer p,String key){
        if(!enabled(p))return Exchange.fail(p,"当前未启用起步建议。");
        if(key.equals("camp")&&pocket(p))key="door";
        var b=FirstBag.read(p,!pocket(p)&&(key.equals("camp")||key.equals("door")));
        var title=Component.literal(switch(key){
            case "craft" -> "工坊起步";
            case "door" -> pocket(p)?"地牢里的退路":"进门准备 · 仅供参考";
            case "kit" -> "补给用途";
            default -> "落脚";
        }).withStyle(ChatFormatting.GOLD);
        if(!key.equals("camp")&&!pocket(p))title.append(action("落脚","start"));
        if(!key.equals("craft")&&Trail.route(p,FieldPath.BASE+"handwork").total()>0)title.append(action("工坊","start craft"));
        if(!key.equals("kit"))title.append(action("补给","start kit"));
        if(!key.equals("door"))title.append(action(pocket(p)?"退路":"进门","start door"));
        if(!pocket(p))title.append(action("整理",ReturnDesk.BAG));
        p.sendSystemMessage(title.append(action("首页","")));
        switch(key){
            case "craft" -> workshopPage(p,b);
            case "door" -> doorPage(p,b);
            case "kit" -> kit(p,b);
            default -> {
                var route=Trail.route(p,FieldPath.BASE+"hearth");
                tip(p,camp(p,b,route));
                p.sendSystemMessage(Component.literal("手记 · "+(recorded(route,"light")?"照明已记":"待记普通火把或灯笼")
                    +" · "+(recorded(route,"meal")?"口粮已记":"待记面包等口粮")).append(action("生活手记","path")));
                line(p,"随身照明 "+b.n(LIGHT)+" · 旅粮 "+b.n(MEAL)+" · "+stations(b));
                if(!route.finished())line(p,"天黑前封好落脚处，照亮入口，记下坐标。工坊和探索可以任选。");
            }
        }
        return 1;
    }
    private static String stations(Bag b){
        if(b.has(BENCH))return b.has(FURNACE)?"附近或随身有工作台和熔炉":"附近或随身有工作台";
        return b.has(FURNACE)?"附近或随身有熔炉":"未见工作台或熔炉";
    }
    private static void line(ServerPlayer p,String s){p.sendSystemMessage(Component.literal(s));}
    private static void tip(ServerPlayer p,Hint h){
        p.sendSystemMessage(Component.literal(h.title()).withStyle(ChatFormatting.YELLOW)
            .append(Component.literal(" · "+h.detail()).withStyle(ChatFormatting.WHITE)));
    }
    private static void workshopPage(ServerPlayer p,Bag b){
        var hand=Trail.route(p,FieldPath.BASE+"handwork");
        if(hand.total()>0){
            line(p,"从田里到工坊 · "+(recorded(hand,"fiber")?"纤维已记":"待取工业大麻纤维")+" · "+(recorded(hand,"alloy")?"合金已记":"待取安山合金"));
            if(!hand.finished())tip(p,craft(p,b,hand));
        }
        dark(p,b);
        var craft=Exchange.reward("craft");
        if(craft!=null){
            boolean linked=craft.requirements().stream().anyMatch(g->g.contains(hand.id())&&g.contains(FieldPath.BASE+"early_crafting"));
            p.sendSystemMessage(Component.literal(linked?"从田里到工坊、初次工业加工任选其一，共用一份。":craft.title()).append(Exchange.rewardLink(p,"craft")));
        }
    }
    private static void doorPage(ServerPlayer p,Bag b){
        var r=Exchange.loaded.firstSteps();
        var counts=Component.empty();
        count(counts,"照明",b.n(LIGHT),r.lights());
        count(counts,"旅粮",b.n(MEAL),r.meals());
        count(counts,"垫脚",b.n(BLOCK),r.blocks());
        count(counts,"空格",b.n(SPACE),r.slots());
        p.sendSystemMessage(counts);
        tip(p,pocket(p)?inside(b,r):door(b,r,b.n(LIGHT)>=r.lights()||DepartureLights.torch(p)));
        line(p,"只算背包与副手的常规物资，空格只算主背包。"+(pocket(p)?"":"可带镐和盾，优先选低阶门。"));
        if(Exchange.done(p,VISIT)){
            p.sendSystemMessage(Component.literal("首次探索已记。").append(Exchange.rewardLink(p,"field")));
        }else if(bridge(p)){
            line(p,"首次通过探索门落地才登记。奖励门和落入边狱不计。入口以当前世界设置为准。");
        }else line(p,"当前缺少首次探索登记支持，可先在地面发展。");
        var links=Component.empty().append(action("重新检查","start door"));
        if(Exchange.loaded.departure().enabled())links.append(action("按目的地细查","trip"));
        p.sendSystemMessage(links);
    }
    private static void count(MutableComponent row,String label,int have,int want){
        row.append(Component.literal(label+" "+have+"/"+want+"  ").withStyle(have>=want?ChatFormatting.GREEN:ChatFormatting.YELLOW));
    }
    private static void dark(ServerPlayer p,Bag b){
        var text=metal(b,Exchange.done(p,VISIT),Exchange.done(p,FieldPath.BASE+"mid_processing"),
            recipe(p,"born_in_chaos_v1:pileof_dark_metal_d"),recipe(p,"born_in_chaos_v1:dark_metalngot_k"));
        if(!text.isEmpty())line(p,text);
    }
    private static void kit(ServerPlayer p,Bag b){
        if(Exchange.reward("craft")==null&&Exchange.reward("field")==null)line(p,"当前未启用二选一补给。");
        for(String id:new String[]{"craft","field"}){
            var n=Exchange.reward(id);
            if(n==null||!useful(p,n))continue;
            var state=Exchange.rewardState(p,id);
            var row=Component.literal(n.title()+" ").withStyle(ChatFormatting.GOLD).append(Exchange.rewardLink(p,id));
            if(state==Claims.Status.CLAIMED){
                var pick=Exchange.ledger(p).getCompound(Claims.KEY).getString(id);
                row.append(" · ").append(Exchange.stack(n.reward(pick)).getHoverName());
            }else if(state==Claims.Status.READY||state==Claims.Status.LOCKED)row.append(" · 二选一");
            p.sendSystemMessage(row);
            for(var reward:new Catalog.Bundle[]{n.gear(),n.materials()}){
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
        dark(p,b);
        if(b.has(BLANK)&&recipe(p,"expedition:sigil_unnaming_mixing"))
            line(p,"符石坯片 "+b.n(BLANK)+"/6 · 留到六片，配三枚燧石，加热搅拌出七枚除名符石。");
        var provision=Trail.route(p,FieldPath.BASE+"provision");
        if(provision.total()>0&&!provision.finished())
            p.sendSystemMessage(Component.literal("拿过黄铜机壳和坚韧布料，再吃一份远征行粮，可记下远行前夜。").append(action("手记","path")));
    }
}
