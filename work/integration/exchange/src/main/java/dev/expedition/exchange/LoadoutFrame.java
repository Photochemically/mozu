package dev.expedition.exchange;

import java.util.*;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/** One query only. The selected hotbar slot IS the main hand. Only the lists are exchanged. */
record LoadoutFrame<T>(List<T> bag,int selected,Map<EquipmentSlot,T> worn) {
    static final int OFFHAND=36;
    record Pick(int index,EquipmentSlot target){
        Pick {
            if(index<0 || index>OFFHAND || target==null || index==OFFHAND && !target.isArmor())
                throw new IllegalArgumentException("Bad source or target");
        }
        int number(){return index+1;}
        String position(){return index==OFFHAND?"副手":index<9?"快捷栏"+number():"背包"+(index/9)+"行"+(index%9+1)+"列";}
    }
    LoadoutFrame {
        bag=List.copyOf(bag);
        worn=Map.copyOf(worn);
        if(bag.size()!=36 || selected<0 || selected>=9 || worn.size()!=5 || worn.containsKey(EquipmentSlot.MAINHAND))
            throw new IllegalArgumentException("Unexpected inventory");
    }
    static LoadoutFrame<ItemStack> capture(net.minecraft.server.level.ServerPlayer player){
        var inv=player.getInventory();
        var gear=new EnumMap<EquipmentSlot,ItemStack>(EquipmentSlot.class);
        for(var slot:RepairWatch.SLOTS)if(slot!=EquipmentSlot.MAINHAND)gear.put(slot,player.getItemBySlot(slot));
        return new LoadoutFrame<>(inv.items,inv.selected,gear);
    }
    T at(EquipmentSlot slot){return slot==EquipmentSlot.MAINHAND?bag.get(selected):worn.get(slot);}
    T source(int index){return index==OFFHAND?at(EquipmentSlot.OFFHAND):bag.get(index);}
    // Assembly consumes one unit per input before the finished piece is worn.
    // Returned parts remain in the crafting grid, not in the repair stock.
    LoadoutFrame<T> fitted(T product,EquipmentSlot target,Map<Integer,T> leftovers){
        if(target==null || target==EquipmentSlot.OFFHAND || leftovers.isEmpty() || leftovers.size()>2)
            throw new IllegalArgumentException("Unexpected fitting");
        var next=new ArrayList<>(bag);
        var gear=new EnumMap<EquipmentSlot,T>(EquipmentSlot.class);
        gear.putAll(worn);
        for(var entry:leftovers.entrySet()){
            int i=entry.getKey();
            if(i==selected || i<0 || i>OFFHAND)throw new IllegalArgumentException("Invalid part source");
            if(i==OFFHAND)gear.put(EquipmentSlot.OFFHAND,entry.getValue());
            else next.set(i,entry.getValue());
        }
        next.set(selected,product);
        var built=new LoadoutFrame<>(next,selected,gear);
        return target.isArmor()?built.preview(List.of(new Pick(selected,target))):built;
    }
    static boolean compatible(Pick a,Pick b){
        return a.index!=b.index && a.target.isArmor() && b.target.isArmor() && a.target!=b.target;
    }
    LoadoutFrame<T> preview(List<Pick> picks){
        if(picks.isEmpty() || picks.size()>2 || picks.size()==2 && !compatible(picks.get(0),picks.get(1)))
            throw new IllegalArgumentException("Choose one item or two distinct armour slots");
        var next=new ArrayList<>(bag);
        var gear=new EnumMap<EquipmentSlot,T>(EquipmentSlot.class);
        gear.putAll(worn);
        for(var pick:picks){
            var from=source(pick.index);
            var old=at(pick.target);
            if(pick.target==EquipmentSlot.MAINHAND){
                if(pick.index==selected)throw new IllegalArgumentException("Already in hand");
                next.set(selected,from);
            }else gear.put(pick.target,from);
            if(pick.index==OFFHAND)gear.put(EquipmentSlot.OFFHAND,old);
            else next.set(pick.index,old);
        }
        return new LoadoutFrame<>(next,selected,gear);
    }
}
