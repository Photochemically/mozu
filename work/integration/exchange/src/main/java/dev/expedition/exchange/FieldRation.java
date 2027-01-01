package dev.expedition.exchange;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.Catalog.*;

/** Each row owns its food and catalysts. Only the wrapper is shared across rows. */
enum FieldRation {
    MINE(Mode.MINE,"sweet_roll","golden_carrot","ethereal_spirit","night_vision","夜视",90),
    DIVE(Mode.DIVE,"chocolate_glazed_berries","pufferfish","sea_terror_eye","water_breathing","水下呼吸",60),
    RUIN(Mode.RUIN,"honeyed_apple","magma_cream","fire_dust","fire_resistance","抗火",40),
    PATH(Mode.PATH,"bar_of_chocolate","phantom_membrane","phantom_powder","slow_falling","缓降",30);

    static final String WRAP="immersiveengineering:hemp_fiber";
    final Mode mode;
    final String item,food,hand,basin,effect,label;
    final int seconds;
    FieldRation(Mode mode,String food,String hand,String basin,String effect,String label,int seconds){
        this.mode=mode;
        this.item="kubejs:expedition_ration_"+mode.key();
        this.food="create:"+food;
        this.hand="minecraft:"+hand;
        this.basin="born_in_chaos_v1:"+basin;
        this.effect="minecraft:"+effect;
        this.label=label;
        this.seconds=seconds;
    }

    static FieldRation of(String item){
        for(var r:values())if(r.item.equals(item))return r;
        return null;
    }
    static boolean read(JsonElement data){
        var seen=EnumSet.noneOf(FieldRation.class);
        for(var row:entries(data,"rations")){
            var obj=row.getAsJsonObject();
            fields(obj,"mode","item","food","hand","basin","effect","seconds");
            var r=of(obj.get("item").getAsString());
            require(r!=null && seen.add(r) && r.mode.key().equals(obj.get("mode").getAsString())
                && r.food.equals(obj.get("food").getAsString()) && r.hand.equals(obj.get("hand").getAsString())
                && r.basin.equals(obj.get("basin").getAsString()) && r.effect.equals(obj.get("effect").getAsString())
                && r.seconds==integer(obj,"seconds",120),"Invalid ration");
        }
        require(seen.size()==values().length,"Incomplete provisions");
        return true;
    }

    int duration(boolean kit,boolean fire){return seconds*20+(kit||fire?seconds*10:0);}
    // Never turn a blocked base effect into a second application, extend stronger effects
    // or accumulate the old time. Native food effects are applied before Finish.
    int extension(int current,int amplifier,boolean kit,boolean fire){
        int target=duration(kit,fire);
        return (kit||fire) && amplifier==0 && current>=seconds*20 && current<target?target:0;
    }
    enum Route {
        HAND(1),MIX(2);
        final int yield;
        Route(int count){this.yield=count;}
    }
    String recipe(Route route){
        return "expedition:ration_"+mode.key()+(route==Route.MIX?"_mix":"");
    }
    List<String> ingredients(Route route){
        return route==Route.HAND?List.of(food,hand,WRAP):List.of(food,food,basin,WRAP);
    }
    // Read the first processing step only when a selected route is short of food.
    // Milk and honey are fluid tags, chocolate has an exact fluid ID.
    record Base(String recipe,String input,String fluid,String label){
        int missing(Route route,Stock bag){
            return bag.valid(route)?Math.max(0,route.yield-bag.foods()):0;
        }
        int millibuckets(int amount,int required){
            require(amount>0 && amount<=1000 && (required==1 || required==2),"Invalid upstream amount");
            return amount*required;
        }
        boolean matchesFluid(JsonObject data,int amount){return matchesFluid(data,amount,fluid);}
        static boolean matchesFluid(JsonObject data,int amount,String fluid){
            boolean tag=fluid.startsWith("#");
            String key=tag?"fluidTag":"fluid";
            if(!data.has(key) || data.has(tag?"fluid":"fluidTag") || amount<=0 || amount>1000
                || !data.get(key).isJsonPrimitive() || !data.get(key).getAsString().equals(tag?fluid.substring(1):fluid))return false;
            if(data.has("nbt")){
                var nbt=data.get("nbt");
                if(!(nbt.isJsonObject() && nbt.getAsJsonObject().size()==0)
                    && !(nbt.isJsonPrimitive() && nbt.getAsString().equals("{}")))return false;
            }
            return true;
        }
    }

    Base base(){
        return switch(this){
            case MINE -> new Base("create:filling/sweet_roll","minecraft:bread","#forge:milk","牛奶");
            case DIVE -> new Base("create:filling/chocolate_glazed_berries","minecraft:sweet_berries","create:chocolate","液态巧克力");
            case RUIN -> new Base("create:filling/honeyed_apple","minecraft:apple","#forge:honey","蜂蜜");
            case PATH -> new Base("create:compacting/chocolate",null,"create:chocolate","液态巧克力");
        };
    }

    record Stock(int ready,int foods,int singles,int doubles,boolean handValid,boolean mixValid){
        Stock {
            for(int n:new int[]{ready,foods,singles,doubles})require(n>=0 && n<=1_000_000,"Invalid supply count");
        }
        boolean valid(Route route){return route==Route.HAND?handValid:mixValid;}
        int batches(Route route,int wraps){
            int catalyst=route==Route.HAND?singles:doubles;
            return valid(route)?Math.min(Math.max(0,wraps),Math.min(catalyst,foods/route.yield)):0;
        }
        // Two foods per mix. Filling doubles first maximizes yield even with an odd last food.
        Batch maximum(int wraps){
            int mix=batches(Route.MIX,wraps);
            int hand=Math.min(batches(Route.HAND,wraps-mix),foods-2*mix);
            return new Batch(hand,mix);
        }
    }
    record Batch(int hand,int mix){
        int total(){return hand+mix*2;}
    }

    // One of each missing benefit before duplicates. Give active outfits first choice.
    // A single wrapper is reserved at most once. This plan never mutates the player's inventory.
    static Map<FieldRation,Route> plan(Map<FieldRation,Stock> inventory,int wraps,Set<Mode> worn){
        Map<FieldRation,Route> picks=new LinkedHashMap<>();
        for(boolean active:new boolean[]{true,false})for(var r:values()){
            var s=inventory.get(r);
            if(s==null || s.ready>0 || worn.contains(r.mode)!=active || wraps<=0)continue;
            for(var route:Route.values())if(s.batches(route,wraps)>0){
                picks.put(r,route);
                wraps--;
                break;
            }
        }
        return Collections.unmodifiableMap(picks);
    }
}
