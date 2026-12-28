package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import static dev.expedition.exchange.Catalog.*;

/** Only actual armor slots count. The same resolver drives live bonuses and hypothetical swaps. */
record ArmorSets(Map<String,Part> parts) {
    static final ArmorSets EMPTY=new ArmorSets(Map.of());
    ArmorSets { parts=Map.copyOf(parts); }

    enum Slot {
        HEAD("helmet","头部"), CHEST("chestplate","胸部"), LEGS("leggings","腿部"), FEET("boots","足部");
        final String suffix,label;
        Slot(String suffix,String label){ this.suffix=suffix; this.label=label; }
    }

    enum Family {
        STEEL("immersiveengineering:armor_steel","工程钢",true,10),
        FARADAY("immersiveengineering:armor_faraday","法拉第",true,50),
        COPPER("create:copper_diving","铜潜水",true,16),
        NETHERITE("create:netherite_diving","下界合金潜水",true,16),
        THREAD("dimdoors:world_thread","世界纤维",false,4),
        REALITY("dimdoors:garment_of_reality","现实之衣",false,2),
        ETHERIUM("enigmaticlegacy:etherium","以太",false,1);

        final String prefix,title;
        final boolean tech;
        final int pair;
        Family(String prefix,String title,boolean tech,int pair){
            this.prefix=prefix; this.title=title; this.tech=tech; this.pair=pair;
        }
        boolean diving(){ return this==COPPER || this==NETHERITE; }
        String effect(int n) {
            return switch(this) {
                case STEEL -> "击退抗性 +"+n+"%";
                case FARADAY -> "方块交互距离 +"+(n/100.0)+" 格";
                case COPPER -> "游泳速度属性 +"+n+"%";
                case NETHERITE -> "环境火焰与熔岩伤害 −"+n+"%";
                case THREAD -> "移动速度属性 +"+n+"%";
                case REALITY -> "摔落结算距离 −"+n+" 格";
                case ETHERIUM -> "护甲韧性 +"+n;
            };
        }
    }

    record Part(Family family,Slot slot) {}
    record Piece(Part part,boolean ready) {}

    static ArmorSets read(JsonElement data) {
        Map<String,Part> items=new HashMap<>();
        for(var element:entries(data,"sets")) {
            var row=element.getAsJsonObject();
            fields(row,"family","pair");
            var id=row.getAsJsonPrimitive("family");
            require(id.isString(),"Invalid armor family");
            Family family=Arrays.stream(Family.values()).filter(f->f.prefix.equals(id.getAsString()))
                    .findFirst().orElseThrow(()->new IllegalArgumentException("Unknown armor family"));
            // Quantities are pinned to the same build as the tooltips and handbook.
            require(integer(row,"pair",50)==family.pair,"Unexpected armor bonus");
            for(var slot:Slot.values()) {
                if(family.diving() && slot!=Slot.HEAD && slot!=Slot.FEET)continue;
                require(items.putIfAbsent(family.prefix+"_"+slot.suffix,new Part(family,slot))==null,
                        "Duplicate armor family");
            }
        }
        return new ArmorSets(items);
    }

    // Only a real stored enchantment counts. No virtual attributes, source stamps or new item tags.
    static boolean reinforced(CompoundTag root) {
        if(root==null || !root.contains("Enchantments"))return false;
        var levels=ArmorTags.read(root);
        return levels!=null && levels.getOrDefault("minecraft:unbreaking",0)>0;
    }

    Piece piece(String id,Slot slot,int count,int wear,int capacity,CompoundTag tag) {
        Part part=parts.get(id);
        if(part==null || slot!=part.slot || count!=1 || wear<0 || wear>=capacity)return null;
        // IE forbids books on Faraday armor. Keep both pieces serviced instead.
        return new Piece(part,part.family==Family.FARADAY ? wear<=capacity/2 : reinforced(tag));
    }

    record Outfit(Map<Slot,Piece> worn) {
        Outfit {
            worn=Map.copyOf(worn);
            worn.forEach((slot,p)->require(slot==p.part.slot,"Mismatched armor slot"));
        }
        Outfit replace(Slot slot,Piece next) {
            var copy=new EnumMap<Slot,Piece>(Slot.class);
            copy.putAll(worn);
            if(next==null)copy.remove(slot); else copy.put(slot,next);
            return new Outfit(copy);
        }
        Result resolve() {
            var counts=new EnumMap<Family,Integer>(Family.class);
            var ready=EnumSet.noneOf(Family.class);
            boolean damagedSuit=false;
            for(var piece:worn.values()) {
                var f=piece.part.family;
                counts.merge(f,1,Integer::sum);
                if(piece.ready)ready.add(f);
                else if(f==Family.FARADAY)damagedSuit=true;
            }
            if(damagedSuit)ready.remove(Family.FARADAY);
            return new Result(Map.copyOf(counts),Set.copyOf(ready));
        }
    }

    record Result(Map<Family,Integer> counts,Set<Family> ready) {
        int count(Family f){ return counts.getOrDefault(f,0); }
        Family pair(boolean tech) {
            for(var f:counts.keySet())if(f.tech==tech && count(f)==2)return f;
            return null;
        }
        boolean mixed(){ return pair(true)!=null && pair(false)!=null; }
        boolean linked(){ return mixed() && ready.contains(pair(true)) && ready.contains(pair(false)); }
        int power(Family f) {
            int n=count(f);
            if(n<2)return 0;
            if(n==4)return f.pair*2;
            return f.tech && linked()?f.pair*3/2:f.pair;
        }
        float fallDistance(float distance) {
            if(!Float.isFinite(distance) || distance<=0)return distance;
            return Math.max(0,distance-power(Family.REALITY));
        }
        float heatDamage(float amount) {
            if(!Float.isFinite(amount) || amount<=0)return amount;
            return amount*(1-power(Family.NETHERITE)/100F);
        }
    }
}
