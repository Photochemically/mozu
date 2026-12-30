package dev.expedition.exchange;

import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.*;
import static dev.expedition.exchange.Catalog.Bundle;
import static dev.expedition.exchange.DepartureLights.MC;

/** Check single vanilla bills, including the supported Forge tags. Only the literal
 * ingredients below are budgeted. Never instantiate an output or invoke assemble. */
enum PackingTool {
    BRUSH("刷子","feather","copper_ingot","stick"),
    SPYGLASS("望远镜","amethyst_shard","copper_ingot","copper_ingot"),
    BOOK("普通书","paper","paper","paper","leather");

    final String title;
    final List<String> slots;
    final List<Bundle> ingredients;
    PackingTool(String title,String... slots){
        this.title=title;
        this.slots=Arrays.stream(slots).map(s->MC+s).toList();
        var bill=new LinkedHashMap<String,Integer>();
        this.slots.forEach(id->bill.merge(id,1,Integer::sum));
        ingredients=bill.entrySet().stream().map(e->new Bundle(e.getKey(),e.getValue())).toList();
    }
    enum State { READY, SHORT, UNCHECKED }
    record Bill(PackingTool tool,State state,List<Bundle> missing){
        Bill {missing=List.copyOf(missing);}
    }
    Bill budget(HaulPlan.Planner planner,boolean valid){
        if(!valid)return new Bill(this,State.UNCHECKED,List.of());
        var missing=new ArrayList<Bundle>();
        for(var c:ingredients){
            int gap=c.count()-planner.free(c.item());
            if(gap>0)missing.add(c.withCount(gap));
        }
        if(!missing.isEmpty())return new Bill(this,State.SHORT,missing);
        for(var c:ingredients)planner.hold(c.item(),c.count(),HaulPlan.Reason.CRAFT);
        return new Bill(this,State.READY,List.of());
    }
    static List<Bill> prepare(ServerPlayer p,PackingPlan next,CrewPersonal.Kit kit,HaulPlan.Planner planner){
        var list=new ArrayList<Bill>();
        for(var t:values()){
            boolean needed=switch(t){
                case BRUSH -> next.brush() && !kit.brush();
                case SPYGLASS -> next.glass(Exchange.loaded.finds()) && !kit.glass();
                case BOOK -> next.observe() && !kit.book();
            };
            if(needed)list.add(t.budget(planner,t.valid(p)));
        }
        return List.copyOf(list);
    }
    private boolean valid(ServerPlayer p){
        try{
            String id=MC+name().toLowerCase(Locale.ROOT);
            var recipe=p.server.getRecipeManager().byKey(ResourceLocation.parse(id)).orElse(null);
            if(recipe==null || recipe.getClass()!=(this==BOOK?ShapelessRecipe.class:ShapedRecipe.class)
                || recipe.getIngredients().size()!=slots.size())return false;
            var out=recipe.getResultItem(p.serverLevel().registryAccess());
            if(out.isEmpty() || out.hasTag() || out.getCount()!=1 || !SilentParts.key(out).equals(id))return false;
            if(this==BOOK){
                var rest=new ArrayList<>(slots);
                for(var cell:recipe.getIngredients()){
                    int found=-1;
                    for(int i=0;i<rest.size();i++)if(RationRecipes.exact(cell,rest.get(i))){found=i;break;}
                    if(found<0)return false;
                    rest.remove(found);
                }
                return rest.isEmpty();
            }
            if(!(recipe instanceof ShapedRecipe shaped) ||
                shaped.getWidth()!=1 || shaped.getHeight()!=3)return false;
            for(int i=0;i<slots.size();i++)if(!accept(shaped.getIngredients().get(i),slots.get(i)))return false;
            return true;
        }catch(RuntimeException | LinkageError unavailable){return false;}
    }
    private static boolean accept(Ingredient cell,String id){
        var spec=cell.toJson();
        if(!spec.isJsonObject() || !spec.getAsJsonObject().has("tag"))return RationRecipes.exact(cell,id);
        String expected=switch(id){
            case "minecraft:stick" -> "forge:rods/wooden";
            case "minecraft:copper_ingot" -> "forge:ingots/copper";
            case "minecraft:amethyst_shard" -> "forge:gems/amethyst";
            default -> "";
        };
        if(expected.isEmpty() || !cell.isSimple() || spec.getAsJsonObject().size()!=1
            || !new com.google.gson.JsonPrimitive(expected).equals(spec.getAsJsonObject().get("tag")))return false;
        var stack=ForgeGuide.sample(id);
        return !stack.isEmpty() && !stack.hasCraftingRemainingItem() && cell.test(stack);
    }
}
