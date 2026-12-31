package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.DepotRules.*;
import static dev.expedition.exchange.DepotTask.Purpose.*;
import static dev.expedition.exchange.StationPlan.*;
import static dev.expedition.exchange.StationPlanTest.*;
import static dev.expedition.exchange.TaskStock.*;
import static dev.expedition.exchange.DepotPlanTest.goods;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.JourneyBook.Stock;

class DepotTaskTest {
    static final String COCOA=MC+"cocoa_beans",DOUGH=CREATE+"dough",MONEY=MC+"emerald",KITCHEN="厨房",BERRY=MC+"sweet_berries";
    static final String BLUE=MC+"blue_wool",BLUEBED=MC+"blue_bed",PANE=MC+"glass_pane",GLASS=MC+"glass";
    private static StationPlan order(DepotTask.Purpose purpose,int count,Map<String,Integer> stock){
        var p=new StationPlan(stock);
        new DepotTask(purpose,count,"",StationTrip.AUTO).order(p,r->true);
        conserved(stock,p);
        return p;
    }
    static StationPlan build(DepotTask task,Map<String,Integer> stock,Craft craft){
        var p=new StationPlan(stock);
        p.build(task.pieces(task.palette(p)),craft);
        conserved(stock,p);
        return p;
    }
    @Test void switchesAndBounds() throws Exception {
        var file=CatalogTest.read("task_lists","tasks");
        assertEquals(10,DepotTask.read(file));
        for(var k:List.of("minutes","route"))for(int n:List.of(-1,0,11)){
            var data=file.deepCopy();
            data.getAsJsonArray("tasks").get(0).getAsJsonObject().addProperty(k,n);
            var read=Catalog.load(s->s.equals("tasks")?data:null,s->s.equals("tasks"),(s,e)->{});
            assertEquals(0,read.taskMinutes());
            assertEquals(List.of("tasks"),read.invalid());
        }
        assertThrows(IllegalArgumentException.class,()->new DepotTask(TRIP));
        assertThrows(IllegalArgumentException.class,()->new DepotTask(BED,2,"red",StationTrip.AUTO));
        assertThrows(IllegalArgumentException.class,()->new DepotTask(STUDY,1,"blue",StationTrip.AUTO));
        assertThrows(IllegalArgumentException.class,()->new DepotTask(ROOM,1,"*",StationTrip.AUTO));
        assertThrows(IllegalArgumentException.class,()->new DepotTask(SEEDS,3,"",StationTrip.AUTO));
        assertEquals("depot plan build carpet light_blue",new DepotTask(CARPET,1,"light_blue",StationTrip.AUTO).command());
        assertEquals("depot plan trip dive long",DepotTask.travel(new StationTrip(Mode.DIVE,true)).command());
    }
    @Test void twoOrdersReserveHomeMealsOnceAndDoNotPrepareOtherBaskets(){
        var p=order(ENGINEER,2,Map.of(BREAD,1,W,6,MC+"potato",10,COCOA,8,COMB,3));
        var row=p.rows.get(0);
        assertEquals(Map.of(BREAD,6,MC+"baked_potato",36),row.targets);
        assertEquals(Map.of(BREAD,3,MC+"baked_potato",30),row.missing);
        assertEquals(Map.of(W,9,MC+"potato",30),row.alternative);
        assertEquals(8,p.left(COCOA));assertEquals(3,p.left(COMB));
    }
    @Test void servicesQuoteBothFeesAndInputsAndNeverGenerateTradeOutputs(){
        for(var kind:List.of(SEEDS,APPLE,BERRIES)){
            var r=order(kind,2,Map.of(MONEY,1)).rows.get(0);
            assertEquals(1,r.missing.get(MONEY));
            assertEquals(2,r.targets.size());
            assertTrue(r.work.isEmpty());
            assertEquals(kind==SEEDS?Job.FARM:Job.KITCHEN,r.job);
        }
        assertEquals(Map.of(S,32,MONEY,2),order(SEEDS,2,Map.of()).rows.get(0).missing);
        assertEquals(Map.of(BERRY,1),order(BERRIES,1,Map.of(BERRY,11,MONEY,1)).rows.get(0).missing);
        assertEquals(Map.of(MC+"apple",4),order(APPLE,1,Map.of(MONEY,1)).rows.get(0).missing);
    }
    @Test void selectOnlyEligibleRecipesAndRequoteWhenReplacementArrives(){
        var bare=new StationPlan(Map.of(DOUGH,8,COCOA,5));
        new DepotTask(OUTFITTER).order(bare,r->r!=KitchenPrep.Route.DOUGH);
        assertEquals(8,bare.left(DOUGH));
        assertEquals(Map.of(W,8),bare.rows.get(0).alternative);
        var hot=order(OUTFITTER,1,Map.of(DOUGH,8,COCOA,5,COMB,2));
        assertTrue(hot.rows.get(0).missing.isEmpty());
        assertEquals(32,made(hot.rows.get(0),COOKIE));
        var mixed=order(OUTFITTER,1,Map.of(W,4,DOUGH,3,COCOA,5));
        assertEquals(Map.of(DOUGH,1),mixed.rows.get(0).alternative);
        assertEquals(Map.of(COOKIE,8),mixed.rows.get(0).replaces);
        assertEquals(24,made(mixed.rows.get(0),COOKIE));
    }
    @Test void driedBlocksCountOnlyAfterUnpackingAndNeverLeaveImaginarySurplus(){
        String block=MC+"dried_kelp_block",dried=MC+"dried_kelp";
        var p=order(MACHINIST,1,Map.of(block,2,MC+"pumpkin_pie",2));
        assertEquals(Map.of(dried,6),p.rows.get(0).missing);
        assertEquals(Map.of(block,1),p.rows.get(0).alternative);
        var full=order(MACHINIST,1,Map.of(block,3,MC+"pumpkin_pie",2));
        assertTrue(full.rows.get(0).missing.isEmpty());
        assertEquals(3,full.rows.get(0).work.get(0).extra());
        assertEquals(0,full.left(dried));
    }
    @Test void directAndRawHandPackingHintsDoNotDoubleTheSameNeed(){
        var p=order(OUTFITTER,1,Map.of(COCOA,5,COMB,1,W,6));
        var bag=new DepotPlanTest.Bag().put(27,goods(COOKIE,50)).put(28,goods(W,8)).put(29,goods(COMB,6));
        var input=List.copyOf(bag.slots);
        var accepted=List.of(new Good(COOKIE,1),new Good(W,1),new Good(COMB,1));
        assertEquals(Map.of(COOKIE,8,COMB,1),p.topUp(accepted,input,64).moved());
        assertEquals(Map.of(W,2,COMB,1),p.topUp(accepted,input,64,true).moved());
        assertEquals(input,bag.slots);
    }
    @Test void aSelectedColourIsBindingAndSinglePiecesIgnoreUnrelatedFurniture(){
        var stock=Map.of(BLUEBED,1,RED,4,MC+"blue_carpet",3,MC+"oak_planks",3);
        var selected=build(new DepotTask(BED),stock,BENCH);
        assertEquals(Map.of(BLUEBED,1),selected.rows.get(0).held);
        var red=build(new DepotTask(BED,1,"red",StationTrip.AUTO),stock,BENCH);
        assertEquals(1,made(red.rows.get(0),MC+"red_bed"));
        assertEquals(1,red.left(BLUEBED));
        var carpet=build(new DepotTask(CARPET),Map.of(BLUEBED,1,RED,2),BENCH);
        assertEquals(Map.of(RED,2),carpet.rows.get(0).held);
    }
    @Test void incompleteHideAlternativeSurvivesDeliveryAndDoesNotSpendTwice(){
        var goal=new DepotTask(FRAME);
        String hide=MC+"rabbit_hide",leather=MC+"leather",stick=MC+"stick";
        for(int n=1;n<=3;n++){
            var p=build(goal,Map.of(hide,n,stick,8),BENCH);
            assertEquals(Map.of(hide,4-n),p.rows.get(0).alternative);
            assertEquals(Map.of(leather,1),p.rows.get(0).replaces);
            assertEquals(0,p.left(hide));
            var after=build(goal,Map.of(hide,n,stick,8,leather,1),BENCH);
            assertEquals(n,after.left(hide));
            assertTrue(after.rows.get(0).alternative.isEmpty());
        }
    }
    @Test void spaceCountsMergeRoomBedsAndOnlyReleasesAcceptedBarrelBoxes(){
        var parcels=List.of(new Parcel(0,"工坊",null,Map.of(BLUEBED,2,GLASS,15)),
            new Parcel(30,"工坊",null,Map.of(GLASS,64)),new Parcel(1,"牧场",null,Map.of(W,6)));
        var boxes=count(Job.SHOP,parcels);
        java.util.function.ToIntFunction<String> cap=id->id.equals(BLUEBED)?1:64;
        assertEquals(3,boxes.extraSlots(0,Map.of(),cap));
        assertEquals(2,boxes.extraSlots(0,Map.of(GLASS,15),cap));
        assertEquals(0,boxes.extraSlots(2,Map.of(GLASS,15),cap));
        assertEquals(1,boxes.extraSlots(2,Map.of(GLASS,14),cap));
        assertThrows(IllegalArgumentException.class,()->boxes.extraSlots(27,Map.of(),cap));
    }
    @Test void windowSubtractsExistingPanesAndShowsExcessFromOneWholeCraft(){
        var p=build(new DepotTask(WINDOW),Map.of(GLASS,6,PANE,15),BENCH);
        var r=p.rows.get(0);
        assertEquals(16,made(r,PANE));
        assertEquals(15,r.work.get(0).extra());
        assertTrue(r.missing.isEmpty());
        assertEquals(Map.of(GLASS,1),build(new DepotTask(WINDOW),Map.of(GLASS,5),BENCH).rows.get(0).missing);
    }
    @Test void studySharesAcceptedPlanksAndSlabsAndCreditsExistingShelf(){
        var bench=new Craft(){
            public boolean known(RoomPlan.Piece piece){return true;}
            public boolean accepts(RoomPlan.Piece piece,int index,String id){
                return piece.grid().get(index).equals(id.replace("birch_","oak_"));
            }
        };
        var stock=Map.of(MC+"oak_planks",4,MC+"birch_planks",5,MC+"bookshelf",1,MC+"birch_slab",3);
        var p=build(new DepotTask(STUDY),stock,bench);
        var r=p.rows.get(0);
        assertEquals(Map.of(MC+"oak_planks",1),r.missing);
        assertEquals(0,p.left(MC+"birch_planks"));
        assertEquals(1,made(r,MC+"chiseled_bookshelf"));
        assertEquals(0,made(r,MC+"bookshelf"));
    }
    @Test void reorderingAndUnpackingFragmentsNeverCreatesSupply(){
        var a=new Parcel(4,KITCHEN,new Part(-80,0,0),Map.of(W,3));
        var b=new Parcel(33,KITCHEN,new Part(-80,0,1),Map.of(W,4));
        var c=new Parcel(1,KITCHEN,new Part(-80,1,0),Map.of(W,2));
        var initial=count(Job.KITCHEN,List.of(b,c,a));
        assertEquals(2,initial.barrel());assertEquals(1,initial.carried());
        assertEquals(Map.of(W,9),initial.sealed());
        var loose=Map.of(W,3);
        var rest=count(Job.KITCHEN,List.of(b,c));
        assertEquals(initial.sealed(),rest.after(loose));
        assertEquals(rest,count(Job.KITCHEN,List.of(c,b)));
        assertEquals(Map.of(W,3),loose);
        assertEquals(Map.of(W,9),count(Job.KITCHEN,List.of()).after(initial.sealed()));
        assertThrows(IllegalArgumentException.class,()->count(Job.KITCHEN,List.of(a,a)));
    }
    @Test void conflictingKeysAreQuarantinedButUnnumberedPhysicalPackagesAreDistinct(){
        var key=new Part(4,1,0);
        var items=Map.of(COCOA,4);
        var result=count(Job.KITCHEN,List.of(new Parcel(0,KITCHEN,key,items),new Parcel(27,KITCHEN,key,Map.of()),
            new Parcel(12,KITCHEN,null,items),new Parcel(13,KITCHEN,null,items),new Parcel(24,"厨*",null,items),
            new Parcel(5,HUB,null,items),new Parcel(6,"牧场",null,items)));
        assertEquals(2,result.conflicts());
        assertEquals(3,result.ignored());
        assertEquals(Map.of(COCOA,8),result.sealed());
        assertThrows(IllegalArgumentException.class,()->new Parcel(54,KITCHEN,key,items));
        assertThrows(IllegalArgumentException.class,()->new Parcel(24,KITCHEN,key,Map.of(COCOA,577)));
    }
    private static CompoundTag box(){
        var tag=new CompoundTag();
        var list=new ListTag();
        tag.putInt("Size",9);
        var item=new CompoundTag();
        item.putInt("Slot",8);
        item.putString("id",W);
        item.putByte("Count",(byte)3);
        list.add(item);
        tag.put("Items",list);
        return tag;
    }
    @Test void guardedNineSlotManifestRejectsNestedStacksCapabilitiesInvalidSizesAndDuplicateSlots(){
        assertTrue(TaskParcels.plainManifest(box()));
        for(String key:List.of("tag","ForgeCaps","Slot","Count","extra")){
            var tag=box();
            tag.getList("Items",10).getCompound(0).put(key,new CompoundTag());
            assertFalse(TaskParcels.plainManifest(tag));
        }
        for(int n:List.of(-1,0,10,Integer.MAX_VALUE)){
            var tag=box();
            tag.putInt("Size",n);assertFalse(TaskParcels.plainManifest(tag));
            tag.putInt("Size",9);tag.getList("Items",10).getCompound(0).putInt("Slot",n==0?9:n);
            assertFalse(TaskParcels.plainManifest(tag));
        }
        var tag=box();var list=tag.getList("Items",10);
        list.add(list.get(0).copy());
        assertFalse(TaskParcels.plainManifest(tag));
    }
    @Test void incompleteFragmentMetadataCannotBeCountedAsUnnumbered(){
        var tag=new CompoundTag();var fragment=new CompoundTag();
        assertNull(TaskParcels.key(tag));
        tag.put("Fragment",fragment);
        assertThrows(IllegalArgumentException.class,()->TaskParcels.key(tag));
        fragment.putInt("OrderId",55);fragment.putInt("LinkIndex",1);fragment.putInt("Index",2);
        assertEquals(new Part(55,1,2),TaskParcels.key(tag));
        fragment.putInt("Index",-1);
        assertThrows(IllegalArgumentException.class,()->TaskParcels.key(tag));
    }
    @Test void oneForecastCanSpendTheSameFragmentOnOnlyOneProduct(){
        var stock=Map.of(SHARD,3,MC+"prismarine_crystals",5);
        var extra=count(Job.TRIP,List.of(new Parcel(35,"远征补给",new Part(5,0,0),Map.of(SHARD,1))));
        var both=extra.after(stock);
        var after=StationPlan.preview(both);
        var trip=DepotTask.travel(new StationTrip(Mode.DIVE,true));
        trip.trip().apply(after,new Stock(2,0,2),new Stock(1,0,0),ProvisionOrderTest.active(Mode.DIVE),true);
        assertEquals(1,made(after.rows.get(0),MC+"sea_lantern"));
        assertEquals(0,made(after.rows.get(0),FieldFind.DIVE.item));
        conserved(both,after);
        assertEquals(3,stock.get(SHARD));
    }
    @Test void historyComparesOnlySameOwnerTaskAndBarrelAndExpiresWithoutATick(){
        var a=UUID.randomUUID();var b=UUID.randomUUID();
        var book=new History();
        Object barrel=new Object();
        var target=new DepotTickets.Target("a",13,HUB,barrel);
        var clone=new DepotTickets.Target("a",13,HUB,new Object());
        var other=new DepotTickets.Target("b",13,HUB,barrel);
        var task=new DepotTask(OUTFITTER);
        var start=order(OUTFITTER,1,Map.of()).rows.get(0);
        var more=order(OUTFITTER,1,Map.of(W,4,COCOA,3,COMB,2)).rows.get(0);
        assertNull(book.compare(a,target,task,0,10,start));
        assertNull(book.compare(b,target,task,1,10,more));
        var delta=book.compare(a,target,task,2,10,more);
        assertEquals(Map.of(COMB,2,COOKIE,16),delta.fewer());
        assertEquals(Map.of(W,4,COCOA,3),delta.rawFewer());
        assertEquals(delta.fewer(),book.compare(b,target,task,3,10,start).more());
        var same=book.compare(a,target,task,4,10,more);
        assertTrue(same.fewer().isEmpty() && same.more().isEmpty());
        assertNull(book.compare(a,target,task,600004,10,start));
        assertNull(book.compare(a,clone,task,600005,10,start));
        assertNull(book.compare(a,other,task,600006,10,start));
        assertNull(book.compare(a,other,new DepotTask(APPLE),600007,10,order(APPLE,1,Map.of()).rows.get(0)));
        book.clear(b);assertNull(book.compare(b,target,task,8,10,more));
        book.reset();assertNull(book.compare(a,other,task,600008,10,start));
        java.lang.ref.Reference.reachabilityFence(barrel);
    }
    @Test void singleUseTicketAndWrongStationOrJourneyCannotLeakAShoppingList(){
        var a=UUID.randomUUID();var b=UUID.randomUUID();
        var tickets=new DepotTickets();
        Object barrel=new Object();
        var target=new DepotTickets.Target("a",0,KITCHEN,barrel);
        var goal=new DepotTask(OUTFITTER);
        assertThrows(IllegalArgumentException.class,()->tickets.inspect(a,target,0,30,StationTrip.AUTO,new DepotTask(ROOM)));
        assertThrows(IllegalArgumentException.class,()->tickets.inspect(a,target,0,30,new StationTrip(Mode.DIVE,true),goal));
        tickets.inspect(a,target,0,30,StationTrip.AUTO,goal);
        tickets.inspect(b,target,0,30);
        tickets.click(a,target,1,2);tickets.click(b,target,1,2);
        assertNull(assertInstanceOf(DepotTickets.Inspection.class,tickets.claim(b,"a",2,2)).task());
        assertEquals(goal,assertInstanceOf(DepotTickets.Inspection.class,tickets.claim(a,"a",2,2)).task());
        assertNull(tickets.claim(a,"a",2,2));
        tickets.inspect(a,target,0,30,StationTrip.AUTO,goal);
        tickets.click(a,target,30000,5);
        assertNull(tickets.claim(a,"a",30000,5));
        java.lang.ref.Reference.reachabilityFence(barrel);
    }
    @Test void largePreviewRemainsBoundedAndSeparateFromOrdinaryBarrelCapacity(){
        var map=new HashMap<String,Integer>();
        for(int i=0;i<MAX_TYPES;i++)map.put("sample:"+i,64);
        assertThrows(IllegalArgumentException.class,()->new StationPlan(map));
        var after=StationPlan.preview(map);
        var task=new DepotTask(STUDY);
        after.build(task.pieces("red"),BENCH);
        assertEquals(22,after.rows.get(0).missing.values().stream().mapToInt(n->n).sum());
        map.put(W,1);
        assertThrows(IllegalArgumentException.class,()->StationPlan.preview(map));
    }
    @Test void randomizedPartialArrivalsAndBothSubstitutesConserveAllGoodsAndCloseQuotedBaskets(){
        var random=new Random(71001);
        var products=List.of(W,COCOA,DOUGH,COOKIE,COMB,BREAD,MC+"potato",MC+"baked_potato",MC+"kelp",
            MC+"dried_kelp",MC+"dried_kelp_block",CAKE,P,SUGAR,EGG);
        var tasks=List.of(ENGINEER,MACHINIST,OUTFITTER);
        for(int i=0;i<900;i++){
            var kind=tasks.get(i%3);
            var task=new DepotTask(kind,1+i%2,"",StationTrip.AUTO);
            var packed=new ArrayList<Parcel>();
            var loose=new LinkedHashMap<String,Integer>();var total=new LinkedHashMap<String,Integer>();
            for(String id:products){
                int n=random.nextInt(10),sent=random.nextInt(n+1);
                if(n>0)total.put(id,n);
                if(n>sent)loose.put(id,n-sent);
                if(sent>0)packed.add(new Parcel(packed.size()+27,KITCHEN,new Part(100,0,packed.size()),Map.of(id,sent)));
            }
            var first=count(Job.KITCHEN,packed);
            assertEquals(total,first.after(loose));
            var plan=StationPlan.preview(first.after(loose));
            task.order(plan,r->true);
            conserved(total,plan);
            var row=plan.rows.get(0);
            var refill=new HashMap<>(total);
            difference(row.missing,row.replaces).forEach((k,v)->refill.merge(k,v,Integer::sum));
            row.alternative.forEach((k,v)->refill.merge(k,v,Integer::sum));
            var check=order(kind,task.rounds(),refill).rows.get(0);
            assertTrue(check.missing.isEmpty(),()->task+" "+total+" "+row.alternative+" "+check.missing);
        }
    }
}
