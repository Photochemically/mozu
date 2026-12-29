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
    private static final List<Target> ELECTRICAL=List.of(
        new Target("copper","铜线",WIRE),new Target("aluminum","铝线",WirePlan.wire("aluminum")),
        new Target("electrum","琥珀金线",WirePlan.wire("electrum")),new Target("steel","钢线",WirePlan.wire("steel")),
        new Target("lead","铅线",WirePlan.wire("lead")),new Target("lv","低压",WirePlan.LV),
        new Target("mv","中压",WirePlan.MV),new Target("hv","高压",WirePlan.HV),
        new Target("signal","红石",WirePlan.SIGNAL),new Target("lv_ins","绝缘低压",WirePlan.LV+"_ins"),
        new Target("mv_ins","绝缘中压",WirePlan.MV+"_ins"),new Target("coil_lv","低压块",IE+"coil_lv"),
        new Target("coil_mv","中压块",IE+"coil_mv"),new Target("coil_hv","高压块",IE+"coil_hv"),
        new Target("basic","电子元件",WirePlan.BASIC),new Target("advanced","高级元件",ADV));
    private static final List<String> IE_ORDERS=List.of("wire_electrum","component_electronic");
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
        var wires=literal("wires").executes(c->wires(c.getSource().getPlayerOrException()));
        for(var part:ELECTRICAL)wires.then(target(part.key(),part.item()));
        root.then(wires);
        var order=literal("order");
        for(var product:IE_ORDERS)order.then(literal(product).executes(c->order(c.getSource().getPlayerOrException(),IE+product)));
        for(var product:ORDERS)order.then(literal(product).executes(c->order(c.getSource().getPlayerOrException(),C+product)));
        return root.then(order);
    }
    private static LiteralArgumentBuilder<CommandSourceStack> target(String key,String id){
        return literal(key).executes(c->target(c.getSource().getPlayerOrException(),id,1))
            .then(argument("count",IntegerArgumentType.integer(1,256)).executes(c->
                target(c.getSource().getPlayerOrException(),id,IntegerArgumentType.getInteger(c,"count"))));
    }
    private static int wires(ServerPlayer p){
        p.sendSystemMessage(Component.literal("电工备料 · 点击查一件，指令末尾可加数量（1～256）。"));
        for(int i:new int[]{0,5,11}){
            var line=Component.literal(i==0?"线材":i==5?"线圈":"电气件");
            for(var part:ELECTRICAL.subList(i,i==0?5:i==5?11:ELECTRICAL.size()))
                line.append(action(part.label(),ROOT+" wires "+part.key()));
            p.sendSystemMessage(line);
        }
        p.sendSystemMessage(Component.literal("旧件拿在主手，查剥皮与回收。").append(action("查回收","yield"))
            .append(action("电工委托","orders electrician")));
        return 1;
    }
    private static int menu(ServerPlayer p){
        p.sendSystemMessage(Component.literal("工坊备料 · 点击查一件，可在指令末尾加数量（1～256）。"));
        var links=Component.empty();
        for(var part:PARTS)links.append(action(part.label(),ROOT+" "+part.key()));
        p.sendSystemMessage(links.append(action("线圈与电气件",ROOT+" wires")).append(action("整机","machines")));
        var metals=Component.literal("通用板材");
        for(var m:METALS)metals.append(action(name(plate(m)),ROOT+" "+m+"_plate"));
        p.sendSystemMessage(metals);
        p.sendSystemMessage(Component.literal("职业房商品点「算加工」比较整单。").append(action("看委托","orders machinist"))
            .append(action("电工","orders electrician")).append(action("工程师","orders engineer")));
        return 1;
    }
    static Component name(String id){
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
            case "#forge:plates/aluminum"->"铝板";
            case "#forge:plates/electrum"->"琥珀金板";
            case "#forge:plates/constantan"->"康铜板";
            case MachinePlan.ACID->"红石酸（每桶 1000 mB）";
            case "#forge:rods/steel"->"钢棒";
            case "#forge:chests/wooden"->"木箱";
            case "#forge:cobblestone/normal"->"圆石";
            case "#forge:ingots/brick"->"红砖";
            case "#forge:ingots/nether_brick"->"下界砖";
            case "#forge:clay"->"黏土";
            case "#forge:sandstone"->"砂岩";
            case "#forge:ingots/steel"->"钢锭";
            case "#forge:ingots/electrum"->"琥珀金锭";
            case "#forge:ingots/aluminum"->"铝锭";
            case "#forge:ingots/hop_graphite"->"高定向热解石墨锭";
            case "#forge:ingots/copper"->"铜锭";
            case "#forge:storage_blocks/copper"->"铜块";
            case "#forge:nuggets/electrum"->"琥珀金粒";
            case "#forge:treated_wood"->"防腐木板";
            case "#forge:rods/treated_wood"->"防腐木棒";
            case "#forge:rods/all_metal"->"金属棒";
            case "#immersiveengineering:connector_insulator"->"接线器绝缘材料";
            case "#forge:glass_panes"->"玻璃板";
            case "#minecraft:planks"->"木板";
            case "#minecraft:wooden_slabs"->"木台阶";
            case "#forge:stone"->"石头";
            case "#forge:leather"->"皮革";
            case "#forge:plates/lead"->"铅板";
            case "#forge:ingots/iron"->"铁锭";
            case "#forge:fiber_hemp"->"工业大麻纤维";
            case WirePlan.ROD->"木棒";
            case WirePlan.SLAB->"防腐木台阶";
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
    static Map<String,Integer> contents(List<ItemStack> bag,List<Integer> used){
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
    static MutableComponent items(Map<String,Integer> counts){
        var line=Component.empty();
        counts.forEach((key,count)->line.append("  ").append(name(key)).append(" ×"+count));
        return line;
    }
    static Component comparison(boolean sell,WireMarket.Comparison c){
        var info=Component.literal(sell?"按实交数量备料 · ":"按实收数量自产 · ").append(name(c.product()))
            .append(" ×"+c.units()+"\n"+(sell?"实收":"实付")+"绿宝石 ×"+c.emeralds());
        if(c.emeralds()!=c.baseEmeralds())info.append("（原价 "+c.baseEmeralds()+"）");
        var material=new LinkedHashMap<String,Integer>();
        c.production().raw().forEach((k,v)->material.put(k,v.need()));
        info.append("\n自产总用料").append(items(material));
        if(sell && c.units()!=c.baseUnits()){
            info.append("\n原需交 "+c.baseUnits()+" 件，实交 "+c.units()+" 件");
            if(c.saved().isEmpty())info.append("，整批用料不变");
            else for(var e:new TreeMap<>(c.saved()).entrySet())info.append(e.getValue()>0?"\n少用 ":"\n多用 ")
                .append(name(e.getKey())).append(" ×"+Math.abs(e.getValue()));
        }
        if(!c.extra().isEmpty())info.append(sell?"\n交货另付":"\n委托另付").append(items(new TreeMap<>(c.extra())));
        if(c.supportDifference()!=0)info.append("（比原价"+(c.supportDifference()<0?"少交 ":"多交 ")+Math.abs(c.supportDifference())+" 件）");
        if(!sell && !c.saved().isEmpty())info.append("\n扣除自带材料后省下").append(items(new TreeMap<>(c.saved())));
        if(!sell && !c.production().consumed().isEmpty())info.append("\n两条路线都用").append(items(c.production().consumed()));
        if(!sell && c.saved().isEmpty() && c.extra().isEmpty())info.append("\n两条路线用料相同，委托省下加工。");
        info.append("\n").append(steps(c.production().jobs(),null,Map.of()));
        return Component.literal(" [").append(name(c.product())).append(" ×"+c.units()+" 成本]")
            .withStyle(s->s.withColor(ChatFormatting.GREEN).withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,info)));
    }
    private static MutableComponent steps(List<Batch> jobs,String stock,Map<String,Integer> used){
        var more=Component.literal("按以下顺序补制，每行工艺任选一种。");
        for(var step:jobs){
            var methods=new StringJoiner(" 或 ");
            for(var way:step.rule().ways())methods.add(way.cost(step.runs()));
            more.append("\n").append(name(step.product())).append(" ×"+step.runs()*step.rule().output()+
                (step.spare()>0?"（余 "+step.spare()+"）":"")+" · "+step.runs()+" 批 · "+methods);
            more.append("\n  用");
            for(var feed:step.rule().inputs())more.append(" ").append(name(feed.item())).append(" ×"+feed.amount()*step.runs());
        }
        if(stock!=null && !used.isEmpty())more.append("\n"+stock).append(items(new TreeMap<>(used)));
        more.append("\n仅按原料试算，未查机器、模具、工具耐久和加热条件。");
        return more;
    }
    static Component summary(String title,Bill bill){
        return summary(title,bill,"用到背包");
    }
    static Component summary(String title,Bill bill,String stock){
        var miss=new LinkedHashMap<String,Integer>();
        bill.raw().forEach((k,v)->{if(v.missing()>0)miss.put(k,v.missing());});
        var line=Component.literal(title+" · ");
        if(bill.jobs().isEmpty()){
            if(miss.isEmpty())return line.append("背包已有");
            return line.append("还需").append(items(miss));
        }
        int first=1;
        boolean shortBill=bill.jobs().size()<=3;
        for(var group:bill.sections()){
            int last=first+group.size()-1;
            String range=shortBill?last+" 道工序":first==last?""+first:first+"～"+last;
            var detail=steps(group,shortBill?stock:null,bill.consumed());
            line.append(Component.literal("["+range+"]").withStyle(s->s.withColor(ChatFormatting.AQUA)
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,detail))));
            first=last+1;
        }
        if(!shortBill && stock!=null && !bill.consumed().isEmpty()){
            var used=Component.literal(stock).append(items(new TreeMap<>(bill.consumed())));
            line.append(Component.literal("[抵扣]").withStyle(s->s.withColor(ChatFormatting.GRAY)
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,used))));
        }
        if(miss.isEmpty())line.append(Component.literal(" 原料齐备").withStyle(ChatFormatting.GREEN));
        else line.append(" 还需").append(items(miss));
        return line;
    }
    private static int show(ServerPlayer p,FactoryRecipes recipes,String label,Map<String,Integer> need,Map<String,Integer> bag){
        var ordinary=plan(need,bag,recipes,false);
        p.sendSystemMessage(summary(label,ordinary));
        if(need.containsKey(WirePlan.BASIC) && recipes.alternate(WirePlan.BASIC,TUBE)!=null){
            var powered=plan(need,bag,recipes,false,Map.of(),Variant.MECHANICAL);
            if(!powered.equals(ordinary))p.sendSystemMessage(summary(label+"（动力合成器）",powered));
        }
        if(ordinary.jobs().stream().anyMatch(j->WirePlan.metal(j.product())!=null)
                || need.keySet().stream().anyMatch(k->WirePlan.metal(k)!=null)){
            var byHand=plan(need,bag,recipes,false,Map.of(),Variant.HAND);
            if(!byHand.equals(ordinary))p.sendSystemMessage(summary(label+"（可手剪的线改手剪）",byHand));
        }
        if(need.containsKey(TUBE) || need.containsKey(WHISK)){
            var alternate=plan(need,bag,recipes,true);
            if(!alternate.equals(ordinary))p.sendSystemMessage(summary(label+"（铁粒蓝图）",alternate));
        }
        // Do not quote repurchasing the listed finished goods as a manufacturing route.
        if(need.size()==1 && (need.containsKey(POLISHED) || need.containsKey(WirePlan.wire("electrum"))))return 0;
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
        if(row.mark()==null && id.startsWith(IE) && IE_ORDERS.contains(id.substring(IE.length())))
            return action("算加工",ROOT+" order "+id.substring(IE.length()));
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
