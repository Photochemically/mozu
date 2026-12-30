package dev.expedition.exchange;

import java.util.*;
import com.google.gson.JsonElement;
import static dev.expedition.exchange.Catalog.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.FieldRation.Route;

/** Four separate trips. No persisted reservation and no claim about time until a player runs out. */
record Departure(Map<Mode,Target> profiles){
    static final Departure EMPTY=new Departure(Map.of());
    Departure { profiles=Map.copyOf(profiles); }
    boolean enabled(){return !profiles.isEmpty();}
    record Target(int lights,int meals,int powders){}
    Target target(Mode mode,boolean extended){
        var base=profiles.get(mode);
        return extended?new Target(base.lights*2,base.meals*2,base.powders*2):base;
    }
    static Departure read(JsonElement data){
        var map=new EnumMap<Mode,Target>(Mode.class);
        for(var e:entries(data,"departures")){
            var row=e.getAsJsonObject();
            fields(row,"mode","lights","meals","powders");
            String id=row.getAsJsonPrimitive("mode").getAsString();
            var mode=Arrays.stream(Mode.values()).filter(m->m.key().equals(id)).findFirst().orElseThrow();
            var target=new Target(integer(row,"lights",32),integer(row,"meals",4),integer(row,"powders",8));
            require(map.put(mode,target)==null,"Duplicate trip");
        }
        require(map.size()==Mode.values().length,"Missing trip");
        return new Departure(map);
    }

    // Only the selected trip is provisioned. Mix for two, hand craft an odd remaining serving.
    // Avoid oversupply unless the last serving cannot be made by hand.
    static FieldRation.Batch cook(FieldRation.Stock bag,int wraps,int need){
        int mix=Math.min(bag.batches(Route.MIX,wraps),need/2);
        int hand=Math.min(need-2*mix,Math.min(bag.foods()-2*mix,bag.batches(Route.HAND,wraps-mix)));
        if(2*mix+hand<need && mix<bag.batches(Route.MIX,wraps))mix++;
        return new FieldRation.Batch(hand,mix);
    }

    enum Lamp { TORCH,LANTERN,GLOWSTONE,SEA_LANTERN }
    record Lighting(int wet,int dry,int torches,int sticks,int fuel,int nuggets,int dust,int shards,int crystals){
        int packed(boolean dive){return wet+(dive?0:dry);}
        LightPlan plan(boolean dive,int target,Set<Lamp> active){
            int packed=packed(dive);
            int shortage=Math.max(0,target-packed);
            // Underwater use glowstone first, before iron nuggets or crystals shared with powders.
            int blocks=active.contains(Lamp.GLOWSTONE)?dust/4:0;
            int direct=dive?Math.min(shortage,blocks):0;
            shortage-=direct;
            // On land just place torches. Underwater turn only ordinary torches into lanterns.
            int lamps=dive?(active.contains(Lamp.LANTERN)?Math.min(shortage,nuggets/8):0):shortage;
            int loose=dive?torches:0;
            int batches=active.contains(Lamp.TORCH)?Math.min(Math.min(fuel,sticks),Math.max(0,lamps-loose+3)/4):0;
            int lanterns=dive?Math.min(lamps,loose+batches*4):0;
            int torchesForLand=dive?0:batches*4;
            int rest=Math.max(0,shortage-lanterns-torchesForLand);
            int glow=dive?0:Math.min(rest,blocks);
            int sea=active.contains(Lamp.SEA_LANTERN)?Math.min(rest-glow,Math.min(shards/4,crystals/5)):0;
            return new LightPlan(batches,lanterns,glow+direct,sea,rest-glow-sea);
        }
    }
    record LightPlan(int batches,int lanterns,int glow,int sea,int shortfall){
        int reserved(){return sea*4;}
        String next(boolean dive,Lighting bag,Set<Lamp> active){
            if(shortfall==0)return "";
            if(!dive && active.contains(Lamp.TORCH)){
                int need=(shortfall+3)/4;
                int wood=Math.max(0,need-(bag.sticks-batches));
                int coal=Math.max(0,need-(bag.fuel-batches));
                return "再做 "+need*4+" 支火把，另缺"+(coal>0?"煤或木炭 "+coal:"")
                    +(coal>0 && wood>0?"、":"")+(wood>0?"木棍 "+wood:"");
            }
            if(active.contains(Lamp.GLOWSTONE)){
                int missing=shortfall*4-(bag.dust-glow*4);
                return "若用荧石补足，另缺荧石粉 "+missing;
            }
            return dive?"可补海晶灯或菌光体":"可补火把或灯笼";
        }
        int added(boolean dive){return (dive?lanterns:batches*4)+glow+sea;}
    }

    record Grinding(int possible,int diverted,boolean missingRoute){}
    static Grinding grind(List<FieldFind.Supply> supplies,int reserved){
        int possible=0,diverted=0;
        boolean missing=false;
        for(var s:supplies){
            if(s.available()>0 && !s.mill() && s.energy()==0)missing=true;
            if(s.possible()>0 && s.source().id().equals("minecraft:prismarine_shard"))
                diverted=Math.min(s.available(),reserved)*s.source().count();
            possible+=s.possible();
        }
        // Only usable shard routes had contributed to the original upper bound.
        return new Grinding(possible-diverted,diverted,missing);
    }

    enum SupplyState { UNKNOWN, NO_HELMET, NO_TANK, EMPTY, LOW, CONNECTED }
    record Breathing(boolean supported,boolean helmet,boolean spareHelmet,FieldSupplies.Gauge worn,
                     FieldSupplies.Gauge spare,boolean oceanStone){
        SupplyState state(){
            if(!supported)return SupplyState.UNKNOWN;
            if(!helmet)return SupplyState.NO_HELMET;
            if(worn.stored()<=0 && worn.uncertain()>0)return SupplyState.UNKNOWN;
            if(worn.tanks()==0)return SupplyState.NO_TANK;
            if(worn.stored()<=0)return SupplyState.EMPTY;
            return worn.stored()*5<=worn.capacity()?SupplyState.LOW:SupplyState.CONNECTED;
        }
        String advice(){
            return switch(state()){
                case UNKNOWN -> "未核实气源，另备水肺";
                case NO_HELMET -> spareHelmet?"潜水头盔在包里，需装备":"未戴潜水头盔";
                case NO_TANK -> spare.stored()>0?"背包气罐需装备":"没有已装备的气源";
                case EMPTY -> spare.stored()>0?"已穿戴的气罐为空，可换备用罐":"已穿戴的气罐为空，先补气";
                case LOW -> "已装备储气不超过两成，建议补气";
                case CONNECTED -> "已戴潜水头盔，有储气";
            };
        }
    }
}
