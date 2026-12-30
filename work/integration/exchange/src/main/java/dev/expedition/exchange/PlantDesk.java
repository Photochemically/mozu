package dev.expedition.exchange;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.util.*;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.ModList;
import static net.minecraft.commands.Commands.*;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.PlantPlan.*;

/** Read-only, explicit player queries. No site scan or changes to world/stock. */
final class PlantDesk {
    private PlantDesk(){}
    private static final List<String> OILS=List.of("hemp","wheat","beetroot","pumpkin","melon");
    private static final List<String> SUGARS=List.of("sugar_cane","apple","beetroot","potato","melon_slice",
        "glow_berries","sweet_berries","honey_bottle");
    private static int count(CommandContext<CommandSourceStack> c){return IntegerArgumentType.getInteger(c,"count");}
    private static String word(CommandContext<CommandSourceStack> c,String arg){return StringArgumentType.getString(c,arg);}
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("plants").executes(c->menu(c.getSource().getPlayerOrException()));
        var keys=new TreeSet<>(SITES.keySet());
        keys.addAll(LINES.keySet());
        for(String key:keys)root.then(literal(key).executes(c->quote(c.getSource().getPlayerOrException(),key,1))
            .then(argument("count",IntegerArgumentType.integer(1,LIMIT)).executes(c->
                quote(c.getSource().getPlayerOrException(),key,count(c)))));
        root.then(literal("move").then(argument("from",StringArgumentType.word())
            .suggests((c,b)->SharedSuggestionProvider.suggest(keys,b)).then(argument("to",StringArgumentType.word())
            .suggests((c,b)->SharedSuggestionProvider.suggest(keys,b)).executes(c->
                move(c.getSource().getPlayerOrException(),word(c,"from"),word(c,"to"))))));
        var run=literal("run").executes(c->menu(c.getSource().getPlayerOrException()));
        run.then(literal("diesel").executes(c->run(c,"fuel",1,"hemp","sugar_cane"))
            .then(argument("count",IntegerArgumentType.integer(1,64)).executes(c->run(c,"fuel",count(c),"hemp","sugar_cane"))
            .then(argument("oil",StringArgumentType.word()).suggests((c,b)->SharedSuggestionProvider.suggest(OILS,b))
            .then(argument("sugar",StringArgumentType.word()).suggests((c,b)->SharedSuggestionProvider.suggest(SUGARS,b))
            .executes(c->run(c,"fuel",count(c),word(c,"oil"),word(c,"sugar")))))));
        run.then(literal("steel").executes(c->run(c,"steel",32,null,null))
            .then(argument("count",IntegerArgumentType.integer(1,1024)).executes(c->run(c,"steel",count(c),null,null))));
        run.then(literal("arc").executes(c->run(c,"arc",32,null,null))
            .then(argument("count",IntegerArgumentType.integer(1,1024)).executes(c->run(c,"arc",count(c),null,null))));
        run.then(literal("mine").executes(c->run(c,"excavator_full",1,null,null))
            .then(argument("count",IntegerArgumentType.integer(1,60)).executes(c->run(c,"excavator_full",count(c),null,null))));
        var loop=literal("loop").executes(c->loop(c,60,512,16000,"hemp","sugar_cane"));
        var secs=argument("seconds",IntegerArgumentType.integer(5,300)).executes(c->
            loop(c,num(c,"seconds"),512,16000,"hemp","sugar_cane"));
        var load=argument("load",IntegerArgumentType.integer(0,100000)).executes(c->
            loop(c,num(c,"seconds"),num(c,"load"),16000,"hemp","sugar_cane"));
        var seed=argument("seedFE",IntegerArgumentType.integer(0,PowerCycle.ACCUMULATOR)).executes(c->
            loop(c,num(c,"seconds"),num(c,"load"),num(c,"seedFE"),"hemp","sugar_cane"));
        seed.then(argument("oil",StringArgumentType.word()).suggests((c,b)->SharedSuggestionProvider.suggest(OILS,b))
            .then(argument("sugar",StringArgumentType.word()).suggests((c,b)->SharedSuggestionProvider.suggest(SUGARS,b))
            .executes(c->loop(c,num(c,"seconds"),num(c,"load"),num(c,"seedFE"),word(c,"oil"),word(c,"sugar")))));
        root.then(loop.then(secs.then(load.then(seed))));
        var stock=argument("dieselMb",IntegerArgumentType.integer(0,24000))
            .executes(c->refill(c,"hemp","sugar_cane"));
        stock.then(argument("oil",StringArgumentType.word()).suggests((c,b)->SharedSuggestionProvider.suggest(OILS,b))
            .then(argument("sugar",StringArgumentType.word()).suggests((c,b)->SharedSuggestionProvider.suggest(SUGARS,b))
                .executes(c->refill(c,word(c,"oil"),word(c,"sugar")))));
        root.then(literal("refill").then(argument("count",IntegerArgumentType.integer(1,64))
            .then(argument("oilMb",IntegerArgumentType.integer(0,16000))
            .then(argument("alcoholMb",IntegerArgumentType.integer(0,16000)).then(stock)))));
        var flow=literal("flow").executes(c->flow(c,2,1024,16,10,"hemp","sugar_cane"));
        var lanes=argument("lanes",IntegerArgumentType.integer(1,8)).executes(c->
            flow(c,num(c,"lanes"),1024,16,10,"hemp","sugar_cane"));
        var demand=argument("load",IntegerArgumentType.integer(0,100000)).executes(c->
            flow(c,num(c,"lanes"),num(c,"load"),16,10,"hemp","sugar_cane"));
        var length=argument("length",IntegerArgumentType.integer(1,256)).executes(c->
            flow(c,num(c,"lanes"),num(c,"load"),num(c,"length"),10,"hemp","sugar_cane"));
        var closed=argument("closed",IntegerArgumentType.integer(0,120)).executes(c->
            flow(c,num(c,"lanes"),num(c,"load"),num(c,"length"),num(c,"closed"),"hemp","sugar_cane"));
        closed.then(argument("oil",StringArgumentType.word()).suggests((c,b)->SharedSuggestionProvider.suggest(OILS,b))
            .then(argument("sugar",StringArgumentType.word()).suggests((c,b)->SharedSuggestionProvider.suggest(SUGARS,b))
            .executes(c->flow(c,num(c,"lanes"),num(c,"load"),num(c,"length"),num(c,"closed"),word(c,"oil"),word(c,"sugar")))));
        root.then(flow.then(lanes.then(demand.then(length.then(closed)))));
        root.then(literal("recycle").executes(c->recycle(c,12,4096))
            .then(argument("lanes",IntegerArgumentType.integer(1,12)).executes(c->recycle(c,num(c,"lanes"),4096))
            .then(argument("limit",IntegerArgumentType.integer(1,100000)).executes(c->recycle(c,num(c,"lanes"),num(c,"limit"))))));
        if(ModList.get().isLoaded("immersiveengineering")){
            PlantMeter.commands(root);
            var trunk=literal("trunk").executes(c->trunk(c,768,512,256,640,16));
            var arm=argument("loadB",IntegerArgumentType.integer(0,100000)).executes(c->
                trunk(c,num(c,"genA"),num(c,"genB"),num(c,"loadA"),num(c,"loadB"),16));
            arm.then(argument("length",IntegerArgumentType.integer(1,256)).executes(c->
                trunk(c,num(c,"genA"),num(c,"genB"),num(c,"loadA"),num(c,"loadB"),num(c,"length"))));
            root.then(trunk.then(argument("genA",IntegerArgumentType.integer(0,100000))
                .then(argument("genB",IntegerArgumentType.integer(0,100000))
                .then(argument("loadA",IntegerArgumentType.integer(0,100000)).then(arm)))));
            var grid=literal("grid").executes(c->grid(c,512,192,320,4,16,10));
            var demandB=argument("loadB",IntegerArgumentType.integer(0,100000)).executes(c->
                grid(c,num(c,"source"),num(c,"loadA"),num(c,"loadB"),4,16,10));
            var lengthB=argument("lengthB",IntegerArgumentType.integer(1,256)).executes(c->
                grid(c,num(c,"source"),num(c,"loadA"),num(c,"loadB"),num(c,"lengthA"),num(c,"lengthB"),10));
            lengthB.then(argument("pause",IntegerArgumentType.integer(0,30)).executes(c->
                grid(c,num(c,"source"),num(c,"loadA"),num(c,"loadB"),num(c,"lengthA"),num(c,"lengthB"),num(c,"pause"))));
            demandB.then(argument("lengthA",IntegerArgumentType.integer(1,256)).then(lengthB));
            root.then(grid.then(argument("source",IntegerArgumentType.integer(0,100000))
                .then(argument("loadA",IntegerArgumentType.integer(0,100000)).then(demandB))));
        }
        return root.then(run);
    }
    private static int num(CommandContext<CommandSourceStack> c,String key){return IntegerArgumentType.getInteger(c,key);}
    private static int trunk(CommandContext<CommandSourceStack> c,int a,int b,int x,int y,int distance)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var p=c.getSource().getPlayerOrException();
        try{
            PlantLive.trunk(p,a,b,x,y,distance);
            return 1;
        }catch(LinkageError|RuntimeException changed){return unsupported(p);}
    }
    private static int grid(CommandContext<CommandSourceStack> c,int source,int a,int b,int lenA,int lenB,int pause)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var p=c.getSource().getPlayerOrException();
        try{
            PlantLive.grid(p,source,a,b,lenA,lenB,pause);
            return 1;
        }catch(LinkageError|RuntimeException changed){return unsupported(p);}
    }
    private static int recycle(CommandContext<CommandSourceStack> c,int lanes,int budget)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var p=c.getSource().getPlayerOrException();
        try{
            if(!ready(p,"arcfurnace"))return unsupported(p);
            return ArcOrders.quote(p,lanes,budget);
        }catch(LinkageError|RuntimeException changed){return unsupported(p);}
    }
    private static int flow(CommandContext<CommandSourceStack> c,int lanes,int load,int length,int closed,String oil,String crop)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var p=c.getSource().getPlayerOrException();
        if(!OILS.contains(oil) || !SUGARS.contains(crop))return Exchange.fail(p,"请按补全选择原料。");
        try{
            if(!ready(p,"fuel"))return unsupported(p);
            PlantLive.flow(p,lanes,load,length,closed,oil,crop);
            return 1;
        }catch(LinkageError|RuntimeException changed){return unsupported(p);}
    }
    private static int refill(CommandContext<CommandSourceStack> c,String oil,String crop)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var p=c.getSource().getPlayerOrException();
        if(!OILS.contains(oil) || !SUGARS.contains(crop))return Exchange.fail(p,"请按补全选择原料。");
        try{
            if(!ready(p,"fuel"))return unsupported(p);
            PlantLive.refill(p,count(c),num(c,"oilMb"),num(c,"alcoholMb"),num(c,"dieselMb"),oil,crop);
            return 1;
        }catch(LinkageError|RuntimeException changed){return unsupported(p);}
    }
    private static int loop(CommandContext<CommandSourceStack> c,int seconds,int load,int seed,String oil,String crop)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var p=c.getSource().getPlayerOrException();
        if(!OILS.contains(oil) || !SUGARS.contains(crop))return Exchange.fail(p,"请按补全选择原料。");
        try{
            if(!ready(p,"fuel"))return unsupported(p);
            PlantLive.loop(p,seconds,load,seed,oil,crop);
            return 1;
        }catch(LinkageError|RuntimeException changed){return unsupported(p);}
    }
    private static int menu(ServerPlayer p){
        p.sendSystemMessage(Component.literal("厂房 · 点设施查备料与拆机，名称后可加套数（1～64）。"));
        group(p,"窑炉","alloy_smelter","coke_oven","blast_furnace","improved_blast_furnace","arcfurnace");
        group(p,"生产","metal_press","crusher","sawmill","assembler","auto_workbench");
        group(p,"流体","squeezer","fermenter","refinery","mixer","bottling_machine");
        group(p,"动力与仓储","diesel_generator","lightning_rod","silo","sheetmetal_tank");
        group(p,"采掘","excavator","bucket_wheel","excavator_full");
        group(p,"合建","fuel","steel","arc","ore","shop","liquid");
        p.sendSystemMessage(Component.literal("换建").append(action("高炉升级","plants move blast_furnace improved_blast_furnace"))
            .append(action("改建电弧炉","plants move improved_blast_furnace arcfurnace")));
        operations(p);
        return 1;
    }
    private static void group(ServerPlayer p,String label,String... keys){
        var line=Component.literal(label);
        for(String key:keys)line.append(action(title(key),"plants "+key));
        p.sendSystemMessage(line);
    }
    private static void operations(ServerPlayer p){
        if(ModList.get().isLoaded("immersiveengineering"))
            p.sendSystemMessage(Component.literal("瓶颈排查").append(action("快捷栏回收","plants recycle"))
                .append(action("产线与输电","plants flow")).append(action("长时间堵管","plants flow 8 2048 32 90")));
        p.sendSystemMessage(Component.literal("生产消耗").append(action("一桶生物柴油","plants run diesel"))
            .append(action("高炉 32 板","plants run steel")).append(action("电弧 32 板","plants run arc")).append(action("挖矿一分钟","plants run mine"))
            .append(action("主手原料","yield")));
        if(ModList.get().isLoaded("immersiveengineering"))
            p.sendSystemMessage(Component.literal("连续运行").append(action("自供电试算","plants loop")).append(action("两桶回用","plants run diesel 2")).append(action("选设备","plants watch"))
                .append(action("测 30 秒","plants start")).append(action("取消","plants clear")));
        if(ModList.get().isLoaded("immersiveengineering"))
            p.sendSystemMessage(Component.literal("停机盘点 · 选机组后输入 /mozu plants stock save 保存或替换个人记录。")
                .append(action("核对库存","plants stock compare")));
        if(ModList.get().isLoaded("immersiveengineering"))
            p.sendSystemMessage(Component.literal("分支与合测").append(action("双线试算","plants grid")).append(action("共用干线","plants trunk"))
                .append(action("进度","plants status")).append(Component.literal("  双方输入 /mozu plants pair 队友名")));
    }
    private static boolean ready(ServerPlayer p,String key){
        if(!ModList.get().isLoaded("immersiveengineering"))return false;
        for(var site:units(key))if(!PlantLive.verify(p.level(),site))return false;
        return true;
    }
    private static int unsupported(ServerPlayer p){
        return Exchange.fail(p,"当前结构或配方与清单不符，未计入未知产出。请核对工程师手册和 JEI。");
    }
    private static int run(CommandContext<CommandSourceStack> c,String key,int n,String oil,String crop)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var p=c.getSource().getPlayerOrException();
        try{
            if(!ready(p,key))return unsupported(p);
            switch(key){
                case "fuel" -> {
                    if(!OILS.contains(oil) || !SUGARS.contains(crop))
                        return Exchange.fail(p,"请用补全选原料，例如 /mozu plants run diesel 2 wheat potato");
                    PlantLive.diesel(p,n,oil,crop);
                    p.sendSystemMessage(Component.literal("换料").append(action("麦种与甘蔗","plants run diesel "+n+" wheat sugar_cane"))
                        .append(action("麻籽与蜂蜜","plants run diesel "+n+" hemp honey_bottle")));
                }
                case "arc" -> PlantLive.arc(p,n);
                case "steel" -> PlantLive.steel(p,n);
                default -> PlantLive.excavate(p,n);
            }
            p.sendSystemMessage(action("查设施投入","plants "+key));
            return 1;
        }catch(LinkageError|RuntimeException changed){return unsupported(p);}
    }
    private static int quote(ServerPlayer p,String key,int count){
        try{
            if(!ready(p,key))return unsupported(p);
            var goal=blocks(key,count);
            var live=new FactoryRecipes(p.level());
            var bag=FactoryDesk.contents(p.getInventory().items,null);
            var bill=FactoryPlan.plan(goal,bag,live,false);
            var line=Component.literal(title(key)+" ×"+count+" · 共 "+sum(goal)+" 块");
            for(var unit:units(key))line.append(action(unit.name()+" "+unit.x()+"×"+unit.y()+"×"+unit.z(),"plants "+unit.key()));
            p.sendSystemMessage(line);
            p.sendSystemMessage(Component.literal("结构").append(FactoryDesk.items(goal)));
            p.sendSystemMessage(FactoryDesk.summary("合批备料",bill));
            p.sendSystemMessage(Component.literal("按普通背包和标准用料，未识别的零件整件列缺。模具、锤、外部管线与启动电源另备，空桶可复用。"));
            salvage(p,goal,live);
            operations(p);
            return 1;
        }catch(LinkageError|RuntimeException changed){return unsupported(p);}
    }
    private static int sum(Map<String,Integer> items){return items.values().stream().mapToInt(i->i).sum();}
    private static void salvage(ServerPlayer p,Map<String,Integer> goal,FactoryRecipes live){
        var ok=new TreeSet<String>();
        for(var id:goal.keySet()){
            var m=PARTS.getOrDefault(id,MachinePlan.ALL.get(id));
            if(m!=null && live.canStrip(m,ForgeGuide.sample(id)))ok.add(id);
        }
        var strip=strip(goal,ok);
        var powder=new TreeMap<String,Integer>();
        int crushed=ModList.get().isLoaded("create")?PlantWheel.quote(p,goal,powder):0;
        p.sendSystemMessage(Component.literal("拆机假设 · 先排空并断电，按完整收回普通结构块估算。整块留用、拆件、粉碎三选一，不含库存和流体。"));
        if(strip.wear()>0)p.sendSystemMessage(Component.literal("工程师锤 · 基础磨损 "+strip.wear()+"，拆出")
            .append(FactoryDesk.items(new TreeMap<>(strip.parts()))).append("，其余留用 "+sum(strip.intact())+" 块。"));
        if(crushed>0)p.sendSystemMessage(Component.literal("粉碎轮 · 投 "+crushed+" 块，回收").append(FactoryDesk.items(powder))
            .append("，其余留用 "+(sum(goal)-crushed)+" 块。"));
    }
    private static int move(ServerPlayer p,String from,String to){
        try{
            if(!ready(p,from) || !ready(p,to))return unsupported(p);
            var old=blocks(from,1);
            var goal=blocks(to,1);
            var change=PlantPlan.move(old,goal);
            var bill=FactoryPlan.plan(goal,old,new FactoryRecipes(p.level()),false);
            p.sendSystemMessage(Component.literal(title(from)+" → "+title(to)+" · 假设全部无损拆回，仅用旧料，不叠加背包。"));
            p.sendSystemMessage(Component.literal("直接复用 "+sum(change.used())+" 块").append(FactoryDesk.items(change.used())));
            p.sendSystemMessage(Component.literal("其余旧料（可作下列工序原料）").append(FactoryDesk.items(change.excess())));
            if(change.missing().isEmpty())p.sendSystemMessage(Component.literal("结构材料已经齐备。"));
            else {
                p.sendSystemMessage(Component.literal("另需结构件").append(FactoryDesk.items(change.missing())));
                p.sendSystemMessage(FactoryDesk.summary("按旧料补制",bill,"已用旧料"));
            }
            return 1;
        }catch(LinkageError|RuntimeException changed){return unsupported(p);}
    }
}
