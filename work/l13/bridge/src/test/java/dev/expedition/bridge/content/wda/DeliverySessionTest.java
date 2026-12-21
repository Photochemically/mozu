package dev.expedition.bridge.content.wda;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.OpeningGrantTest.*;
import static dev.expedition.bridge.content.wda.OpeningGrant.Proof.*;
import static dev.expedition.bridge.content.wda.OpeningGrant.State.*;
import static dev.expedition.bridge.content.wda.ExteriorLedger.Mode.SETTLE;
import static dev.expedition.bridge.content.wda.BuildingPoolTest.restart;
import static dev.expedition.bridge.content.wda.DeliverySession.*;

class DeliverySessionTest {
    @Test void ownerFirstThenSessionThenInventory(){
        assertEquals(OWNER_LOST,identity(false,false,true,false));
        assertEquals(MENU_CLOSED,identity(true,false,false,true));
        assertEquals(FOREIGN_MENU,identity(true,true,true,true));
        assertEquals(SOURCE_LOST,identity(true,true,false,false));
        assertEquals(CHECKED,identity(true,true,false,true));
    }
    @Test void equalLookingMenuOrChangedPhysicalMappingLosesAuthority(){
        var slot=new String("same");var handler=new String("view");var path="handler.range.inv";
        var route=new Route(slot,handler,0,4,path);
        var signed=List.of(route);
        assertTrue(same(signed,List.of(new Route(slot,handler,0,4,path))));
        for(var r:List.of(new Route(new String("same"),handler,0,4,path),new Route(slot,new String("view"),0,4,path),
                new Route(slot,handler,0,5,path),new Route(slot,handler,1,4,path),new Route(slot,handler,0,4,"slot")))
            assertFalse(same(signed,List.of(r)));
        assertFalse(new View(signed,true).matches(new View(signed,false)));
        assertTrue(new View(signed,false).matches(new View(signed,false)));
        assertFalse(same(signed,List.of()));assertFalse(same(List.of(),List.of()));
        assertFalse(same(signed,List.of(route,route)));
    }
    @Test void pendingOrReplacedSourceIsNotAValidDelivery(){
        var l=new ExteriorLedger();var e=begin(l,SETTLE);var s=e.site;
        assertTrue(physical(e,s.host(),s.key(),s.kind(),false));
        assertFalse(physical(e,s.host(),s.key(),s.kind(),true));
        assertFalse(physical(e,s.host(),s.key()+"1",s.kind(),false));
        assertFalse(physical(e,s.host(),s.key(),"barrel",false));
        assertFalse(physical(e,"minecraft:the_end",s.key(),s.kind(),false));
    }
    @Test void readBackAndDetachmentReasonsSurviveReloadWithoutPlayerIdentifiers(){
        var l=new ExteriorLedger();var e=begin(l,SETTLE);e.menuPath="handler.version.inv";e.menuOwner="PLAYER_SLOTS";
        var w=l.enqueue(e,iron("delivered",1,20));
        assertEquals(BOUND,w.proof());
        var writing=l.start(e,w);assertEquals(CHECKED,writing.proof());
        var paid=l.end(e,writing,1);assertEquals(READ_BACK,paid.proof());
        int before=e.headroom();
        for(var reason:List.of(MENU_CLOSED,FOREIGN_MENU,VIEW_CHANGED,SOURCE_LOST,OWNER_LOST))
            l.detach(e,l.enqueue(e,iron(reason.name().toLowerCase(Locale.ROOT),1,20)),reason);
        assertEquals(before,e.headroom());
        var copy=restart(l).get(e.site.key());
        assertEquals(e.deliveries,copy.deliveries);
        assertEquals(e.report(),copy.report());
        for(var g:copy.deliveries.values()){
            assertEquals(g.proof().name(),g.report(e.mode).get("proof").getAsString());
            assertEquals(11,g.report(e.mode).size());
        }
    }
    @Test void restartRetainsUncertainRoomAndNeverCertifiesLiveOffers(){
        var l=new ExteriorLedger();var e=begin(l,SETTLE);e.menuPath="slot";e.menuOwner="OPENER_ONLY";
        var a=l.enqueue(e,iron("pending",1,10));
        var b=l.start(e,l.enqueue(e,iron("writing",1,10)));
        var copy=restart(l).get(e.site.key());
        var x=copy.deliveries.get(a.offer().key());var y=copy.deliveries.get(b.offer().key());
        assertEquals(RESTART,x.proof());assertEquals(STOPPED,x.state());
        assertEquals(RESTART,y.proof());assertEquals(UNCERTAIN,y.state());
        assertEquals(e.headroom(),copy.headroom());
        assertThrows(IllegalStateException.class,()->l.start(e,x));
    }
    @Test void rejectInventedProofOrUpgradedLegacyReceipt(){
        var offer=iron("one",1,0);var old=OpeningGrant.waitFor(offer).save();
        assertEquals(LEGACY,OpeningGrant.load(old).proof());
        old.putString("Proof","BOUND");assertThrows(IllegalArgumentException.class,()->OpeningGrant.load(old));
        var n=OpeningGrant.bound(offer).save();
        for(String value:List.of("READ_BACK","LEGACY","unknown","MENU_CLOSED")){
            n.putString("Proof",value);assertThrows(IllegalArgumentException.class,()->OpeningGrant.load(n));
        }
        n.remove("Proof");assertThrows(IllegalArgumentException.class,()->OpeningGrant.load(n));
        assertThrows(IllegalArgumentException.class,()->OpeningGrant.bound(offer).stop(DETACHED,READ_BACK));
    }
    @Test void receiptsCannotBeSeparatedFromTheirMenuBinding(){
        var ledger=new ExteriorLedger();var entry=begin(ledger,SETTLE);
        entry.menuPath="slot";entry.menuOwner="PLAYER_SLOTS";
        ledger.enqueue(entry,iron("linked",1,2));
        var tag=ledger.save(new net.minecraft.nbt.CompoundTag());
        var row=tag.getList("Entries",net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0);
        row.remove("MenuOwner");
        assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(tag));
        row.putString("MenuOwner","UNKNOWN");
        assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(tag));
    }
    @Test void sameInventoryCannotBeReenteredDuringTheWrite(){
        var box=new Object();
        assertFalse(Cargo.writing(box));
        assertTrue(Cargo.beginWrite(box));
        try{assertTrue(Cargo.writing(box));assertFalse(Cargo.beginWrite(box));}
        finally{Cargo.endWrite(box);}
        assertFalse(Cargo.writing(box));
    }
}
