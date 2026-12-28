package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.*;
import static dev.expedition.exchange.Catalog.*;

/** Exact armor families. Do not infer support from a namespace, tag or item suffix. */
record RelicWorkshop(Maintenance service,Tempering tempering) {
    private static final Map<String,String> REPAIRS=Map.of(
        "dimdoors:world_thread","create:brass_sheet",
        "dimdoors:garment_of_reality","immersiveengineering:component_iron",
        "enigmaticlegacy:etherium","create:precision_mechanism");
    static final List<String> SLOTS=List.of("helmet","chestplate","leggings","boots");

    static boolean accepts(String item) {
        int split=item.lastIndexOf('_');
        return split>0 && REPAIRS.containsKey(item.substring(0,split)) && SLOTS.contains(item.substring(split+1));
    }

    private static boolean allowed(Tempering.Rule r,String slot) {
        return switch(r.enchantment()) {
            case "minecraft:unbreaking" -> r.material().equals("immersiveengineering:component_steel");
            case "minecraft:blast_protection" -> r.material().equals("create:sturdy_sheet")
                && (slot.equals("chestplate") || slot.equals("leggings"));
            case "minecraft:respiration" -> r.material().equals("create:fluid_pipe") && slot.equals("helmet");
            case "minecraft:depth_strider" -> r.material().equals("create:propeller") && slot.equals("boots");
            default -> false;
        };
    }

    // Parse and validate both halves before exposing either half to the reload listener.
    static RelicWorkshop extend(Maintenance oldService,Tempering oldTempering,JsonElement data) {
        var root=data.getAsJsonObject();
        fields(root,"schema","sets","upgrades");
        integer(root,"schema",1);
        var repairs=new HashMap<>(oldService.targets());
        var upgrades=new HashMap<>(oldTempering.targets());
        var sets=root.getAsJsonArray("sets");
        var rules=root.getAsJsonArray("upgrades");
        require(sets.size()==3 && rules.size()==4,"Incomplete relic workshop");
        var bySlot=new HashMap<String,List<Tempering.Rule>>();
        for(var entry:rules) {
            var row=entry.getAsJsonObject();
            fields(row,"material","enchantment","cap","units","levels","slots");
            var r=new Tempering.Rule(row.get("material").getAsString(),row.get("enchantment").getAsString(),
                    integer(row,"cap",3),integer(row,"units",4),integer(row,"levels",8));
            var slots=row.getAsJsonArray("slots");
            require(slots.size()>0 && slots.size()<=4,"Invalid relic slots");
            for(var element:slots) {
                var slot=element.getAsString();
                require(SLOTS.contains(slot) && allowed(r,slot),"Unsupported relic upgrade");
                var list=bySlot.computeIfAbsent(slot,k->new ArrayList<>());
                require(list.stream().noneMatch(s->s.material().equals(r.material()) ||
                        s.enchantment().equals(r.enchantment())),"Ambiguous upgrade");
                list.add(r);
            }
        }
        for(var entry:sets) {
            var row=entry.getAsJsonObject();
            fields(row,"family","material","percent","cap","levels","limit");
            String family=row.get("family").getAsString();
            var repair=new Maintenance.Rule(row.get("material").getAsString(),integer(row,"percent",30),
                    integer(row,"cap",192),integer(row,"levels",8),integer(row,"limit",3));
            require(repair.material().equals(REPAIRS.get(family)),"Unknown relic service");
            for(String slot:SLOTS) {
                var active=bySlot.get(slot);
                require(active!=null && active.size()==2 && active.stream().noneMatch(r->r.material().equals(repair.material())),
                        "Missing or ambiguous workshop route");
                String key=family+"_"+slot;
                require(repairs.putIfAbsent(key,repair)==null && upgrades.putIfAbsent(key,List.copyOf(active))==null,
                        "Duplicate relic service");
            }
        }
        return new RelicWorkshop(new Maintenance(repairs,true),new Tempering(Map.copyOf(upgrades)));
    }
}
