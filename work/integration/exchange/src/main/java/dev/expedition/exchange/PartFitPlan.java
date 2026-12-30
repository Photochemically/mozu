package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.Weaves.*;

/** Indexed by physical source, never by the displayed name of an ingredient. */
record PartFitPlan(List<Input> inputs,Layout expected) {
    record Input(int index,Part part) {
        Input {
            if(index<0 || index>LoadoutFrame.OFFHAND || part==null || part.slot()==Slot.main)
                throw new IllegalArgumentException("Bad fitting input");
        }
        int number(){return index+1;}
    }
    PartFitPlan {inputs=List.copyOf(inputs);}
    static boolean read(com.google.gson.JsonElement data){
        var obj=data.getAsJsonObject();
        Catalog.fields(obj,"schema","parts","recipe");
        Catalog.integer(obj,"schema",1);
        Catalog.require(Catalog.integer(obj,"parts",2)==2 && obj.get("recipe").isJsonPrimitive()
            && PartRecipe.ID.equals(obj.get("recipe").getAsString()),"Unsupported part recipe");
        return true;
    }
    static PartFitPlan build(int hand,Layout base,List<Input> picks){
        if(hand<0 || hand>=9)throw new IllegalArgumentException("Bad hand");
        return validate(hand,base,picks);
    }
    static PartFitPlan worn(Layout base,List<Input> picks){
        if(base.tool())throw new IllegalArgumentException("Expected worn armour");
        return validate(-1,base,picks);
    }
    private static PartFitPlan validate(int hand,Layout base,List<Input> picks){
        if(picks.isEmpty() || picks.size()>2)throw new IllegalArgumentException("Bad fitting size");
        var seen=EnumSet.noneOf(Slot.class);
        var indices=new HashSet<Integer>();
        indices.add(hand);
        Layout next=base;
        for(var input:picks){
            var part=input.part();
            if(!indices.add(input.index()) || !part.slot().accepts(base.tool()) || !seen.add(part.slot()))
                throw new IllegalArgumentException("Duplicate or incompatible input");
            next=next.swap(part);
        }
        return new PartFitPlan(picks,next);
    }
    static List<Input> locate(List<Part> needed,Map<Integer,Part> stock){
        var out=new ArrayList<Input>();
        for(var part:needed){
            int i=stock.entrySet().stream().filter(e->part.equals(e.getValue())).mapToInt(Map.Entry::getKey).min().orElse(-1);
            if(i<0)return List.of();
            out.add(new Input(i,part));
        }
        return List.copyOf(out);
    }
    boolean canPair(int hand,net.minecraft.world.entity.EquipmentSlot destination,LoadoutFrame.Pick spare){
        return spare!=null && spare.target().isArmor() && spare.target()!=destination && spare.index()!=hand
            && inputs.stream().noneMatch(part->part.index()==spare.index());
    }
    static String command(List<Input> inputs){
        return "gear fit"+inputs.stream().map(i->" "+i.number()).collect(java.util.stream.Collectors.joining());
    }
}
