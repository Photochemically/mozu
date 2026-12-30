package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.items.wrapper.RecipeWrapper;
import static net.minecraft.commands.Commands.literal;
import static dev.expedition.exchange.FieldFind.*;
import static dev.expedition.exchange.ForgeGuide.sample;

/** Evaluate only on explicit command. No inventory writes, no recipe assembly and no chunk reads. */
final class FindShelf {
    private FindShelf(){}
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("finds").executes(c->show(c.getSource().getPlayerOrException(),null));
        for(var f:values())root.then(literal(f.mode.key()).executes(c->show(c.getSource().getPlayerOrException(),f)));
        return root;
    }
    record Check(int items,int mills,int crushers){
        boolean ok(){return items==4 && mills==12 && crushers==12;}
        String summary(){return " · 显迹粉 "+items+"/4 · 石磨 "+mills+"/12 · 粉碎机 "+crushers+"/12";}
    }
    static Check check(ServerPlayer p){
        int items=0,mills=0,crushers=0;
        for(var f:values()){
            if(!sample(f.item).isEmpty() && sample(f.item).getMaxStackSize()==16)items++;
            for(var s:f.sources){
                var route=supply(p,f,s,0);
                if(route.mill())mills++;
                if(route.energy()>0)crushers++;
            }
        }
        return new Check(items,mills,crushers);
    }
    private static Map<String,Integer> inventory(ServerPlayer p){
        var stock=new HashMap<String,Integer>();
        for(var group:List.of(p.getInventory().items,p.getInventory().offhand))for(var stack:group){
            if(stack.isEmpty() || stack.getCount()>stack.getMaxStackSize())continue;
            var id=SilentParts.key(stack);
            if(!stack.hasTag() || of(id)!=null || id.equals("minecraft:spyglass"))stock.merge(id,stack.getCount(),Integer::sum);
        }
        return stock;
    }
    private static Component name(String id){
        var stack=sample(id);
        return stack.isEmpty()?Component.literal(id).withStyle(ChatFormatting.RED):stack.getHoverName();
    }
    private static int show(ServerPlayer p,FieldFind only){
        if(!Exchange.loaded.finds())return Exchange.fail(p,"显迹粉未启用");
        var stock=inventory(p);
        var kits=CampMeal.equipped(p);
        p.sendSystemMessage(Component.literal("副手拿粉，蹲下用主手举望远镜。只看露出的目标，命中才耗 1 份。")
            .withStyle(ChatFormatting.GOLD).append(DepartureDesk.link(only==null?null:only.mode)));
        if(!stock.containsKey("minecraft:spyglass"))
            p.sendSystemMessage(Component.literal("缺望远镜 · 备紫水晶碎片 1、铜锭 2").withStyle(ChatFormatting.GRAY));
        for(var f:values()){
            if(only!=null && f!=only)continue;
            var sources=f.sources.stream().map(s->supply(p,f,s,stock.getOrDefault(s.id(),0))).toList();
            boolean kit=kits.contains(f.mode);
            int possible=sources.stream().mapToInt(Supply::possible).sum();
            var line=Component.empty().append(name(f.item)).append(" ×"+stock.getOrDefault(f.item,0))
                .append(" · 可制 "+possible+" · "+FieldLens.range(kit)+" 格 "+FieldLens.limit(kit,DiscoveryDesk.trained(p,f.mode))+" 处");
            if(only==null)line.append(Exchange.action(f.mode.title+"用料","finds "+f.mode.key()));
            if(sources.stream().anyMatch(s->!s.mill() || s.energy()==0))
                line.append(Component.literal(" · 路线缺失或变更").withStyle(ChatFormatting.YELLOW));
            p.sendSystemMessage(line);
            if(only==null)continue;
            p.sendSystemMessage(Component.literal(f.focus+" · "+(kit?"已配齐":"可搭配")+f.mode.title+"观测装备"));
            for(var row:sources){
                var source=row.source();
                var text=Component.empty().append(name(source.id())).append(" ×"+row.available())
                    .append(!row.mill() && row.energy()==0?" · 暂停估算":" · 每件出 "+source.count()+" 份")
                    .append(row.mill()?" · 石磨可用":" · 石磨未核实")
                    .append(row.energy()>0?" · 粉碎机 "+row.energy()+" FE/件":" · 粉碎机未核实");
                p.sendSystemMessage(text.withStyle(row.possible()>0?ChatFormatting.GREEN:ChatFormatting.GRAY));
            }
        }
        p.sendSystemMessage(Component.literal("只计背包与副手的普通原料。两种机器任选其一，用量不叠加。")
            .withStyle(ChatFormatting.GRAY));
        return 1;
    }
    static Supply supply(ServerPlayer p,FieldFind f,Source s,int n){
        boolean mill=false;
        int energy=0;
        try{if(ModList.get().isLoaded("create"))mill=Mill.matches(p,f,s);}
        catch(LinkageError|RuntimeException unavailable){mill=false;}
        try{if(ModList.get().isLoaded("immersiveengineering"))energy=Crusher.energy(p,f,s);}
        catch(LinkageError|RuntimeException unavailable){energy=0;}
        return new Supply(s,n,mill,energy);
    }
    private static boolean result(ItemStack stack,FieldFind f,Source s){
        return !stack.isEmpty() && stack.getMaxStackSize()==16 && stack.getCount()==s.count()
            && !stack.hasTag() && f.item.equals(SilentParts.key(stack));
    }
    // Ask each machine's native lookup which recipe would win after reload, including other data packs.
    private static final class Mill {
        static boolean matches(ServerPlayer p,FieldFind f,Source s){
            var handler=new ItemStackHandler(1);
            handler.setStackInSlot(0,sample(s.id()));
            Object found=com.simibubi.create.AllRecipeTypes.MILLING.find(new RecipeWrapper(handler),p.level()).orElse(null);
            if(!(found instanceof com.simibubi.create.content.kinetics.millstone.MillingRecipe r)
                    || found.getClass()!=com.simibubi.create.content.kinetics.millstone.MillingRecipe.class
                    || !r.getId().toString().equals(f.recipe(s,true)) || r.getIngredients().size()!=1
                    || !RationRecipes.exact(r.getIngredients().get(0),s.id()) || r.getProcessingDuration()!=180
                    || !r.getFluidIngredients().isEmpty() || !r.getFluidResults().isEmpty())return false;
            var rolls=r.getRollableResults();
            return rolls.size()==1 && rolls.get(0).getChance()==1f && result(rolls.get(0).getStack(),f,s);
        }
    }
    private static final class Crusher {
        static int energy(ServerPlayer p,FieldFind f,Source s){
            var r=blusunrize.immersiveengineering.api.crafting.CrusherRecipe.findRecipe(p.level(),sample(s.id()));
            if(r==null || r.getClass()!=blusunrize.immersiveengineering.api.crafting.CrusherRecipe.class
                    || !r.getId().toString().equals(f.recipe(s,false)) || !RationRecipes.exact(r.input,s.id())
                    || !r.secondaryOutputs.isEmpty() || !result(r.output.get(),f,s))return 0;
            return Math.max(0,r.getTotalProcessEnergy());
        }
    }
}
