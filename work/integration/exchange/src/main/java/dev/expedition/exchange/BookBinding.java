package dev.expedition.exchange;

import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import static dev.expedition.exchange.ForgeGuide.sample;

/** Only ordinary books accepted by the live shelf recipe. Water is an external requirement, never stock. */
final class BookBinding {
    private BookBinding(){}
    static final String BOOK="minecraft:book",PAPER="minecraft:paper";
    enum Route {
        BOARD("create:crafting/appliances/book","create:cardboard","纸板装订"),
        CLOTH("expedition:library_cloth","immersiveengineering:hemp_fabric","麻布冲压"),
        HIDE("minecraft:book","minecraft:leather","皮革装订"),
        WOOD("expedition:farm_paper","immersiveengineering:dust_wood","木屑"),
        FLAX("expedition:library_flax","silentgear:flax_fiber","亚麻纤维"),
        HEMP("expedition:library_hemp","immersiveengineering:hemp_fiber","工业大麻纤维");
        final String key,input,title;
        Route(String key,String input,String title){this.key=key;this.input=input;this.title=title;}

        boolean active(Level level){
            try{
                var recipe=level.getRecipeManager().byKey(ResourceLocation.parse(key)).orElse(null);
                if(recipe==null || recipe.getIngredients().size()!=4)return false;
                boolean pulp=PULP.contains(this);
                var cost=new ArrayList<ItemStack>();
                for(int i=0;i<4;i++)cost.add(sample(pulp || i==0?input:PAPER));
                if(cost.stream().anyMatch(s->s.isEmpty() || s.hasCraftingRemainingItem()) ||
                    recipe.getIngredients().stream().anyMatch(i->!i.isSimple()) ||
                    !BenchPlan.price(recipe.getIngredients(),cost,ItemStack::getCount,Ingredient::test).ready())return false;
                if(this==BOARD || this==HIDE){
                    if(recipe.getClass()!=ShapelessRecipe.class)return false;
                    var out=recipe.getResultItem(level.registryAccess());
                    return out.getCount()==1 && ItemStack.isSameItemSameTags(out,sample(BOOK));
                }
                return Press.check(recipe,pulp);
            }catch(RuntimeException|LinkageError unavailable){return false;}
        }
    }
    static final List<Route> COVERS=List.of(Route.BOARD,Route.CLOTH,Route.HIDE);
    static final List<Route> PULP=List.of(Route.WOOD,Route.FLAX,Route.HEMP);
    private static final class Press {
        static boolean check(Recipe<?> raw,boolean pulp){
            if(!(raw instanceof com.simibubi.create.content.kinetics.mixer.CompactingRecipe recipe)
                || raw.getClass()!=com.simibubi.create.content.kinetics.mixer.CompactingRecipe.class
                || !recipe.getRequiredHeat().name().equals("NONE") || !recipe.getFluidResults().isEmpty()
                || recipe.getRollableResults().size()!=1 || recipe.getFluidIngredients().size()!=(pulp?1:0))return false;
            var output=recipe.getRollableResults().get(0);
            if(output.getChance()!=1 || output.getStack().getCount()!=(pulp?2:1)
                || !ItemStack.isSameItemSameTags(output.getStack(),sample(pulp?PAPER:BOOK)))return false;
            if(!pulp)return true;
            var water=recipe.getFluidIngredients().get(0);
            return water.getRequiredAmount()==1000 && !water.getMatchingFluidStacks().isEmpty()
                && FieldRation.Base.matchesFluid(water.serialize(),1000,"minecraft:water");
        }
    }

    // Return the number of books that can actually be bound using the present dry stock.
    static int prepare(StationPlan plan,StationPlan.Row row,int count,Set<Route> routes){
        var covers=COVERS.stream().filter(routes::contains).toList();
        if(covers.isEmpty())return 0;
        int ready=0;
        for(var route:covers){
            int n=Math.min(count-ready,Math.min(plan.left(route.input),plan.left(PAPER)/3));
            if(n==0)continue;
            plan.hold(row,route.input,n);
            plan.hold(row,PAPER,3*n);
            row.make(route.title,BOOK,n,0);
            ready+=n;
        }
        int missing=count-ready;
        if(missing==0)return ready;
        var bill=new LinkedHashMap<String,Integer>();
        int left=missing;
        for(var route:covers){
            int n=Math.min(left,plan.left(route.input));
            if(n>0)bill.put(route.input,n);
            left-=n;
        }
        if(left>0)bill.merge(covers.get(0).input,left,Integer::sum);
        int sheets=missing*3;
        int onHand=Math.min(plan.left(PAPER),sheets);
        int deficit=sheets-onHand;
        int paper=onHand+pulp(plan,row,deficit,routes,bill);
        if(paper>0)bill.put(PAPER,paper);
        plan.option(row,BOOK,missing,bill);
        row.notes.add("或先备纸和封面，再装订 "+missing+" 本普通书。每本三张纸配一份封面，麻布需冲压。");
        return ready;
    }

    // A conditional option, not a credit. Both charts and binding share the same pool of fibres.
    static int pulp(StationPlan plan,StationPlan.Row row,int deficit,Set<Route> routes,Map<String,Integer> bill){
        int runs=0;
        var pulp=new ArrayList<String>();
        for(var route:PULP)if(routes.contains(route) && deficit>0){
            int n=Math.min(plan.left(route.input)/4,(deficit+1)/2);
            if(n==0)continue;
            bill.put(route.input,n*4);
            pulp.add(route.title+" ×"+(n*4));
            runs+=n;
            deficit-=n*2;
        }
        if(runs>0)row.notes.add("若另供水 "+runs*1000+" mB，可先分批冲压"+String.join("、",pulp)+
            "，共得纸 "+runs*2+" 张"+(deficit<0?"，余 1 张":"")+"。未计成品。");
        return Math.max(0,deficit);
    }
}
