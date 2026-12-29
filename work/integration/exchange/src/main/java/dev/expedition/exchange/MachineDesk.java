package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import static net.minecraft.commands.Commands.*;
import static dev.expedition.exchange.FactoryPlan.*;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.MachinePlan.*;

/** Read-only plans. Dismantling happens on the crafting grid, not in a chat handler. */
final class MachineDesk {
    private MachineDesk(){}
    private static final List<String> GROUPS=List.of("动力","输送","管路","配电","接线","部件");
    private static final List<String> KEYS=List.of("drive","transport","pipe","power","connector","parts");
    private static final List<String> KITS=List.of("wind","water","grid","line","pump","chutes");
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("machines").executes(c->menu(c.getSource().getPlayerOrException()));
        for(var key:KEYS)root.then(literal(key).executes(c->list(c.getSource().getPlayerOrException(),GROUPS.get(KEYS.indexOf(key)))));
        for(var key:KITS)root.then(literal(key).executes(c->quote(c.getSource().getPlayerOrException(),kits(key))));
        var reuse=literal("reuse");
        for(var m:ALL.values()){
            root.then(literal(m.command()).executes(c->quote(c.getSource().getPlayerOrException(),Map.of(m.id(),1)))
                .then(argument("count",IntegerArgumentType.integer(1,256)).executes(c->
                    quote(c.getSource().getPlayerOrException(),Map.of(m.id(),IntegerArgumentType.getInteger(c,"count"))))));
            reuse.then(literal(m.command()).executes(c->service(c.getSource().getPlayerOrException(),m)));
        }
        return root.then(reuse);
    }
    private static int menu(ServerPlayer p){
        var groups=Component.literal("整机备料").append(action("多方块","plants"));
        for(int i=0;i<KEYS.size();i++)groups.append(action(GROUPS.get(i),"machines "+KEYS.get(i)));
        p.sendSystemMessage(groups);
        var line=Component.literal("合并备料");
        var titles=List.of("满帆风车","水车发电","两级变压","分拣线","工程泵组","智能溜槽");
        for(int i=0;i<KITS.size();i++)line.append(action(titles.get(i),"machines "+KITS.get(i)));
        p.sendSystemMessage(line);
        p.sendSystemMessage(Component.literal("悬停数字看分段工序。创造马达不参与生存制造。"));
        p.sendSystemMessage(Component.literal("手持旧机").append(action("查换件","service")).append(action("查粉碎","yield"))
            .append(" · 只算材料，不会拆掉手中设备。"));
        return 1;
    }
    private static int list(ServerPlayer p,String group){
        p.sendSystemMessage(Component.literal(group+" · 点名称查一件，指令末尾可加数量（1～256）。"));
        var line=Component.empty();
        int col=0;
        for(var m:ALL.values())if(group.equals(m.group())){
            line.append(action(FactoryDesk.name(m.id()),"machines "+m.command()));
            if(++col==4){p.sendSystemMessage(line);line=Component.empty();col=0;}
        }
        if(col>0)p.sendSystemMessage(line);
        return 1;
    }
    static int quote(ServerPlayer p,Map<String,Integer> goal){
        var live=new FactoryRecipes(p.level());
        for(String id:goal.keySet())if(live.standard(id)==null){
            p.sendSystemMessage(Component.literal("当前无法核实 ").append(FactoryDesk.name(id))
                .append(" 的制作配方，请查 JEI。").withStyle(net.minecraft.ChatFormatting.RED));
            return 0;
        }
        var stock=FactoryDesk.contents(p.getInventory().items,null);
        p.sendSystemMessage(Component.literal("目标").append(FactoryDesk.items(new TreeMap<>(goal))).append(action("返回","machines")));
        var normal=plan(goal,stock,live,false);
        p.sendSystemMessage(FactoryDesk.summary("现成件优先",normal));
        boolean parts=normal.jobs().stream().anyMatch(j->j.product().equals(IRON) || j.product().equals(STEEL));
        boolean belts=normal.jobs().stream().anyMatch(j->j.product().equals(BELT));
        if(parts){
            option(p,goal,stock,live,normal,Variant.WORKBENCH,"机械零件改用工作台");
            option(p,goal,stock,live,normal,Variant.CRAFTER,"机械零件改用动力合成器");
            option(p,goal,stock,live,normal,Variant.GRAINS,"机械零件改用金属粒蓝图");
        }
        if(belts)option(p,goal,stock,live,normal,Variant.BELTS,"基础带改用麻布动力合成");
        if(normal.raw().containsKey(ACID))p.sendSystemMessage(Component.literal("一桶红石酸供一台蓄电池，空桶可再用。"));
        if(parts || belts)p.sendSystemMessage(Component.literal("各行独立，悬停查每批余料。工具、蓝图和设备自行准备。"));
        return 1;
    }
    private static void option(ServerPlayer p,Map<String,Integer> goal,Map<String,Integer> stock,Routes live,
                               Bill ordinary,Variant choice,String label){
        var other=plan(goal,stock,live,false,Map.of(),choice);
        if(!ordinary.equals(other))p.sendSystemMessage(FactoryDesk.summary(label,other));
    }
    private static Machine device(ItemStack stack){
        String id=CareerOrders.id(stack);
        return id.equals(IE+"blastbrick_reinforced")?PlantPlan.PARTS.get(id):ALL.get(id);
    }
    static boolean held(ItemStack stack){return !stack.isEmpty() && device(stack)!=null;}
    static int service(ServerPlayer p,Machine requested){
        var stack=p.getMainHandItem().copy();
        if(!held(stack))return Exchange.fail(p,"请在主手拿要更换的旧机。");
        var old=device(stack);
        var target=requested==null?old:requested;
        if(!FactoryRecipes.plainDevice(stack,old.id()))
            return Exchange.fail(p,"设备带有附加数据或数量异常。请保留原件，先核对库存、电量和附装件。");
        var live=new FactoryRecipes(p.level());
        boolean reusable=false;
        try{reusable=live.canStrip(old,stack);}
        catch(RuntimeException|LinkageError unavailable){/* A missing recovery recipe never authorises credit. */}
        if(requested!=null && (!reusable || !target.inputs().containsKey(old.part())))
            return Exchange.fail(p,"这台旧机不能为目标设备提供可核实的直接部件。");
        if(live.standard(target.id())==null)return Exchange.fail(p,"目标设备配方未能核对，请查 JEI。");
        var bag=FactoryDesk.contents(p.getInventory().items,null);
        var result=replace(old,target,bag,live,reusable);
        p.sendSystemMessage(Component.literal("换一件 ").append(FactoryDesk.name(target.id()))
            .append(" · 重造不计现成目标，旧机只算一件。").append(action("整机","machines")));
        p.sendSystemMessage(FactoryDesk.summary("直接补制",result.fresh()));
        if(result.reuse()==null){
            p.sendSystemMessage(Component.literal("没有核实到可复用的拆件配方，不计返料。"));
            return 1;
        }
        p.sendSystemMessage(Component.literal("工作台 · 一件旧机＋工程师锤，基础磨损 1 点。只取回 ")
            .append(FactoryDesk.name(old.part())).append(" ×"+result.recovered()+"，本批用 "+result.used()+"。"));
        p.sendSystemMessage(FactoryDesk.summary("拆件复用",result.reuse(),"可用库存（含拆回件）"));
        var swaps=Component.literal("换型");
        for(var m:ALL.values())if(!old.equals(m) && m.inputs().containsKey(old.part()) && live.standard(m.id())!=null)
            swaps.append(action(FactoryDesk.name(m.id()),"machines reuse "+m.command()));
        if(!swaps.getSiblings().isEmpty())p.sendSystemMessage(swaps);
        p.sendSystemMessage(Component.literal("只能选一种去向。").append(action("查整叠回收","yield")));
        return 1;
    }
}
