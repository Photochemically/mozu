package dev.expedition.exchange;

import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.*;
import static dev.expedition.exchange.Departure.Lamp;
import static dev.expedition.exchange.ForgeGuide.sample;

/** Only these simple vanilla bills may contribute to a trip. Recheck the live shaped grid on demand. */
final class DepartureLights {
    private DepartureLights(){}
    static final String MC="minecraft:";
    static final Set<String> WET=Set.of("lantern","soul_lantern","sea_lantern","glowstone",
            "shroomlight","jack_o_lantern","ochre_froglight","verdant_froglight","pearlescent_froglight");
    static final Set<String> DRY=Set.of("torch","soul_torch");
    static Departure.Lighting count(Map<String,Integer> bag,Map<String,Integer> raw){
        return new Departure.Lighting(WET.stream().mapToInt(id->bag.getOrDefault(MC+id,0)).sum(),
            DRY.stream().mapToInt(id->bag.getOrDefault(MC+id,0)).sum(),
            raw.getOrDefault(MC+"torch",0),raw.getOrDefault(MC+"stick",0),
            raw.getOrDefault(MC+"coal",0)+raw.getOrDefault(MC+"charcoal",0),raw.getOrDefault(MC+"iron_nugget",0),
            raw.getOrDefault(MC+"glowstone_dust",0),raw.getOrDefault(MC+"prismarine_shard",0),
            raw.getOrDefault(MC+"prismarine_crystals",0));
    }

    record Grid(int width,int count,String pattern){}
    static Grid grid(Lamp lamp){
        return switch(lamp){
            case TORCH -> new Grid(1,4,"FS");
            case LANTERN -> new Grid(3,1,"IIIITIIII");
            case GLOWSTONE -> new Grid(2,1,"GGGG");
            case SEA_LANTERN -> new Grid(3,1,"PCPCCCPCP");
        };
    }
    static String ingredient(char c){
        return MC+switch(c){
            case 'S' -> "stick";
            case 'I' -> "iron_nugget";
            case 'T' -> "torch";
            case 'G' -> "glowstone_dust";
            case 'P' -> "prismarine_shard";
            case 'C' -> "prismarine_crystals";
            default -> throw new IllegalArgumentException();
        };
    }
    // Forge 47 uses forge:rods/wooden instead of the vanilla stick in this slot.
    // An expanded tag never increases the counted stock: we only budget literal sticks.
    static boolean woodenRod(com.google.gson.JsonElement spec){
        return spec!=null && spec.isJsonObject() && spec.getAsJsonObject().size()==1
            && new com.google.gson.JsonPrimitive("forge:rods/wooden").equals(spec.getAsJsonObject().get("tag"));
    }
    static Set<Lamp> routes(ServerPlayer p){
        var routes=EnumSet.noneOf(Lamp.class);
        for(var lamp:Lamp.values()){
            try{if(valid(p,lamp))routes.add(lamp);}
            catch(RuntimeException|LinkageError unavailable){ /* Skip only the changed bill. */ }
        }
        return routes;
    }
    static boolean torch(ServerPlayer p){
        try{return valid(p,Lamp.TORCH);}
        catch(RuntimeException|LinkageError unavailable){return false;}
    }
    private static boolean valid(ServerPlayer p,Lamp lamp){
        var grid=grid(lamp);
        var id=MC+lamp.name().toLowerCase(Locale.ROOT);
        var recipe=p.server.getRecipeManager().byKey(ResourceLocation.parse(id)).orElse(null);
        if(!(recipe instanceof ShapedRecipe shaped) || recipe.getClass()!=ShapedRecipe.class
            || shaped.getWidth()!=grid.width || shaped.getHeight()*grid.width!=grid.pattern.length())return false;
        var out=shaped.getResultItem(p.serverLevel().registryAccess());
        if(out.isEmpty() || out.hasTag() || out.getCount()!=grid.count || !SilentParts.key(out).equals(id))return false;
        var cells=shaped.getIngredients();
        if(cells.size()!=grid.pattern.length())return false;
        for(int i=0;i<cells.size();i++){
            var cell=cells.get(i);
            char c=grid.pattern.charAt(i);
            if(c=='F'){
                if(!cell.isSimple() || cell.getItems().length!=2)return false;
                for(var fuel:List.of("coal","charcoal")){
                    var stack=sample(MC+fuel);
                    if(stack.isEmpty() || stack.hasCraftingRemainingItem() || !cell.test(stack))return false;
                }
            }else if(c=='S' && woodenRod(cell.toJson())){
                var stick=sample(ingredient(c));
                if(!cell.isSimple() || stick.isEmpty() || stick.hasCraftingRemainingItem() || !cell.test(stick))return false;
            }else if(!RationRecipes.exact(cell,ingredient(c)))return false;
        }
        return true;
    }
}
