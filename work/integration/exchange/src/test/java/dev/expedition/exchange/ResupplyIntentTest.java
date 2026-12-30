package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.JourneyBook.*;
import static dev.expedition.exchange.TravelRecord.Focus;
import static dev.expedition.exchange.RefillPlan.*;

class ResupplyIntentTest {
    final UUID id=UUID.randomUUID();
    final Stock cap=new Stock(6,2,0);
    final CompoundTag data=new CompoundTag();
    JourneyBook begin(Focus f){
        var live=JourneyBook.start(id,Mode.MINE,false,HaulPlanTest.snap(Map.of()));
        data.put(LIVE,live.write());
        assertTrue(TravelRecord.begin(data,live,f,new TravelFrame.Reader().frame()));
        return live;
    }
    ResupplyIntent bind(){
        var key=ResupplyIntent.active(data,id,Mode.MINE,false,Focus.WILD);
        return new ResupplyIntent(id,key,Mode.MINE,false,Focus.WILD,false,cap);
    }
    @Test void commandTreeOnlyAcceptsRealFocusAndExplicitFullSuffix(){
        var d=new CommandDispatcher<CommandSourceStack>();
        d.register(DepartureDesk.commands());
        for(var m:Mode.values())for(boolean longer:List.of(false,true)){
            var key=TripCrew.key(m,longer);
            for(var f:Focus.values())for(String opt:List.of(" line "+f.key()," refill "+f.key()," refill "+f.key()+" full")){
                var parsed=d.parse(key+opt,(CommandSourceStack)null);
                assertEquals(f.available(m,true,true,true),!parsed.getReader().canRead());
                if(!parsed.getReader().canRead())assertNotNull(parsed.getContext().getCommand());
            }
        }
        for(String cmd:List.of("trip pack line","trip mine refill","trip dive long line")){
            var parsed=d.parse(cmd,(CommandSourceStack)null);
            assertFalse(parsed.getReader().canRead());
            assertNotNull(parsed.getContext().getCommand());
        }
        for(String cmd:List.of("trip pack refill","trip path refill full","trip mine line wild full","trip ruin refill wild 64"))
            assertTrue(d.parse(cmd,(CommandSourceStack)null).getReader().canRead());
    }
    @Test void ownerNonceLengthAndRouteCannotChangeEvenWhenNotesAreRecreated(){
        var before=bind();
        assertNull(before.trip());
        var live=begin(Focus.WILD);
        assertThrows(IllegalArgumentException.class,()->before.check(data,id));
        var intent=bind();
        assertEquals(live.key(),intent.trip());
        assertThrows(IllegalArgumentException.class,()->intent.check(data,UUID.randomUUID()));
        assertThrows(IllegalArgumentException.class,()->ResupplyIntent.active(data,id,Mode.MINE,true,Focus.WILD));
        assertThrows(IllegalArgumentException.class,()->ResupplyIntent.active(data,id,Mode.RUIN,false,Focus.WILD));
        assertThrows(IllegalArgumentException.class,()->ResupplyIntent.active(data,id,Mode.MINE,false,Focus.ALL));
        data.put(LIVE,live.refill(Map.of("minecraft:torch",2)).write());
        intent.check(data,id);
        begin(Focus.WILD);
        assertThrows(IllegalArgumentException.class,()->intent.check(data,id));
    }
    @Test void brokenPairCannotAuthorizeAndNoRequestPersists(){
        var live=begin(Focus.WILD);
        data.remove(LIVE);
        assertThrows(IllegalArgumentException.class,this::bind);
        data.put(LIVE,live.write());
        data.remove(TravelRecord.ACTIVE);
        assertThrows(IllegalArgumentException.class,this::bind);
        data.remove(LIVE);
        var request=bind();
        assertTrue(data.isEmpty());
        var q=new RefillRequests();
        assertThrows(IllegalArgumentException.class,()->q.arm(UUID.randomUUID(),Mode.MINE,false,0,60,request));
        assertThrows(IllegalArgumentException.class,()->q.arm(id,Mode.DIVE,false,0,60,request));
        assertThrows(IllegalArgumentException.class,()->q.arm(id,Mode.MINE,true,0,60,request));
        q.arm(id,Mode.MINE,false,0,60,request);
        assertNull(q.claim(UUID.randomUUID(),1));
        assertEquals(request,q.claim(id,1).intent());
        assertNull(q.claim(id,2));
        q.arm(id,Mode.MINE,false,0,60,request);
        q.reset();
        assertNull(q.claim(id,2));
    }
    @Test void reopenedStockCanOnlyReduceEachKindAndActualReceiptExcludesRestocking(){
        var live=begin(Focus.WILD);
        var intent=bind();
        var current=new Stock(4,9,5);
        assertEquals(new Stock(4,2,0),intent.limit(current));
        var lamp=new Cell("minecraft:torch",Kind.DRY,8,64);
        var meal=new Cell(FieldRation.MINE.item,Kind.MEAL,1,16);
        var powder=new Cell(FieldFind.MINE.item,Kind.POWDER,3,16);
        var cells=List.of(lamp,meal,powder,Cell.EMPTY,Cell.EMPTY,Cell.EMPTY);
        var plan=build(cells,3,intent.limit(current),false);
        assertEquals(new Stock(4,1,0),plan.moved);
        assertEquals(new Stock(0,1,0),plan.unavailable);
        assertTrue(plan.noSpace.empty());
        var inv=new RefillPlanTest.Inventory(cells);
        assertEquals(Outcome.APPLIED,plan.apply(inv));
        assertEquals(powder,inv.read(2));
        var updated=live.refill(plan.withdrawals());
        assertTrue(updated.finish(HaulPlanTest.snap(Map.of(lamp.id(),4,meal.id(),1))).changes().isEmpty());
    }
    @Test void materialChangesBetweenArmingAndOpeningReplanAgainstTheSameCeiling(){
        var request=bind();
        var ready=new Stock(2,0,0);
        var raw=Map.of("minecraft:stick",1,"minecraft:coal",1);
        var bill=ResupplyPlan.reserve(Mode.MINE,new Stock(8,2,0),ready,
            HaulPlanTest.planner(Mode.MINE,raw),ProvisionOrderTest.active(Mode.MINE));
        assertEquals(new Stock(2,2,0),request.limit(bill.gaps(request.full())));
        assertEquals(cap,request.limit(bill.gaps(true)));
        var smaller=new ResupplyIntent(id,null,Mode.MINE,false,Focus.WILD,false,bill.gaps(false));
        var lost=ResupplyPlan.reserve(Mode.MINE,new Stock(8,2,0),ready,
            HaulPlanTest.planner(Mode.MINE,Map.of()),ProvisionOrderTest.active(Mode.MINE));
        assertEquals(new Stock(2,2,0),smaller.limit(lost.gaps(false)));
        assertTrue(smaller.limit(new Stock(0,0,1)).empty());
    }
    @Test void oneFreeSlotFavorsEnoughMatchingLightsAcrossSplitStacks(){
        var small=new Cell("minecraft:glowstone",Kind.WET,4,64);
        var lamp=new Cell("minecraft:lantern",Kind.WET,3,64);
        var inputs=List.of(small,lamp,lamp,Cell.EMPTY);
        var plan=build(inputs,3,new Stock(6,0,0),true);
        assertEquals(Map.of(lamp.id(),6),plan.withdrawals());
        var inv=new RefillPlanTest.Inventory(inputs);
        assertEquals(Outcome.APPLIED,plan.apply(inv));
        assertEquals(List.of(small,Cell.EMPTY,Cell.EMPTY,lamp.size(6)),inv.slots);
        // When both choices cover the request, the original container order wins.
        assertEquals(Map.of(small.id(),4),build(inputs,3,new Stock(4,0,0),true).withdrawals());
    }
    @Test void distinguishFullBagFromWrongItemAndSourceShortage(){
        var inv=new RefillPlanTest();
        var cells=List.of(inv.torch,inv.lamp,inv.meal,inv.powder,inv.lamp.size(61),inv.meal.size(15),Cell.BLOCKED);
        var plan=build(cells,4,inv.need,true);
        assertEquals(new Stock(3,1,0),plan.moved);
        assertEquals(new Stock(1,0,0),plan.unavailable);
        assertEquals(new Stock(2,1,3),plan.noSpace);
        assertFalse(plan.withdrawals().containsKey(inv.torch.id()));
    }
}
