package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import static net.minecraft.commands.Commands.literal;
import static dev.expedition.exchange.FieldRation.*;
import static dev.expedition.exchange.Exchange.action;
import static dev.expedition.exchange.ForgeGuide.sample;

/** Four lines on demand. The shared plan and each single-recipe ceiling have different scopes. */
final class RationShelf {
    private RationShelf(){}
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var food=literal("food").executes(c->show(c.getSource().getPlayerOrException(),null));
        for(var r:values())food.then(literal(r.mode.key()).executes(c->show(c.getSource().getPlayerOrException(),r)));
        return food;
    }

    record Check(int foods,int routes){
        boolean ok(){return foods==4 && routes==8;}
        String summary(){return " · 行粮 "+foods+"/4 · 配方 "+routes+"/8";}
    }
    static Check check(ServerPlayer p){
        int foods=0,routes=0;
        for(var r:values()){
            if(RationRecipes.food(p,r))foods++;
            for(var route:Route.values())if(RationRecipes.valid(p,r,route))routes++;
        }
        return new Check(foods,routes);
    }
    private static int count(ServerPlayer p,String id,boolean ingredient){
        int total=0;
        for(var stacks:List.of(p.getInventory().items,p.getInventory().offhand))for(ItemStack s:stacks){
            if(s.isEmpty() || (ingredient && s.hasTag()) || !SilentParts.key(s).equals(id))continue;
            if(s.getCount()<=s.getMaxStackSize())total+=s.getCount();
        }
        return total;
    }
    private static Stock read(ServerPlayer p,FieldRation r){
        boolean ok=RationRecipes.food(p,r);
        return new Stock(count(p,r.item,false),count(p,r.food,true),count(p,r.hand,true),count(p,r.basin,true),
            ok && RationRecipes.valid(p,r,Route.HAND),ok && RationRecipes.valid(p,r,Route.MIX));
    }
    private static Component name(String id){
        var stack=sample(id);
        return stack.isEmpty()?Component.literal(id).withStyle(ChatFormatting.RED):stack.getHoverName();
    }
    private static MutableComponent bill(String id,int have,int need){
        return Component.empty().append(name(id)).append(Component.literal(" "+have+"/"+need)
            .withStyle(have>=need?ChatFormatting.GREEN:ChatFormatting.RED));
    }

    static int show(ServerPlayer p,FieldRation only){
        if(!Exchange.loaded.rations())return Exchange.fail(p,"远征行粮未启用");
        var worn=CampMeal.equipped(p);
        boolean warm=CampMeal.warm(p);
        int wraps=count(p,WRAP,true);
        p.sendSystemMessage(Component.literal("行粮 · "+(warm?"营火旁":"远离营火")+" · 工业大麻纤维 "+wraps+" 份")
            .withStyle(ChatFormatting.GOLD).append(DepartureDesk.link(only==null?null:only.mode)));
        if(only!=null)return detail(p,only,read(p,only),wraps,warm,worn.contains(only.mode));
        var stock=new EnumMap<FieldRation,Stock>(FieldRation.class);
        for(var r:values())stock.put(r,read(p,r));
        var plan=plan(stock,wraps,worn);
        for(var r:values()){
            var s=stock.get(r);
            boolean kit=worn.contains(r.mode);
            var line=Component.empty().append(name(r.item)).append(" ×"+s.ready()+" · "+r.label+" "+
                r.duration(kit,warm)/20+" 秒"+(kit?"（"+r.mode.title+"）":""));
            String note;
            if(!s.handValid() && !s.mixValid())note="暂停估算";
            else if(s.ready()>0)note="已备";
            else if(plan.containsKey(r))note=plan.get(r)==Route.HAND?"手作 1 包":"加热搅拌 2 包";
            else if(s.maximum(1).total()>0)note="缺空余纤维";
            else note="查缺料";
            p.sendSystemMessage(line.append(action(note,"food "+r.mode.key())));
        }
        p.sendSystemMessage(Component.literal("只补未带的种类，先配当前装备，每种一批，优先手作。点击查看用料。")
            .withStyle(ChatFormatting.GRAY));
        return 1;
    }

    private static void upstream(ServerPlayer p,FieldRation r,Stock stock){
        var base=r.base();
        int hand=base.missing(Route.HAND,stock),mix=base.missing(Route.MIX,stock);
        if(hand+mix==0)return;
        int amount=RationRecipes.amount(p,r);
        if(amount==0){
            p.sendSystemMessage(Component.literal("未核实食材的原生加工配方，请查 JEI。").withStyle(ChatFormatting.GRAY));
            return;
        }
        var label=Component.literal("补齐食材 · ").append(name(r.food));
        for(int n=1;n<=2;n++)if(n==hand || n==mix){
            var line=label.copy().append(" ×"+n+(n==hand?"（手作）":"（搅拌）"));
            if(base.input()!=null)line.append("用 ").append(bill(base.input(),count(p,base.input(),true),n)).append(" 灌注 ");
            else line.append("用动力冲压机在工作盆中压制 ");
            p.sendSystemMessage(line.append(base.label()+" "+base.millibuckets(amount,n)+" mB"));
        }
    }

    private static int detail(ServerPlayer p,FieldRation r,Stock stock,int wraps,boolean warm,boolean kit){
        p.sendSystemMessage(Component.empty().append(name(r.item)).append(" ×"+stock.ready()+" · "+r.label+
            " "+r.duration(kit,warm)/20+" 秒 · 燃烧的营火旁或「"+r.mode.title+"」组合延时，不叠加。"));
        if(!RationRecipes.food(p,r))return Exchange.fail(p,"行粮物品或效果不符，请核对联动包并重新启动。");
        for(var route:Route.values()){
            boolean manual=route==Route.HAND;
            String title=manual?"手作 1 包":"加热搅拌 2 包";
            if(!stock.valid(route)){
                p.sendSystemMessage(Component.literal(title+" · 配方缺失或有变动，已跳过。").withStyle(ChatFormatting.RED));
                continue;
            }
            p.sendSystemMessage(Component.literal(title+" · ").append(bill(r.food,stock.foods(),route.yield)).append(" + ")
                .append(bill(manual?r.hand:r.basin,manual?stock.singles():stock.doubles(),1)).append(" + ").append(bill(WRAP,wraps,1)));
        }
        if(stock.handValid())p.sendSystemMessage(Component.literal("随身合成 · 上排放食材和配料，左下放纤维，右下留空。")
            .withStyle(ChatFormatting.GRAY));
        if(r==DIVE && Exchange.loaded.coast()){
            var sea=CoastRoutes.live(p);
            if(sea.cod() || sea.salmon()){
                var fish=sea.cod() && sea.salmon()?"熟鳕鱼或熟鲑鱼":sea.cod()?"熟鳕鱼":"熟鲑鱼";
                var line=Component.literal("沿海热搅拌 · "+fish+"一条、干海带两片、甜浆果、河豚、工业大麻纤维各一份 → 一包")
                    .append(action("留鱼问价","market coast"));
                if(StationSurvey.tasksEnabled())line.append(action("厨房备餐","depot plan build coast"));
                p.sendSystemMessage(line);
            }
        }
        upstream(p,r,stock);
        var batches=stock.maximum(wraps);
        p.sendSystemMessage(Component.literal("按原有手作和搅拌配方最多 "+batches.total()+" 包（搅拌 "+batches.mix()+" 批，手作 "+batches.hand()+" 次）。"));
        p.sendSystemMessage(Component.literal("随身/单批需用 · 查背包和副手的普通原料，不含附加数据。设备与热源另备。")
            .withStyle(ChatFormatting.GRAY).append(action("看全部","food")));
        return 1;
    }
}
