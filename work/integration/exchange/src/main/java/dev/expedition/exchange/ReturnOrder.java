package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import static dev.expedition.exchange.Catalog.require;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.JourneyBook.Stock;
import static dev.expedition.exchange.ResupplyIntent.min;
import static dev.expedition.exchange.TravelRecord.Focus;

/** One private reminder for a verified parcel snapshot. Neither physical stock nor transfer consent. */
record ReturnOrder(UUID owner,UUID trip,Mode mode,boolean longer,Focus focus,UUID revision,Stock issued,Stock left) {
    static final String KEY="ExpeditionIncoming1";
    static final Stock NONE=new Stock(0,0,0);
    ReturnOrder {
        require(owner!=null && trip!=null && revision!=null && mode!=null && focus!=null &&
            focus.available(mode,true,true,true) && issued!=null && left!=null && !left.empty() &&
            min(issued,left).equals(left),"Bad incoming supplies");
    }
    Stock received(){return issued.missing(left);}
    Stock claim(Stock quick){return min(quick,left);}
    Stock extra(Stock quick){return quick.missing(left);}
    // Loose arrivals and sealed parcels can be the very same shipment. Give the union only one credit.
    static Stock postpone(Stock need,Stock drawn,Stock waiting){
        return min(need.missing(drawn),waiting.missing(drawn));
    }
    static Stock finished(Mode mode,Map<String,Integer> items,Stock cap){
        int lights=0;
        for(var entry:items.entrySet()){
            var id=entry.getKey();
            if(!id.startsWith("minecraft:"))continue;
            var key=id.substring(10);
            if(DepartureLights.WET.contains(key) || mode!=Mode.DIVE && DepartureLights.DRY.contains(key))
                lights=Math.min(cap.lights(),lights+entry.getValue());
        }
        return new Stock(lights,Math.min(cap.meals(),items.getOrDefault(FieldRation.valueOf(mode.name()).item,0)),
            Math.min(cap.powders(),items.getOrDefault(FieldFind.valueOf(mode.name()).item,0)));
    }
    record View(Stock loose,Stock sealed,Stock unseen,Stock deferred){}
    View view(Stock quick,Stock loose,Stock packed){
        var cap=claim(quick);
        var free=min(cap,loose);
        var sealed=min(cap.missing(free),packed);
        return new View(free,sealed,cap.missing(free).missing(sealed),left.missing(cap));
    }
    private static void put(CompoundTag tag,String name,Stock s){
        tag.putIntArray(name,new int[]{s.lights(),s.meals(),s.powders()});
    }
    private static Stock read(CompoundTag tag,String name){
        require(tag.contains(name,Tag.TAG_INT_ARRAY),"Unknown supply type");
        int[] values=tag.getIntArray(name);
        require(values.length==3,"Incomplete parcel totals");
        return new Stock(values[0],values[1],values[2]);
    }
    CompoundTag write(){
        var t=new CompoundTag();
        t.putUUID("Owner",owner);
        t.putUUID("Trip",trip);
        t.putUUID("Revision",revision);
        t.putString("Mode",mode.key());
        t.putBoolean("Long",longer);
        t.putString("Focus",focus.key());
        put(t,"Issued",issued);
        put(t,"Left",left);
        return t;
    }
    static ReturnOrder load(CompoundTag data,UUID player){
        if(!data.contains(KEY))return null;
        var t=data.getCompound(KEY);
        require(t.size()==8 && t.hasUUID("Owner") && player.equals(t.getUUID("Owner")) &&
            t.hasUUID("Trip") && t.hasUUID("Revision") && t.contains("Long",Tag.TAG_BYTE) &&
            (t.getByte("Long")==0 || t.getByte("Long")==1),"Invalid parcel owner or header");
        var mode=Arrays.stream(Mode.values()).filter(m->m.key().equals(t.getString("Mode"))).findFirst().orElseThrow();
        var focus=Arrays.stream(Focus.values()).filter(f->f.key().equals(t.getString("Focus"))).findFirst().orElseThrow();
        return new ReturnOrder(player,t.getUUID("Trip"),mode,t.getBoolean("Long"),focus,t.getUUID("Revision"),
            read(t,"Issued"),read(t,"Left"));
    }
    static ReturnOrder current(CompoundTag data,JourneyBook book,Focus aim){
        var order=load(data,book.owner());
        if(order!=null)require(!data.contains(JourneyBook.LIVE) && book.end()!=null && order.trip.equals(book.key())
            && order.mode==book.mode() && order.longer==book.extended() && order.focus==aim,"Different delivery route");
        return order;
    }
    static ReturnOrder requireCurrent(CompoundTag data,UUID player,UUID expected){
        var book=JourneyBook.get(data,player,true);
        require(book!=null && !data.contains(TravelRecord.ACTIVE),"Not a return");
        var notes=TravelRecord.find(data,book,true);
        require(notes!=null,"Unpaired notes");
        var order=current(data,book,notes.focus());
        require(order!=null && order.revision.equals(expected),"Expired delivery");
        return order;
    }
    static Stock limit(CompoundTag data,UUID player,JourneySlip slip,UUID delivery,Stock quick){
        if(delivery!=null){
            require(slip!=null && slip.closed(),"Missing return quote");
            var order=requireCurrent(data,player,delivery);
            require(order.trip.equals(slip.key()),"Other receipt");
            return order.claim(quick);
        }
        if(slip==null || !slip.closed() || !data.contains(KEY))return quick;
        var route=slip.resolve(data,player);
        return current(data,route.trip(),route.focus()).extra(quick);
    }
    record Change(ReturnOrder before,ReturnOrder next,CompoundTag encoded){
        static Change prepare(CompoundTag data,UUID owner,UUID token,Stock moved){
            var before=requireCurrent(data,owner,token);
            var next=before.receive(moved);
            return new Change(before,next,next==null?null:next.write());
        }
        boolean publish(CompoundTag data,RefillPlan.Outcome result){
            if(result!=RefillPlan.Outcome.APPLIED || !before.write().equals(data.get(KEY)))return false;
            if(next==null)data.remove(KEY);
            else data.put(KEY,encoded);
            return true;
        }
    }
    // Compute the next record before writing any slot. Only APPLIED may publish this change.
    ReturnOrder receive(Stock moved){
        require(!moved.empty() && claim(moved).equals(moved),"Invalid partial delivery");
        var rest=left.missing(moved);
        return rest.empty()?null:new ReturnOrder(owner,trip,mode,longer,focus,UUID.randomUUID(),issued,rest);
    }
    enum Line{
        LIGHTS("照明"),MEALS("行粮"),POWDERS("显迹粉");
        final String label;
        Line(String label){this.label=label;}
        Stock amount(Stock s){
            return switch(this){
                case LIGHTS->new Stock(s.lights(),0,0);
                case MEALS->new Stock(0,s.meals(),0);
                case POWDERS->new Stock(0,0,s.powders());
            };
        }
    }
    static boolean cancel(CompoundTag data,UUID player,UUID revision){
        return cancel(data,player,revision,null);
    }
    static boolean cancel(CompoundTag data,UUID player,UUID revision,Line line){
        var order=load(data,player);
        if(order==null || !order.revision.equals(revision))return false;
        var withdrawn=line==null?order.left:line.amount(order.left);
        if(withdrawn.empty())return false;
        var rest=order.left.missing(withdrawn);
        if(rest.empty())data.remove(KEY);
        else data.put(KEY,new ReturnOrder(player,order.trip,order.mode,order.longer,order.focus,
            UUID.randomUUID(),order.issued.missing(withdrawn),rest).write());
        return true;
    }
    static void leave(CompoundTag data,UUID player){
        try{
            var order=load(data,player);
            if(order!=null)data.remove(KEY);
        }catch(RuntimeException invalid){
            // Never let malformed optional reminders block a new journey or silently erase unknown data.
        }
    }
    private static Stock plus(Stock a,Stock b){
        return new Stock(a.lights()+b.lights(),a.meals()+b.meals(),a.powders()+b.powders());
    }
    // A new observation can overlap a previous observation completely. Track only the increase per kind.
    static Stock increase(Stock sealed,Stock loose,Stock waiting,Stock quick){
        return min(sealed,quick.missing(loose)).missing(waiting);
    }
    record Offer(UUID id,JourneySlip slip,Focus focus,long expires,UUID previous){
        ReturnOrder confirm(CompoundTag data,UUID player,Stock quick){
            var route=slip.resolve(data,player);
            require(slip.closed() && focus==route.focus() && !data.contains(TravelRecord.ACTIVE),"Route changed");
            var j=route.trip();
            var old=current(data,j,focus);
            require(Objects.equals(previous,old==null?null:old.revision),"Outstanding shipment changed");
            var count=slip.limit(old==null?quick:old.extra(quick));
            require(!count.empty(),"No further need");
            var order=new ReturnOrder(player,j.key(),j.mode(),j.extended(),focus,UUID.randomUUID(),
                old==null?count:plus(old.issued,count),old==null?count:plus(old.left,count));
            data.put(KEY,order.write());
            return order;
        }
    }
    /** Bounded to one short-lived suggestion per opener. No live barrel, player, contents or chunk references. */
    static final class Offers {
        private final Map<UUID,Offer> offers=new HashMap<>();
        void reset(){offers.clear();}
        void forget(UUID player){offers.remove(player);}
        Offer preview(UUID player,JourneySlip slip,Focus focus,long now,int minutes){
            return preview(player,slip,focus,now,minutes,null);
        }
        Offer preview(UUID player,JourneySlip slip,Focus focus,long now,int minutes,UUID previous){
            require(slip.closed() && minutes>=1 && minutes<=10,"Invalid offer");
            var offer=new Offer(UUID.randomUUID(),slip,focus,now+minutes*60_000L,previous);
            offers.put(player,offer);
            return offer;
        }
        Offer take(UUID player,UUID id,long now){
            var offer=offers.get(player);
            require(offer!=null && offer.id.equals(id),"Recheck parcels");
            offers.remove(player);
            require(now<offer.expires,"Parcel quote expired");
            return offer;
        }
    }
}
