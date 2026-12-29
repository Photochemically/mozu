package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import static net.minecraft.commands.Commands.*;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.FactoryPlan.*;

/** Player-facing stock and cost comparison. Nothing is removed, crafted or reserved by a query. */
final class FactoryDesk {
    private FactoryDesk(){}
    private record Target(String key,String label,String item){}
    private static final List<Target> PARTS=List.of(
        new Target("tube","机械动力电子管",TUBE),new Target("vacuum","沉浸工程真空管",VACUUM),
        new Target("advanced","高级电子元件",ADV),new Target("whisk","搅拌头",WHISK),
        new Target("andesite","安山机壳",CASINGS.get(0)),new Target("brass","黄铜机壳",CASINGS.get(1)),
        new Target("copper","铜机壳",CASINGS.get(2)),new Target("wire","铜线",WIRE));
    private static final List<String> ORDERS=List.of("gearbox","mechanical_crafter","item_vault","mechanical_mixer",
        "mechanical_arm","goggles","wrench","brass_funnel","polished_rose_quartz","iron_sheet","brass_sheet",
        "andesite_casing","electron_tube");
    private static final String ROOT="precision parts";
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("parts").executes(c->menu(c.getSource().getPlayerOrException()));
        for(var part:PARTS)root.then(target(part.key(),part.item()));
        for(var metal:METALS)root.then(target(metal+"_plate",plate(metal)));
        for(var shelf:List.of("rectifier","library"))
            root.then(literal(shelf).executes(c->shelf(c.getSource().getPlayerOrException(),shelf)));
        var order=literal("order");
        for(var product:ORDERS)order.then(literal(product).executes(c->order(c.getSource().getPlayerOrException(),C+product)));
        return root.then(order);
    }
    private static LiteralArgumentBuilder<CommandSourceStack> target(String key,String id){
        return literal(key).executes(c->target(c.getSource().getPlayerOrException(),id,1))
            .then(argument("count",IntegerArgumentType.integer(1,256)).executes(c->
                target(c.getSource().getPlayerOrException(),id,IntegerArgumentType.getInteger(c,"count"))));
    }
    private static int menu(ServerPlayer p){
        p.sendSystemMessage(Component.literal("工坊备料 · 点击查一件，可在指令末尾加数量（1～256）。"));
        var links=Component.empty();
        for(var part:PARTS)links.append(action(part.label(),ROOT+" "+part.key()));
        p.sendSystemMessage(links);
        var metals=Component.literal("通用板材");
        for(var m:METALS)metals.append(action(name(plate(m)),ROOT+" "+m+"_plate"));
        p.sendSystemMessage(metals);
        p.sendSystemMessage(Component.literal("职业房商品点「算加工」比较整单。").append(action("看委托","orders machinist"))
            .append(action("电工","orders electrician")).append(action("工程师","orders engineer")));
        return 1;
    }
    private static Component name(String id){
        String text=switch(id){
            case TUBE->"机械动力电子管";
            case VACUUM->"沉浸工程真空管";
            case TIMBER->"去皮原木或去皮木";
            case "#forge:stripped_logs"->"去皮原木";
            case "#forge:stripped_wood"->"去皮木";
            case "#forge:plates/iron"->"通用铁板";
            case "#forge:plates/copper"->"通用铜板";
            case "#forge:plates/gold"->"通用金板";
            case "#forge:plates/brass"->"黄铜板";
            case "#forge:plates/nickel"->"镍板";
            case "#forge:plates/steel"->"钢板";
            case "#forge:wires/aluminum"->"铝线";
            case "#forge:plates/plastic"->"塑料板";
            case "#forge:dusts/redstone"->"红石粉";
            case "#forge:gems/quartz"->"石英";
            case GLASS->"玻璃";
            default->null;
        };
        if(text!=null)return Component.literal(text);
        var item=ForgeGuide.sample(id);
        return item.isEmpty()?Component.literal(id):item.getHoverName();
    }
    private static Map<String,Integer> contents(List<ItemStack> bag,List<Integer> used){
        var inventory=new TreeMap<String,Integer>();
        for(int i=0;i<bag.size();i++){
            var s=bag.get(i);
            if(!WorkshopPrices.plain(s) || s.getCount()>s.getMaxStackSize()
                    || !ItemStack.isSameItemSameTags(s,ForgeGuide.sample(CareerOrders.id(s))))continue;
            int n=s.getCount()-(used==null?0:used.get(i));
            if(n>0)inventory.merge(CareerOrders.id(s),n,Integer::sum);
        }
        return inventory;
    }
    private static MutableComponent items(Map<String,Integer> counts){
        var line=Component.empty();
        counts.forEach((key,count)->line.append("  ").append(name(key)).append(" ×"+count));
        return line;
    }
    private static Component summary(String title,Bill bill){
        var more=Component.literal("按以下顺序补制，每行工艺任选一种。");
        for(var step:bill.jobs()){
            var methods=new StringJoiner(" 或 ");
            for(var way:step.rule().ways())methods.add(way.cost(step.runs()));
            more.append("\n").append(name(step.product())).append(" ×"+step.runs()*step.rule().output()+
                (step.spare()>0?"（余 "+step.spare()+"）":"")+" · "+step.runs()+" 批 · "+methods);
            more.append("\n  用");
            for(var feed:step.rule().inputs())more.append(" ").append(name(feed.item())).append(" ×"+feed.amount()*step.runs());
        }
        if(!bill.consumed().isEmpty())more.append("\n用到背包").append(items(new TreeMap<>(bill.consumed())));
        more.append("\n仅按原料试算，未查机器、模具、工具耐久和加热条件。");
        var miss=new LinkedHashMap<String,Integer>();
        bill.raw().forEach((k,v)->{if(v.missing()>0)miss.put(k,v.missing());});
        var line=Component.literal(title+" · ");
        if(bill.jobs().isEmpty()){
            if(miss.isEmpty())return line.append("背包已有");
            return line.append("还需").append(items(miss));
        }
        line.append(Component.literal("["+bill.jobs().size()+" 道工序]").withStyle(s->s.withColor(ChatFormatting.AQUA)
            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,more))));
        if(miss.isEmpty())line.append(Component.literal(" 原料齐备").withStyle(ChatFormatting.GREEN));
        else line.append(" 还需").append(items(miss));
        return line;
    }
    private static int show(ServerPlayer p,FactoryRecipes recipes,String label,Map<String,Integer> need,Map<String,Integer> bag){
        var ordinary=plan(need,bag,recipes,false);
        p.sendSystemMessage(summary(label,ordinary));
        if(need.containsKey(TUBE) || need.containsKey(WHISK)){
            var alternate=plan(need,bag,recipes,true);
            if(!alternate.equals(ordinary))p.sendSystemMessage(summary(label+"（铁粒蓝图）",alternate));
        }
        // Do not quote repurchasing the listed finished goods as a manufacturing route.
        if(need.size()==1 && need.containsKey(POLISHED))return 0;
        var offers=FactorySupply.active(Exchange.catalog().orders(),recipes);
        if(!offers.isEmpty()){
            var supplied=plan(need,bag,recipes,false,offers);
            if(!supplied.equals(ordinary)){
                p.sendSystemMessage(summary(label+"（委托补料，原价满库存）",supplied));
                return supplied.raw().getOrDefault(Catalog.CURRENCY,new Stock(0,0)).need();
            }
        }
        return 0;
    }
    static int metal(ServerPlayer p,List<ItemStack> bag,String title,Map<String,Integer> goal){
        return show(p,new FactoryRecipes(p.level()),title,goal,contents(bag,null));
    }
    private static int target(ServerPlayer p,String id,int count){
        if(!id.startsWith("#") && ForgeGuide.sample(id).isEmpty())return Exchange.fail(p,"当前未加载这个零件。");
        var recipes=new FactoryRecipes(p.level());
        var bag=contents(p.getInventory().items,null);
        p.sendSystemMessage(Component.literal("备足 ").append(name(id)).append(" ×"+count+" · 现成件优先，悬停看用料")
            .append(action("选零件",ROOT)));
        if(id.startsWith("#forge:plates/")){
            var options=Ingredient.of(net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM,
                net.minecraft.resources.ResourceLocation.parse(id.substring(1)))).getItems();
            var list=Component.literal("按当前标签可用");
            for(var item:options)list.append(" "+CareerOrders.id(item));
            if(options.length==0)return Exchange.fail(p,"当前未找到这类板材。");
            if(options.length<=8)p.sendSystemMessage(list.append("。指定物品的委托和维修仍按原件。"));
        }
        show(p,recipes,"补缺",Map.of(id,count),bag);
        if(id.equals(TUBE) || id.equals(VACUUM))p.sendSystemMessage(Component.literal("两种管不能互换。")
            .append(action("电子管三支",ROOT+" tube 3")).append(action("真空管四支",ROOT+" vacuum 4")));
        return 1;
    }
    private static String expand(Ingredient cell){
        var json=cell.toJson();
        if(json.isJsonObject() && json.getAsJsonObject().has("tag")){
            var id="#"+json.getAsJsonObject().get("tag").getAsString();
            if(component(id))return id;
        }
        if(cell.getItems().length==1){
            String id=CareerOrders.id(cell.getItems()[0]);
            if(component(id) && cell.test(ForgeGuide.sample(id)))return id;
        }
        return null;
    }
    private static void grid(ServerPlayer p,FactoryRecipes recipes,List<Ingredient> cells){
        var bag=p.getInventory().items;
        var direct=BenchPlan.project(cells,bag,ItemStack::getCount,Ingredient::test);
        p.sendSystemMessage(ShelfGuide.details("工作台直接用料",direct));
        var need=new LinkedHashMap<String,Integer>();
        for(var cell:direct.deficits()){
            var part=expand(cell);
            if(part!=null)need.merge(part,1,Integer::sum);
        }
        if(!need.isEmpty())show(p,recipes,"只补上列工业件",need,contents(bag,direct.used()));
    }
    private static int shelf(ServerPlayer p,String id){
        var pair=ShelfGuide.lookup(p,id);
        if(pair==null)return Exchange.fail(p,"未找到对应工业配方。");
        p.sendSystemMessage(Component.literal("工业路线 · ").append(pair.output().getHoverName()).append(action("对照原方","shelves "+id)));
        grid(p,new FactoryRecipes(p.level()),pair.industrial());
        return 1;
    }
    private static String product(TradeDesk.Row row){return (row.buying()?row.second():row.result()).item();}
    static Component link(TradeDesk.Row row){
        String id=product(row);
        if(!id.startsWith(C) || row.mark()!=null || !ORDERS.contains(id.substring(C.length())))return Component.empty();
        return action("算加工",ROOT+" order "+id.substring(C.length()));
    }
    private static int order(ServerPlayer p,String id){
        var rows=TradeDesk.rows(Exchange.catalog(),null).stream().filter(row->product(row).equals(id) && row.mark()==null).toList();
        if(rows.size()!=1)return Exchange.fail(p,"当前没有唯一对应的工坊报价。");
        var row=rows.get(0);
        var recipes=new FactoryRecipes(p.level());
        var bag=contents(p.getInventory().items,null);
        int count=row.buying()?row.second().count():row.result().count();
        p.sendSystemMessage(Component.literal("每单 ").append(name(id)).append(" ×"+count+" · "+
            (row.buying()?"回款 "+row.result().count()+" 颗绿宝石":"分别试算，按原价")+"，以交易窗口为准。")
            .append(action("返回报价","orders "+row.job())));
        var pay=new LinkedHashMap<String,Integer>();
        pay.put(row.first().item(),row.first().count());
        pay.merge(row.second().item(),row.second().count(),Integer::sum);
        p.sendSystemMessage(Component.literal(row.buying()?"须交":"委托").append(items(pay)));
        show(p,recipes,row.buying()?"交货备料":"委托备料",pay,bag);
        if(!row.buying()){
            var cost=OrderBench.lookup(p,row.result());
            if(cost!=null){
                p.sendSystemMessage(cost.snapshot().inputs(1));
                grid(p,recipes,cost.grid());
            }else if(component(id)){
                bag.remove(id); // Compare manufacturing the whole listing, regardless of ownership.
                show(p,recipes,"自产同量",Map.of(id,count),bag);
            }else p.sendSystemMessage(Component.literal("当前配方无法核对同量成本，请查 JEI。"));
        }
        return 1;
    }
}
