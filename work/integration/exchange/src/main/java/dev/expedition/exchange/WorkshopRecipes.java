package dev.expedition.exchange;

import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.WorkshopPrep.*;
import static dev.expedition.exchange.WorkFloor.*;

/** Narrow, demand-driven bridges into existing farm, orchard, library and food recipes. */
record WorkshopRecipes(ServerPlayer player,MidPlan.Stock stock) {
    private static final String STICK="#forge:rods/wooden",STRING="minecraft:string",
        ROCK="minecraft:cobblestone",BASE_STONE="minecraft:stone",CANE="minecraft:sugar_cane",
        BAMBOO="minecraft:bamboo",MASONRY="#minecraft:stone_crafting_materials";

    List<Route> find(String id){
        var out=new ArrayList<Route>();
        switch(id){
            case BENCH -> shape(out,id,1,2,BOARD,BOARD,BOARD,BOARD);
            case VANILLA_LOOM -> shape(out,id,1,2,STRING,STRING,BOARD,BOARD);
            case SCAFFOLD -> shape(out,id,6,3,BAMBOO,STRING,BAMBOO,BAMBOO,EMPTY,BAMBOO,BAMBOO,EMPTY,BAMBOO);
            case OVEN -> shape(out,id,1,3,MASONRY,MASONRY,MASONRY,MASONRY,EMPTY,MASONRY,MASONRY,MASONRY,MASONRY);
            case FURNACE -> shape(out,id,1,3,INGOT,INGOT,INGOT,INGOT,OVEN,INGOT,STONE,STONE,STONE);
            case "minecraft:smithing_table" -> shape(out,id,1,2,INGOT,INGOT,BOARD,BOARD,BOARD,BOARD);
            case "minecraft:shears" -> shape(out,id,1,2,EMPTY,INGOT,INGOT,EMPTY);
            case STICK -> {
                if(tagged("minecraft:stick",id))shape(out,"minecraft:stick",4,1,BOARD,BOARD);
            }
            case "#forge:stripped_logs" -> {
                var press=stock.sites().get(PRESS_LINE);
                if(press!=null&&press.level()==WorkFloor.Level.READY)
                    for(var log:OrchardPlan.LOGS)if(!log.stripped()&&stock.has(log.input())
                            &&tagged(log.bare(),id)&&OrchardRoutes.strip(player,log))
                        out.add(new Route(log.bare(),1,PRESS_LINE,Map.of(log.input(),1),"水",250));
            }
            case BOARD -> {
                for(var log:OrchardPlan.LOGS)if(!log.stripped()&&stock.has(log.input())
                        &&tagged(log.board(),BOARD)&&OrchardRoutes.hand(player,log))
                    out.add(new Route(log.board(),4,HAND,Map.of(log.input(),1)));
            }
            case "minecraft:black_dye" -> single(out,id,id,1,"minecraft:ink_sac",HAND);
            case BLUE_DYE -> {
                String dye="minecraft:blue_dye";
                if(tagged(dye,id)){
                    single(out,dye,dye,1,"minecraft:lapis_lazuli",HAND);
                    single(out,"minecraft:blue_dye_from_cornflower",dye,1,"minecraft:cornflower",HAND);
                }
            }
            case STONE -> single(out,id,id,1,BASE_STONE,OVEN);
            case BASE_STONE -> single(out,id,id,1,ROCK,OVEN);
            case IRON_BAR,INGOT -> {
                if(tagged(INGOT,IRON_BAR))
                    single(out,"minecraft:iron_ingot_from_smelting_raw_iron",INGOT,1,"minecraft:raw_iron",OVEN);
            }
            case IRON -> {
                if(tagged("create:iron_sheet",IRON)&&Iron.valid(player))
                    out.add(new Route("create:iron_sheet",1,RAM,Map.of(IRON_BAR,1)));
            }
            case "minecraft:golden_carrot" -> {
                String g="minecraft:gold_nugget";
                shape(out,id,1,3,g,g,g,g,"minecraft:carrot",g,g,g,g);
            }
            case "minecraft:gold_nugget" -> single(out,id,id,9,"minecraft:gold_ingot",HAND);
            case "minecraft:iron_nugget" -> single(out,id,id,9,INGOT,HAND);
            case BookBinding.PAPER -> {
                shape(out,id,3,3,CANE,CANE,CANE);
                for(var r:BookBinding.PULP)if(stock.has(r.input)&&r.active(player.level()))
                    out.add(new Route(id,2,PRESS_LINE,Map.of(r.input,4),"水",1000));
            }
            case "minecraft:bread" -> {
                if(KitchenPrep.Route.BREAD.active(player.level()))out.add(new Route(id,1,BENCH,Map.of("minecraft:wheat",3)));
            }
            default -> {
                for(var meal:FieldRation.values())if(id.equals(meal.food)){
                    int amount=RationRecipes.amount(player,meal);
                    if(amount<=0)continue;
                    var base=meal.base();
                    out.add(base.input()==null?new Route(id,1,PRESS_LINE,Map.of(),base.label(),amount):
                        new Route(id,1,SPOUT,Map.of(base.input(),1),base.label(),amount));
                }
            }
        }
        return List.copyOf(out);
    }
    private boolean tagged(String item,String tag){
        return tag.equals(MidProbe.uniqueTag(ForgeGuide.sample(item)));
    }
    private boolean same(Recipe<?> r,String output,int count){
        var stack=r.getResultItem(player.level().registryAccess());
        return !stack.isEmpty()&&stack.getCount()==count&&ItemStack.isSameItemSameTags(stack,ForgeGuide.sample(output));
    }
    private void shape(List<Route> out,String output,int amount,int width,String... cells){
        try{
            var raw=player.server.getRecipeManager().byKey(ResourceLocation.parse(output)).orElse(null);
            int height=cells.length/width;
            if(!(raw instanceof ShapedRecipe r)||r.getClass()!=ShapedRecipe.class||r.getWidth()!=width||r.getHeight()!=height
                    ||!same(r,output,amount)||r.getIngredients().size()!=cells.length)return;
            var costs=new HashMap<String,Integer>();
            for(int i=0;i<cells.length;i++){
                var slot=r.getIngredients().get(i);
                if(!MidProbe.matches(slot,cells[i]))return;
                if(cells[i].isEmpty())continue;
                if(cells[i].equals(MASONRY)&&!slot.test(ForgeGuide.sample(ROCK)))return;
                costs.merge(cells[i].equals(MASONRY)?ROCK:cells[i],1,Integer::sum);
            }
            out.add(new Route(output,amount,Math.max(width,height)<=2?HAND:BENCH,costs));
        }catch(RuntimeException|LinkageError unsupported){ /* omit this route only */ }
    }
    private void single(List<Route> out,String key,String output,int amount,String input,String station){
        try{
            var r=player.server.getRecipeManager().byKey(ResourceLocation.parse(key)).orElse(null);
            if(r!=null&&r.getClass()==(station.equals(OVEN)?SmeltingRecipe.class:ShapelessRecipe.class)
                    &&(!(r instanceof SmeltingRecipe smelt)||smelt.getCookingTime()>0)
                    &&r.getIngredients().size()==1&&MidProbe.matches(r.getIngredients().get(0),input)&&same(r,output,amount))
                out.add(new Route(output,amount,station,Map.of(input,1)));
        }catch(RuntimeException|LinkageError unsupported){ /* omit this route only */ }
    }
    private static final class Iron {
        static boolean valid(ServerPlayer p){
            try{
                var r=p.server.getRecipeManager().byKey(ResourceLocation.parse("create:pressing/iron_ingot")).orElse(null);
                return r instanceof com.simibubi.create.content.kinetics.press.PressingRecipe press
                    &&KineticRoute.duration(p.level(),"pressing/iron_ingot",ForgeGuide.sample(INGOT),"create:iron_sheet",1,false)>=0
                    &&press.getRequiredHeat()==com.simibubi.create.content.processing.recipe.HeatCondition.NONE
                    &&MidProbe.matches(press.getIngredients().get(0),IRON_BAR);
            }catch(RuntimeException|LinkageError unsupported){return false;}
        }
    }
}
