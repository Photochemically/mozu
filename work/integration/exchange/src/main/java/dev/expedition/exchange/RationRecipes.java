package dev.expedition.exchange;

import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.minecraftforge.fml.ModList;
import static dev.expedition.exchange.FieldRation.Route;
import static dev.expedition.exchange.ForgeGuide.sample;

/** Inspect only the eight live recipes for a read-only estimate. No rolling or assembling results. */
final class RationRecipes {
    private RationRecipes(){}

    static boolean food(ServerPlayer p,FieldRation ration){
        try{return CampMeal.matches(ration,sample(ration.item),p);}
        catch(RuntimeException|LinkageError incompatible){return false;}
    }

    static boolean valid(ServerPlayer p,FieldRation ration,Route route){
        try {
            Recipe<?> recipe=p.server.getRecipeManager().byKey(ResourceLocation.parse(ration.recipe(route))).orElse(null);
            if(recipe==null)return false;
            var cells=recipe.getIngredients();
            var expected=ration.ingredients(route);
            var costs=new ArrayList<String>();
            if(route==Route.HAND){
                if(recipe.getClass()!=ShapedRecipe.class || !(recipe instanceof ShapedRecipe shaped)
                    || shaped.getWidth()!=2 || shaped.getHeight()!=2 || cells.size()!=4 || !cells.get(3).isEmpty()
                    || !output(recipe.getResultItem(p.serverLevel().registryAccess()),ration,route))return false;
            }else if(!ModList.get().isLoaded("create") || cells.size()!=4 || !Create.valid(recipe,ration))return false;
            for(var cell:cells){
                if(cell.isEmpty())continue;
                var stacks=cell.getItems();
                if(stacks.length!=1)return false;
                var id=SilentParts.key(stacks[0]);
                if(!expected.contains(id) || !exact(cell,id))return false;
                costs.add(id);
            }
            if(route==Route.HAND)return costs.equals(expected);
            for(String id:expected)if(!costs.remove(id))return false;
            return costs.isEmpty();
        }catch(RuntimeException|LinkageError incompatible){return false;}
    }

    private static boolean output(ItemStack stack,FieldRation r,Route route){
        return stack.getCount()==route.yield && !stack.hasTag() && r.item.equals(SilentParts.key(stack));
    }

    static int amount(ServerPlayer player,FieldRation r){
        if(!ModList.get().isLoaded("create"))return 0;
        try {
            var recipe=player.server.getRecipeManager().byKey(ResourceLocation.parse(r.base().recipe())).orElse(null);
            return recipe==null?0:Create.amount(recipe,r);
        }catch(RuntimeException|LinkageError incompatible){return 0;}
    }

    private static boolean exact(Ingredient cell,String id){
        var json=cell.toJson();
        if(!cell.isSimple() || !json.isJsonObject() || json.getAsJsonObject().size()!=1 || cell.getItems().length!=1
            || !json.getAsJsonObject().has("item") || !id.equals(json.getAsJsonObject().get("item").getAsString()))return false;
        var stack=sample(id);
        return !stack.isEmpty() && !stack.hasCraftingRemainingItem() && cell.test(stack);
    }

    private static final class Create {
        static int amount(Recipe<?> recipe,FieldRation r){
            var base=r.base();
            var cells=recipe.getIngredients();
            if(base.input()==null){
                if(recipe.getClass()!=com.simibubi.create.content.kinetics.mixer.CompactingRecipe.class || !cells.isEmpty())return 0;
            }else if(recipe.getClass()!=com.simibubi.create.content.fluids.transfer.FillingRecipe.class
                || cells.size()!=1 || !exact(cells.get(0),base.input()))return 0;
            var processing=(com.simibubi.create.content.processing.recipe.ProcessingRecipe<?>)recipe;
            var outputs=processing.getRollableResults();
            if(outputs.size()!=1 || outputs.get(0).getChance()!=1 || !processing.getFluidResults().isEmpty()
                || processing.getFluidIngredients().size()!=1
                || processing.getRequiredHeat()!=com.simibubi.create.content.processing.recipe.HeatCondition.NONE)return 0;
            var stack=outputs.get(0).getStack();
            if(stack.getCount()!=1 || stack.hasTag() || !r.food.equals(SilentParts.key(stack)))return 0;
            var in=processing.getFluidIngredients().get(0);
            int amount=in.getRequiredAmount();
            if(!base.matchesFluid(in.serialize(),amount) || in.getMatchingFluidStacks().isEmpty())return 0;
            return amount;
        }
        static boolean valid(Recipe<?> recipe,FieldRation r){
            if(!(recipe instanceof com.simibubi.create.content.kinetics.mixer.MixingRecipe mix)
                || recipe.getClass()!=com.simibubi.create.content.kinetics.mixer.MixingRecipe.class)return false;
            var rolls=mix.getRollableResults();
            return mix.getRequiredHeat()==com.simibubi.create.content.processing.recipe.HeatCondition.HEATED
                && mix.getFluidIngredients().isEmpty() && mix.getFluidResults().isEmpty()
                && rolls.size()==1 && Float.compare(rolls.get(0).getChance(),1f)==0
                && output(rolls.get(0).getStack(),r,Route.MIX);
        }
    }
}
