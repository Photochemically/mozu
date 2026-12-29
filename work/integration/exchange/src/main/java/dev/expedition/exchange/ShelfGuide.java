package dev.expedition.exchange;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.ShapedRecipe;
import static net.minecraft.commands.Commands.literal;

/** Compare a pair of loaded recipes, never build a menu or mutate inventory. */
final class ShelfGuide {
    private ShelfGuide(){}
    private record Family(String path,String part,String prior){
        ResourceLocation recipe(boolean industrial){
            return ResourceLocation.parse((industrial?"expedition:workshop_":"apotheosis:")+path);
        }
        boolean replaced(int index){
            return path.startsWith("rectifier")?index==3||index==5:index==6||index==8;
        }
    }
    private static final List<Family> FAMILIES=List.of(
        new Family("rectifier","create:electron_tube",null),
        new Family("rectifier_t2","immersiveengineering:component_steel","rectifier"),
        new Family("filtering_shelf","create:filter",null),
        new Family("sightshelf","create:precision_mechanism",null),
        new Family("sightshelf_t2","silentgear:tyrian_steel_ingot","sightshelf"),
        new Family("treasure_shelf","silentgear:blaze_gold_ingot",null),
        new Family("library","immersiveengineering:component_electronic_adv",null)
    );
    private static Family find(String key){
        return FAMILIES.stream().filter(f->f.path().equals(key)).findFirst().orElseThrow();
    }
    private static final List<Family> PARTNERS=List.of(find("filtering_shelf"),find("treasure_shelf"));
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("shelves").executes(c->list(c.getSource().getPlayerOrException()));
        for(var f:FAMILIES)root.then(literal(f.path()).executes(c->detail(c.getSource().getPlayerOrException(),f)));
        var both=literal("together");
        for(var f:PARTNERS)both.then(literal(f.path()).executes(c->together(c.getSource().getPlayerOrException(),f)));
        return root.then(both);
    }
    static boolean available(ServerPlayer player){
        var manager=player.server.getRecipeManager();
        return FAMILIES.stream().anyMatch(f->manager.byKey(f.recipe(true)).isPresent()
            && manager.byKey(f.recipe(false)).isPresent());
    }
    record Pair(ItemStack output,List<Ingredient> original,List<Ingredient> industrial){}
    private static ShapedRecipe recipe(ServerPlayer p,Family f,boolean industrial){
        var current=p.server.getRecipeManager().byKey(f.recipe(industrial)).orElse(null);
        if(!(current instanceof ShapedRecipe r) || r.getClass()!=ShapedRecipe.class || r.getWidth()!=3 || r.getHeight()!=3)return null;
        var result=r.getResultItem(p.server.registryAccess());
        if(result.getCount()!=1 || !ItemStack.isSameItemSameTags(result,example(f.recipe(false).toString())))return null;
        return r;
    }
    private static ItemStack example(String item){return Exchange.stack(new Catalog.Bundle(item,1));}
    static Pair lookup(ServerPlayer p,String path){return lookup(p,find(path));}
    private static Pair lookup(ServerPlayer p,Family f){
        var plain=recipe(p,f,false);
        var machine=recipe(p,f,true);
        if(plain==null || machine==null)return null;
        var a=plain.getIngredients();
        var b=machine.getIngredients();
        if(a.size()!=9 || b.size()!=9)return null;
        var fresh=example(f.part());
        if(fresh.isEmpty())return null;
        var marked=fresh.copy();
        marked.getOrCreateTag().putString("SGear_Grade","S");
        for(int i=0;i<9;i++){
            var left=a.get(i);
            var right=b.get(i);
            if(left.getItems().length==0 || right.getItems().length==0)return null;
            if(f.replaced(i)){
                if(left.test(fresh) || !right.test(fresh) || right.test(marked) || right.getItems().length!=1)return null;
            }else if(!left.toJson().equals(right.toJson()))return null;
        }
        if(f.prior()!=null && !a.get(4).test(example("apotheosis:"+f.prior())))return null;
        return new Pair(plain.getResultItem(p.server.registryAccess()),List.copyOf(a),List.copyOf(b));
    }
    private static List<ItemStack> contents(ServerPlayer p){
        var items=p.getInventory().items;
        return items.subList(0,Math.min(36,items.size()));
    }
    private static BenchPlan.Bill<Ingredient> price(ServerPlayer p,List<Ingredient> grid){
        return BenchPlan.price(grid,contents(p),ItemStack::getCount,Ingredient::test);
    }
    static MutableComponent label(Ingredient ingredient){
        var choices=ingredient.getItems();
        if(choices.length==1){
            var stack=choices[0];
            var name=Component.empty().append(stack.getHoverName());
            if(stack.getTag()!=null)switch(stack.getTag().getString("Potion")){
                case "minecraft:night_vision" -> name.append("（普通）");
                case "minecraft:long_night_vision" -> name.append("（延长）");
            }
            return name;
        }
        if(ingredient.test(example("apotheosis:infused_hellshelf")))return Component.literal("灌注书架");
        return Component.empty().append(choices[0].getHoverName()).append("等");
    }
    private static MutableComponent summary(BenchPlan.Bill<Ingredient> bill){
        if(bill.ready())return Component.literal("备齐").withStyle(ChatFormatting.GREEN);
        return Component.literal("缺 "+bill.missing().size()+" 份").withStyle(ChatFormatting.YELLOW);
    }
    private static int list(ServerPlayer p){
        int displayed=0;
        var live=new LinkedHashMap<Family,Pair>();
        for(var f:FAMILIES){
            var pair=lookup(p,f);
            if(pair==null)continue;
            live.put(f,pair);
            if(displayed++==0)p.sendSystemMessage(Component.literal("附魔工坊 · 主背包每次只估一件，点备料查看缺项。"));
            p.sendSystemMessage(Component.empty().append(pair.output().getHoverName())
                .append(" · 原方 ").append(summary(price(p,pair.original())))
                .append(" · 工业 ").append(summary(price(p,pair.industrial())))
                .append(Exchange.action("备料","shelves "+f.path())));
        }
        var library=live.get(find("library"));
        if(library!=null){
            var actions=Component.empty();
            for(var f:PARTNERS){
                var other=live.get(f);
                if(other!=null)actions.append(Exchange.action(other.output().getHoverName(),"shelves together "+f.path()));
            }
            if(!actions.getSiblings().isEmpty())p.sendSystemMessage(Component.literal("和")
                .append(library.output().getHoverName()).append("一起备料").append(actions));
        }
        return displayed==0?Exchange.fail(p,"当前没有可核对的附魔工坊配方。"):1;
    }
    static MutableComponent details(String title,BenchPlan.Bill<Ingredient> bill){
        var line=Component.literal(title+" · ").append(summary(bill));
        var groups=new LinkedHashMap<com.google.gson.JsonElement,List<Ingredient>>();
        for(var cell:bill.deficits())groups.computeIfAbsent(cell.toJson(),k->new ArrayList<>()).add(cell);
        for(var group:groups.values())line.append("  ").append(label(group.get(0))).append(" ×"+group.size());
        return line;
    }
    private static int together(ServerPlayer p,Family other){
        var left=lookup(p,find("library"));
        var right=lookup(p,other);
        if(left==null || right==null)return Exchange.fail(p,"组合中的配方已关闭或有变动，请查当前合成表。");
        var best=BenchPlan.together(left.original(),left.industrial(),right.original(),right.industrial(),
            contents(p),ItemStack::getCount,Ingredient::test);
        p.sendSystemMessage(Component.empty().append(left.output().getHoverName())
            .append(Exchange.action(best.start()?"工业":"原方","shelves library"))
            .append(" ＋ ").append(right.output().getHoverName())
            .append(Exchange.action(best.upgrade()?"工业":"原方","shelves "+other.path())));
        p.sendSystemMessage(details("两件合计 · 缺料最少",best.bill()));
        p.sendSystemMessage(Component.literal("各做一件，先给专用格留料，再用余下的书架做图书馆。不扣材料。")
            .append(Exchange.action("返回","shelves")));
        return 1;
    }
    private static int detail(ServerPlayer p,Family f){
        var pair=lookup(p,f);
        if(pair==null)return Exchange.fail(p,"配方已关闭或有变动，请查当前合成表。");
        int slot=f.replaced(3)?3:6;
        p.sendSystemMessage(Component.empty().append(pair.output().getHoverName())
            .append(slot==3?" · 中排左右":" · 底排两角").append("各用 ")
            .append(label(pair.industrial().get(slot))).append(" 代替 ").append(label(pair.original().get(slot)))
            .append(Exchange.action("返回","shelves")));
        p.sendSystemMessage(details("原方",price(p,pair.original())));
        p.sendSystemMessage(details("工业",price(p,pair.industrial())));
        if(f.path().equals("rectifier") || f.path().equals("library"))
            p.sendSystemMessage(Exchange.action("展开工业用料","precision parts "+f.path()));
        if(f.path().equals("library"))p.sendSystemMessage(Component.literal("四格可混放灌注下界、灌注海洋和已激活的深暗书架。"));
        if(f.prior()!=null && contents(p).stream().noneMatch(pair.original().get(4)::test)){
            for(var prev:FAMILIES)if(prev.path().equals(f.prior())){
                var parent=lookup(p,prev);
                if(parent!=null)chain(p,pair,parent,f.prior());
                break;
            }
        }
        if(f.path().equals("sightshelf_t2") && ForgeGuide.available(p))
            p.sendSystemMessage(Component.literal("工业路线会占用以太装备的辅料。")
                .append(Exchange.action("和缺件合算","forge fill sight")));
        p.sendSystemMessage(Component.literal("不扣材料。替代件需无附加数据。"));
        return 1;
    }
    private static void chain(ServerPlayer p,Pair target,Pair parent,String prior){
        var best=BenchPlan.chain(parent.original(),parent.industrial(),target.original(),target.industrial(),
            contents(p),ItemStack::getCount,Ingredient::test);
        String route=(best.start()?"工业":"原方")+" → "+(best.upgrade()?"工业":"原方");
        p.sendSystemMessage(Component.literal("缺前置，先做 ").append(parent.output().getHoverName())
            .append(Exchange.action("看前置","shelves "+prior)));
        p.sendSystemMessage(details("两步缺料最少 · "+route,best.bill()));
    }
}
