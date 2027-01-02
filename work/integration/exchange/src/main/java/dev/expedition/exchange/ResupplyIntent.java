package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import static dev.expedition.exchange.Catalog.require;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.JourneyBook.Stock;
import static dev.expedition.exchange.TravelRecord.Focus;

/** Ephemeral personal permission, tied to one trip (or no active trip) and per-kind ceilings. */
record ResupplyIntent(UUID owner,UUID trip,Mode mode,boolean extended,Focus focus,boolean full,Stock ceiling,JourneySlip slip,UUID delivery) {
    ResupplyIntent(UUID owner,UUID trip,Mode mode,boolean extended,Focus focus,boolean full,Stock ceiling,JourneySlip slip){
        this(owner,trip,mode,extended,focus,full,ceiling,slip,null);
    }
    ResupplyIntent(UUID owner,UUID trip,Mode mode,boolean extended,Focus focus,boolean full,Stock ceiling){
        this(owner,trip,mode,extended,focus,full,ceiling,null);
    }
    ResupplyIntent {
        require(owner!=null && mode!=null && focus!=null && focus.available(mode,true,true,true)
            && ceiling!=null && !ceiling.empty(),"Invalid supply request");
        require(delivery==null || slip!=null && slip.closed(),"Invalid delivery");
        if(slip!=null)require(!full && ceiling.equals(slip.limit(ceiling))
            && (slip.closed()?trip==null:slip.key().equals(trip)),"Mismatched quote");
    }
    static UUID active(CompoundTag data,UUID owner,Mode mode,boolean extended,Focus focus){
        var live=JourneyBook.get(data,owner,false);
        if(live==null){
            require(!data.contains(TravelRecord.ACTIVE),"Unpaired expedition notes");
            return null;
        }
        var notes=TravelRecord.find(data,live,false);
        require(notes!=null && notes.focus()==focus && live.mode()==mode && live.extended()==extended,
            "Different expedition goal");
        return live.key();
    }
    void check(CompoundTag data,UUID player){
        require(owner.equals(player) && Objects.equals(trip,active(data,player,mode,extended,focus)),
            "Expedition changed");
        if(slip!=null){
            var match=slip.resolve(data,player);
            require(match.trip().mode()==mode && match.trip().extended()==extended && match.focus()==focus,"Quote changed");
            if(delivery!=null){
                var order=ReturnOrder.requireCurrent(data,player,delivery);
                require(order.claim(ceiling).equals(ceiling),"Receipt exceeds outstanding amount");
            }
        }
    }
    Stock limit(Stock current){return min(ceiling,current);}
    static Stock min(Stock ceiling,Stock current){
        return new Stock(Math.min(current.lights(),ceiling.lights()),Math.min(current.meals(),ceiling.meals()),
            Math.min(current.powders(),ceiling.powders()));
    }
}
