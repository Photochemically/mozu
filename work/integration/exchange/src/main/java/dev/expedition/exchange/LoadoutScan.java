package dev.expedition.exchange;

import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.*;
import static dev.expedition.exchange.LoadoutFrame.Pick;

/** A short-lived view of one player's inventory. No slot setters, native equip calls or persistent marks. */
final class LoadoutScan {
    final ServerPlayer player;
    final LoadoutFrame<ItemStack> before;
    final Weaves rules;
    final LimboGuard guard;
    LoadoutScan(ServerPlayer player){
        this.player=player;
        before=LoadoutFrame.capture(player);
        rules=SilentParts.active()?Exchange.loaded.weaves():Weaves.EMPTY;
        guard=LimboField.shore() && !Exchange.loaded.sets().parts().isEmpty()
                ?LimboGuard.read(Exchange.ledger(player)):LimboGuard.NONE;
    }

    // A worn item can be broken. It should still be replaceable. Never infer a custom slot
    // from a translated name. Only recognised work tools get a main-hand comparison.
    static EquipmentSlot target(ItemStack copy){
        String id=SilentParts.key(copy);
        if(id.startsWith("silentgear:") && !SilentParts.accepts(id))return null;
        if(SilentParts.TOOLS.contains(id) || copy.getItem() instanceof PickaxeItem
                || copy.getItem() instanceof ShovelItem || copy.getItem() instanceof HoeItem)return EquipmentSlot.MAINHAND;
        if(copy.is(Items.SHIELD))return EquipmentSlot.OFFHAND;
        if(copy.getItem() instanceof ArmorItem || copy.getItem() instanceof ElytraItem || id.equals("create:goggles")){
            var armor=Equipable.get(copy);
            if(armor!=null && armor.getEquipmentSlot().isArmor())return armor.getEquipmentSlot();
        }
        return null;
    }
    static boolean eligible(int index,int selected,EquipmentSlot where,boolean fits,boolean locked,
                            boolean broken,boolean sound){
        return where!=null && fits && !locked && !broken && sound
            && !(index==selected && where==EquipmentSlot.MAINHAND)
            && (index!=LoadoutFrame.OFFHAND || where.isArmor());
    }
    Pick candidate(int index){
        var stack=before.source(index);
        try {
            if(stack.isEmpty() || stack.getCount()!=1 || !RepairWatch.safe(stack))return null;
            var copy=stack.copy();
            var where=target(copy);
            if(where==null)return null;
            var current=before.at(where);
            if(!RepairWatch.safe(current))return null;
            boolean bound=SuitBag.bound(copy) || where.isArmor() && SuitBag.bound(current);
            var wear=RepairWatch.inspect(copy);
            boolean broken=copy.isDamageableItem() && (wear==null || wear.left()==0)
                || copy.getItem() instanceof ElytraItem && !ElytraItem.isFlyEnabled(copy);
            boolean fits=copy.canEquip(where,player);
            String id=SilentParts.key(copy);
            boolean sound=!SilentParts.accepts(id) || SilentParts.inspect(copy,false)!=null
                && (where==EquipmentSlot.MAINHAND || id.equals(SilentParts.ARMOR.get(where.getIndex())));
            return eligible(index,before.selected(),where,fits,bound,broken,sound)?new Pick(index,where):null;
        }catch(RuntimeException invalid){return null;}
    }
    LoadoutReview.Effects inspect(LoadoutFrame<ItemStack> frame){
        var suit=new EnumMap<ArmorSets.Slot,ArmorSets.Piece>(ArmorSets.Slot.class);
        var parts=new HashMap<Integer,Weaves.Layout>();
        for(var slot:RepairWatch.SLOTS)if(slot.isArmor()){
            var stack=frame.at(slot);
            if(stack.isEmpty())continue;
            if(!RepairWatch.safe(stack))throw new IllegalArgumentException("Oversized equipment");
            var copy=stack.copy();
            var piece=SuitEffects.piece(Exchange.loaded.sets(),slot,copy);
            if(piece!=null)suit.put(SuitEffects.slot(slot),piece);
            if(!SilentParts.ARMOR.get(slot.getIndex()).equals(SilentParts.key(copy)))continue;
            var view=SilentParts.inspect(copy,false);
            if(view!=null)parts.put(slot.getIndex(),view.layout());
        }
        var hand=frame.at(EquipmentSlot.MAINHAND);
        if(!RepairWatch.safe(hand))throw new IllegalArgumentException("Oversized hand");
        var tool=SilentParts.TOOLS.contains(SilentParts.key(hand))?SilentParts.inspect(hand,false):null;
        var job=tool==null?null:PartEffects.job(player,hand);
        var worn=FieldWear.read(player,frame.at(EquipmentSlot.HEAD).copy());
        return new LoadoutReview.Effects(new ArmorSets.Outfit(suit).resolve(),new Weaves.Worn(parts),
            tool==null?null:tool.layout(),job,Exchange.loaded.field().equipped(worn),FieldSupplies.preview(player,frame));
    }
}
