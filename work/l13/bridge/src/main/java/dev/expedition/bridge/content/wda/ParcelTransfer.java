package dev.expedition.bridge.content.wda;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import java.util.*;
import java.util.function.*;
import static dev.expedition.bridge.content.wda.ExteriorRecovery.*;

/** Common owner, journal and inventory transaction for real collection and the isolated fixture. */
final class ParcelTransfer {
    private ParcelTransfer(){}
    enum Outcome { DENIED, CLOSED, STAMPED, FULL, BUSY, OFFLINE, INVALID, UNCERTAIN, PAID }
    record Bag<T>(UUID owner,CompoundTag journal,List<T> main,Predicate<T> empty,
                  Function<CompoundTag,T> restore,Function<T,CompoundTag> save,
                  BiConsumer<Integer,T> write,BooleanSupplier connected) {}
    private static final ThreadLocal<Set<UUID>> ACTIVE=ThreadLocal.withInitial(HashSet::new);
    static Bag<ItemStack> inventory(UUID owner,CompoundTag journal,List<ItemStack> main,
            BiConsumer<Integer,ItemStack> write,BooleanSupplier connected){
        return new Bag<>(owner,journal,main,ItemStack::isEmpty,tag->{
            var item=ItemStack.of(tag);
            if(item.isEmpty() || item.getCount()>item.getMaxStackSize())throw new IllegalArgumentException("Bad stack");
            return item;
        },ItemStack::serializeNBT,write,connected);
    }
    static <T> Outcome collect(ExteriorLedger ledger,ExteriorLedger.Entry entry,Bag<T> bag){
        var parcel=entry.parcel;
        if(parcel==null || !parcel.owns(bag.owner) || ledger.get(entry.site.key())!=entry)return Outcome.DENIED;
        if(parcel.status()!=PersonalParcel.Status.READY)return Outcome.CLOSED;
        // One inventory mutation per owner even if a capability callback opens a different site.
        var active=ACTIVE.get();
        if(!active.add(bag.owner))return Outcome.BUSY;
        try{
            if(!bag.connected.getAsBoolean())return Outcome.OFFLINE;
            if(stamp(bag.journal,entry.ticket)!=0)return Outcome.STAMPED;
            var payload=parcel.contents(bag.owner);
            var items=new ArrayList<T>(payload.size());
            for(int i=0;i<payload.size();i++){
                var original=payload.getCompound(i);
                var item=bag.restore.apply(original.copy());
                if(!original.equals(bag.save.apply(item)))return Outcome.INVALID;
                items.add(item);
            }
            int[] slots=emptySlots(bag.main,items.size(),bag.empty);
            if(slots.length==0)return Outcome.FULL;
            if(!bag.connected.getAsBoolean())return Outcome.OFFLINE;
            if(stamp(bag.journal,entry.ticket)!=0)return Outcome.STAMPED;
            parcel.begin(bag.owner);
            try{
                ledger.setDirty();
                mark(bag.journal,entry.ticket,1);
                for(int i=0;i<items.size();i++){
                    if(!bag.connected.getAsBoolean() || !bag.empty.test(bag.main.get(slots[i])))
                        throw new IllegalStateException("Changed recipient");
                    bag.write.accept(slots[i],items.get(i));
                }
                for(int i=0;i<slots.length;i++)
                    if(!payload.getCompound(i).equals(bag.save.apply(bag.main.get(slots[i]))))
                        throw new IllegalStateException("Unconfirmed inventory");
                if(!bag.connected.getAsBoolean())throw new IllegalStateException("Detached recipient");
                mark(bag.journal,entry.ticket,2);
                parcel.finish(true);
            }catch(RuntimeException interrupted){
                parcel.finish(false);
                return Outcome.UNCERTAIN;
            }finally{ledger.setDirty();}
            return Outcome.PAID;
        }catch(RuntimeException invalid){
            return Outcome.INVALID;
        }finally{
            active.remove(bag.owner);
            if(active.isEmpty())ACTIVE.remove();
        }
    }
}
