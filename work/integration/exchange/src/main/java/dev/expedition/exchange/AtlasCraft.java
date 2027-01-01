package dev.expedition.exchange;

import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import static dev.expedition.exchange.ForgeGuide.sample;
import static dev.expedition.exchange.BookBinding.*;
import static dev.expedition.exchange.DepotRules.MC;

/** Verify manual routes against the active world. Never request a filled chart or a populated book. */
final class AtlasCraft {
    private AtlasCraft(){}
    static final String MAP=MC+"map",COMPASS=MC+"compass",INK=MC+"ink_sac",QUILL=MC+"writable_book",
        FEATHER=MC+"feather",FLUFF="silentgear:fluffy_feather";
    enum Manual {
        CHART(MAP,PAPER,PAPER,PAPER,PAPER,COMPASS,PAPER,PAPER,PAPER,PAPER),
        SCRIBE(QUILL,BOOK,INK,FEATHER), PLUME(FEATHER,FLUFF);
        final String product;
        final List<String> inputs;
        Manual(String product,String... inputs){this.product=product;this.inputs=List.of(inputs);}
        private boolean active(Level level){
            var recipe=level.getRecipeManager().byKey(ResourceLocation.parse(product)).orElse(null);
            if(recipe==null || recipe.getIngredients().size()!=inputs.size())return false;
            var out=recipe.getResultItem(level.registryAccess());
            if(out.getCount()!=1 || !ItemStack.isSameItemSameTags(out,sample(product)))return false;
            var stack=inputs.stream().map(ForgeGuide::sample).toList();
            var cells=recipe.getIngredients();
            if(stack.stream().anyMatch(s->s.isEmpty() || s.hasCraftingRemainingItem()) ||
                cells.stream().anyMatch(i->!i.isSimple()))return false;
            if(this==CHART){
                if(recipe.getClass()!=ShapedRecipe.class || ((ShapedRecipe)recipe).getWidth()!=3)return false;
                for(int i=0;i<9;i++)if(!cells.get(i).test(stack.get(i)))return false;
                return true;
            }
            return recipe.getClass()==ShapelessRecipe.class &&
                BenchPlan.price(cells,stack,ItemStack::getCount,Ingredient::test).ready();
        }
    }
    static Set<Manual> routes(Level level){
        var active=EnumSet.noneOf(Manual.class);
        for(var route:Manual.values())try{
            if(route.active(level))active.add(route);
        }catch(RuntimeException|LinkageError unavailable){ /* Only count the finished item. */ }
        return active;
    }

    static void plan(StationPlan plan,DepotTask.Purpose purpose,Set<Manual> recipes,StationPlan.Craft bench){
        if(!purpose.atlas())throw new IllegalArgumentException();
        var route=purpose==DepotTask.Purpose.CHART?Manual.CHART:Manual.SCRIBE;
        var row=plan.row(StationPlan.Job.SHOP);
        row.title=purpose.title;
        row.targets.put(route.product,1);
        if(plan.draw(row,route.product,1)==0)return;
        if(!recipes.contains(route)){
            row.gap(route.product,1);
            row.notes.add("未核实手作配方，只计现成的空白用品。");
            return;
        }
        if(route==Manual.CHART){
            row.gap(COMPASS,plan.draw(row,COMPASS,1));
            int gap=plan.draw(row,PAPER,8);
            row.gap(PAPER,gap);
            if(gap>0){
                var bill=new LinkedHashMap<String,Integer>();
                int rest=pulp(plan,row,gap,bench.bindings(),bill);
                if(rest<gap)plan.option(row,PAPER,gap-rest,bill);
            }
        }else{
            if(plan.draw(row,BOOK,1)>0)row.gap(BOOK,1-prepare(plan,row,1,bench.bindings()));
            row.gap(INK,plan.draw(row,INK,1));
            if(plan.draw(row,FEATHER,1)>0){
                if(recipes.contains(Manual.PLUME) && plan.left(FLUFF)>0){
                    plan.hold(row,FLUFF,1);
                    row.make("先换普通羽毛",FEATHER,1,0);
                }else row.gap(FEATHER,1);
            }
        }
        if(row.missing.isEmpty())row.make("工作台手作",route.product,1,0);
    }
}
