package dev.expedition.exchange;

import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import static dev.expedition.exchange.TripGear.*;
import static dev.expedition.exchange.FieldKits.Mode;

/** Inspect worn functional slots only. No player, tag or mutable stack survives the query. */
final class TripWear {
    private TripWear(){}
    private static boolean reliable(ItemStack stack){
        if(stack.isEmpty() || stack.getCount()!=1 || !RepairWatch.safe(stack))return false;
        var copy=stack.copy();
        if(!FieldWear.usable(copy) || ArmorTags.read(copy.getTag())==null)return false;
        if(!copy.isDamageableItem())return true;
        var wear=RepairWatch.inspect(copy);
        return healthy(wear);
    }
    static TripGear read(ServerPlayer p,FieldKits.Worn worn,Set<Mode> active,Departure.Breathing air,boolean lens){
        if(active.isEmpty() && air==null)return NONE;
        try{
            var head=p.getItemBySlot(EquipmentSlot.HEAD);
            boolean ok=reliable(head);
            var usable=EnumSet.noneOf(Mode.class);
            for(var mode:active){
                if(ok && mode.heads.contains(SilentParts.key(head)) ||
                    mode==Mode.MINE && worn.has("head","create:goggles"))usable.add(mode);
            }
            return new TripGear(lens,usable,air,ok && Mode.DIVE.heads.contains(SilentParts.key(head)));
        }catch(RuntimeException|LinkageError invalid){return NONE;}
    }
    static Outfit armor(ServerPlayer p){
        var pieces=new ArrayList<Piece>();
        boolean uncertain=false;
        for(var slot:List.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET)){
            try{
                var stack=p.getItemBySlot(slot);
                if(stack.isEmpty())continue;
                if(stack.getCount()!=1 || !RepairWatch.safe(stack)){uncertain=true;continue;}
                var copy=stack.copy();
                if(!FieldWear.usable(copy) || ArmorTags.read(copy.getTag())==null){uncertain=true;continue;}
                var ranks=new TreeMap<String,Integer>();
                for(var id:KNOWN){
                    if((id.equals(DIG)||id.equals(BREATH)) && slot!=EquipmentSlot.HEAD)continue;
                    if(id.equals(FALL) && slot!=EquipmentSlot.FEET)continue;
                    var effect=BuiltInRegistries.ENCHANTMENT.getOptional(ResourceLocation.parse(id)).orElseThrow();
                    int rank=copy.getEnchantmentLevel(effect);
                    if(rank<0 || rank>255){uncertain=true;continue;}
                    if(rank>0)ranks.put(id,rank);
                }
                pieces.add(new Piece(RepairWatch.place(slot),SilentParts.key(copy),!reliable(copy),ranks));
            }catch(RuntimeException|LinkageError invalid){uncertain=true;}
        }
        return new Outfit(pieces,uncertain);
    }
}
