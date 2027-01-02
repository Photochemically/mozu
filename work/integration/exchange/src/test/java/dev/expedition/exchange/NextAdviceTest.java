package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.NextAdvice.*;
import static dev.expedition.exchange.JourneyBook.Stock;
import static dev.expedition.exchange.ReturnOrder.NONE;
import static dev.expedition.exchange.StationPlan.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.TravelRecord.Focus;

class NextAdviceTest {
    final Stock meals=new Stock(0,2,0);
    final DepartureCheck shortFood=new DepartureCheck(meals,List.of(),"",false);
    final DepartureCheck ready=new DepartureCheck(NONE,List.of(),"",false);
    final ReturnOrder order=new ReturnOrder(UUID.randomUUID(),UUID.randomUUID(),Mode.DIVE,true,
        Focus.SITES,UUID.randomUUID(),new Stock(0,3,0),meals);
    Delivery delivery(Stock gap){
        return new Delivery(new JourneyBalance.Bill(gap,gap,gap),order);
    }

    @Test void privateClaimIsNotStockAndPartialDeliveryOnlyExposesDifference(){
        var due=delivery(meals);
        assertEquals(Step.WAIT,pack(shortFood,false,false,List.of(),NONE,due).step());
        assertFalse(shortFood.ready());
        assertEquals(meals,due.due());
        assertTrue(due.extra().empty());
        assertTrue(due.summary().contains("已领 行粮 1"));
        var changed=new Stock(1,4,3);
        var extra=delivery(changed);
        assertEquals(new Stock(1,2,3),extra.extra());
        assertEquals(Step.SUPPLY,pack(new DepartureCheck(changed,List.of(),"",false),false,false,List.of(),NONE,extra).step());
        assertEquals(meals,order.left());
    }
    @Test void handPickupNeverConsumesTheOrderOrAsksToStartAnotherOne(){
        var view=delivery(NONE);
        assertEquals(meals,view.deferred());
        assertTrue(view.due().empty());
        assertEquals(Step.REVIEW,pack(ready,false,false,List.of(),NONE,view).step());
        assertEquals(Step.READY,pack(ready,false,false,List.of(),NONE,new Delivery(view.bill(),null)).step());
        assertEquals(Step.OPEN,pack(ready,false,true,List.of(),NONE,view).step());
        assertEquals(Step.VERIFY,pack(ready,true,true,List.of(),NONE,null).step());
    }
    @Test void priorityHonoursBreathingAndIdentifiedToolsBeforeProduction(){
        var bill=new PackingTool.Bill(PackingTool.BRUSH,PackingTool.State.READY,List.of());
        var air=new DepartureCheck(meals,List.of("刷子"),"接好气源",false);
        var dirt=new DepartureCheck(meals,List.of("刷子"),"",false);
        assertEquals("接好气源",NextAdvice.check(air));
        assertEquals(Step.AIR,pack(air,false,false,List.of(bill),meals,delivery(NONE)).step());
        assertEquals(Step.TOOL,pack(dirt,false,false,List.of(bill),meals,delivery(NONE)).step());
        var unknown=new PackingTool.Bill(PackingTool.BRUSH,PackingTool.State.UNCHECKED,List.of());
        assertEquals(Step.PACK,pack(dirt,false,false,List.of(unknown),NONE,delivery(meals)).step());
        assertEquals(Step.MAKE,pack(dirt,false,false,List.of(unknown),meals,delivery(NONE)).step());
        assertEquals(Step.VERIFY,pack(new DepartureCheck(NONE,List.of(),"",true),false,false,List.of(),NONE,null).step());
    }
    @Test void projectedBatchIsCappedAndNeverMarksTheBagReady(){
        var supply=new Stock(0,4,1);
        var next=pack(shortFood,false,false,List.of(),supply,delivery(NONE));
        assertEquals(Step.MAKE,next.step());
        assertTrue(next.text().endsWith("行粮 2"));
        assertFalse(shortFood.ready());
        assertEquals(Step.WAIT,pack(shortFood,false,false,List.of(),new Stock(4,0,0),delivery(meals)).step());
    }
    @Test void gearPauseIsNeitherAReceiptNorAnExtraRequest(){
        var lens=new Stock(0,0,1);
        var view=new Delivery(new JourneyBalance.Bill(lens,lens,NONE),null);
        assertTrue(view.linked());
        assertTrue(view.extra().empty());
        assertEquals(Step.GEAR,pack(new DepartureCheck(lens,List.of(),"",false),false,false,List.of(),NONE,view).step());
    }
    @Test void parcelArithmeticConservesNeedsAcrossPartialHandAndOrderChanges(){
        for(int l=0;l<=6;l++)for(int f=0;f<=6;f++)for(int p=0;p<=6;p++){
            var left=new Stock(l,f,p);
            if(left.empty())continue;
            var receipt=new ReturnOrder(order.owner(),order.trip(),order.mode(),true,order.focus(),order.revision(),new Stock(6,6,6),left);
            var gap=new Stock(2,3,4);
            var view=new Delivery(new JourneyBalance.Bill(gap,gap,gap),receipt);
            assertEquals(gap,sum(view.due(),view.extra()));
            assertEquals(left,sum(view.due(),view.deferred()));
            assertEquals(receipt.issued(),sum(receipt.received(),left));
        }
    }
    Stock sum(Stock a,Stock b){
        return new Stock(a.lights()+b.lights(),a.meals()+b.meals(),a.powders()+b.powders());
    }
    @Test void usableOrHeldWorkDisplacesTravelAndShortagesDoNotImplyReadiness(){
        var missing=Map.of("minecraft:obsidian",1);
        var quote=new SourceBill(missing,Map.of(),0,false,false,Map.of());
        var bench=new WorkFloor.Site("工作台",WorkFloor.Level.READY,null,"");
        var ok=new WorkOrder.Action("x",1,1,1,missing,Map.of(),bench,"",1);
        var held=new WorkOrder.Action("x",1,0,0,Map.of(),Map.of(),null,"",1);
        var shortOne=new WorkOrder.Action("x",1,0,1,missing,missing,bench,"",1);
        assertEquals(Workshop.LOCAL,workshop(ok,quote,true));
        assertEquals(Workshop.LOCAL,workshop(held,quote,true));
        assertEquals(Workshop.BARREL,workshop(shortOne,quote,true));
        assertEquals(Workshop.SEARCH,workshop(shortOne,quote,false));
        assertEquals(Workshop.SMELT,workshop(shortOne,new SourceBill(missing,missing,0,false,false,Map.of()),true));
        assertEquals(Workshop.DETAIL,workshop(null,new SourceBill(Map.of(),Map.of(),1,false,false,Map.of()),true));
        assertEquals(Workshop.SEARCH,workshop(null,new SourceBill(Map.of("minecraft:emerald",1),Map.of(),0,false,false,Map.of()),true));
    }
    @Test void sealedForecastNeverPromotesAnUnpackedOutputOrManualTransfer(){
        var row=new Row(Job.KITCHEN);
        row.make("手作","bread",2,0);
        assertEquals(StationStep.UNPACK,station(List.of(row),true,0,3).step());
        var full=station(List.of(row),true,2,3);
        assertEquals(StationStep.SPACE,full.step());
        assertEquals(2,full.amount());
        assertNull(full.row());
    }
    @Test void physicallyFundedRowsRespectTaskOrderAndIdleRowsDoNotCoverUpWaiting(){
        var trip=new Row(Job.TRIP);
        trip.waiting=meals;
        var farm=new Row(Job.FARM);
        var kitchen=new Row(Job.KITCHEN);
        var allocated=List.of(trip,farm,kitchen);
        assertEquals(StationStep.WAIT,station(allocated,false,0,0).step());
        farm.gap("seed",2);
        assertEquals(StationStep.COLLECT,station(allocated,false,0,0).step());
        assertEquals(StationStep.TOP_UP,station(allocated,false,0,1).step());
        kitchen.make("手作","bread",1,0);
        assertSame(kitchen,station(allocated,false,0,1).row());
        farm.make("手作","wheat",9,1);
        assertSame(farm,station(allocated,false,0,1).row());
        assertEquals(StationStep.REVIEW,station(List.of(),false,0,0).step());
    }
    @Test void expandedListsKeepExactFocusAndPartsAndDoNotAliasTake(){
        var tree=new CommandDispatcher<CommandSourceStack>();
        tree.register(DepartureDesk.commands());
        tree.register(DepotDesk.commands());
        tree.register(SourceDesk.commands(SupplyJob.forge("fill","")));
        for(String command:List.of("trip pack detail","trip dive long pack sites detail","trip dive pack all detail",
            "trip pack line","trip mine more","trip dive long more","depot routes","depot help","source list","source parts list","source parts next","source parts check","source parts take")){
            var parsed=tree.parse(command,(CommandSourceStack)null);
            assertFalse(parsed.getReader().canRead(),command);
            assertNotNull(parsed.getContext().getCommand(),command);
        }
    }
}
