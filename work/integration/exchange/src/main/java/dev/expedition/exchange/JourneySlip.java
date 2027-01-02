package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import static dev.expedition.exchange.Catalog.require;
import static dev.expedition.exchange.JourneyBook.Stock;

/** A clickable quote, not transfer authority. The command always resolves against the caller's own current record. */
record JourneySlip(UUID key,boolean closed,Stock shown){
    JourneySlip {
        require(key!=null && shown!=null && !shown.empty(),"Missing quote");
    }
    String code(){
        return (closed?"back":"out")+"_"+key+"_"+shown.lights()+"_"+shown.meals()+"_"+shown.powders();
    }
    static JourneySlip parse(String code){
        require(code!=null && code.length()<=56,"Invalid quote");
        var a=code.split("_",-1);
        require(a.length==5,"Invalid quote");
        var slip=new JourneySlip(UUID.fromString(a[1]),a[0].equals("back"),
            new Stock(Integer.parseInt(a[2]),Integer.parseInt(a[3]),Integer.parseInt(a[4])));
        require(slip.code().equals(code),"Noncanonical quote");
        return slip;
    }
    record Route(JourneyBook trip,TravelRecord.Focus focus){}
    Route resolve(CompoundTag root,UUID owner){
        require(root!=null && root.contains(JourneyBook.LIVE)!=closed,"Journey state changed");
        var book=JourneyBook.get(root,owner,closed);
        require(book!=null && key.equals(book.key()),"Expired quote");
        var notes=TravelRecord.find(root,book,closed);
        require(notes!=null,"Unverified goal");
        return new Route(book,notes.focus());
    }
    Stock limit(Stock now){return ResupplyIntent.min(shown,now);}
}
