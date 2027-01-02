package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import net.minecraft.nbt.CompoundTag;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.DepotTickets.*;
import static dev.expedition.exchange.ForgeSupply.ORE;
import static dev.expedition.exchange.MasterGoods.*;

class SupplyJobTest {
    final UUID me=UUID.randomUUID(), other=UUID.randomUUID();
    final SupplyJob goal=SupplyJob.forge("fill","both").study();
    final Map<String,Integer> approve=Map.of(ORE,5,DUST,2);
    final Object barrel=new Object();
    final Target good=new Target("home",123,MATERIAL_BARREL,barrel);
    final DepotTickets permits=new DepotTickets();
    void arm(){permits.materials(me,good,100,30,goal,approve,true);}

    @Test void allLegalTargetsRoundTripWithoutPermissionsPricesOrCoordinates(){
        var goals=new HashSet<SupplyJob>();
        for(String track:List.of("industry","arcana","both"))goals.add(SupplyJob.master(track));
        for(String scope:List.of("all","fill","care","helmet","chestplate","leggings","boots"))
            for(String extra:List.of("","eye","sight","both")){
                var job=SupplyJob.forge(scope,extra);
                goals.add(job);goals.add(job.study());goals.add(job.components(true));
                goals.add(job.study("industry"));goals.add(job.study("arcana"));
            }
        var root=new CompoundTag();
        assertNull(SupplyJob.read(root,me));
        var paths=new HashSet<String>();
        for(var job:goals){
            root.put(SupplyJob.KEY,job.write(me));
            assertEquals(job,SupplyJob.read(root.copy(),me));
            assertTrue(paths.add(job.command()));
            assertEquals(Set.of("Owner","Scope","Extra","Track","Parts"),job.write(me).getAllKeys());
            assertFalse(job.command().contains("take"));
        }
        assertEquals(143,goals.size());
        assertEquals("forge fill both study source",goal.command());
        assertEquals("forge fill both study",goal.detail());
        assertEquals("forge care source parts",SupplyJob.forge("care","").components(true).command());
    }
    @Test void unknownFieldsCrossPlayerAndAnyCommandInjectionAreRejected(){
        var root=new CompoundTag();
        root.put(SupplyJob.KEY,goal.write(me));
        assertThrows(IllegalArgumentException.class,()->SupplyJob.read(root,other));
        root.getCompound(SupplyJob.KEY).putBoolean("Take",true);
        var before=root.copy();
        assertThrows(IllegalArgumentException.class,()->SupplyJob.read(root,me));
        assertEquals(before,root);
        assertThrows(IllegalArgumentException.class,()->SupplyJob.master("both source take"));
        assertThrows(IllegalArgumentException.class,()->SupplyJob.forge("fill","eye cancel"));
        assertThrows(IllegalArgumentException.class,()->goal.components(true));
        root.putString(SupplyJob.KEY,"bad");
        assertThrows(IllegalArgumentException.class,()->SupplyJob.read(root,me));
    }
    @Test void sameOwnerSamePhysicalVisitOnly(){
        arm();
        permits.click(other,good,101,99);
        assertNull(permits.claim(other,"home",101,99));
        permits.click(me,good,102,100);
        var request=assertInstanceOf(Material.class,permits.claim(me,"home",103,100));
        assertEquals(goal,request.job());
        assertTrue(request.take());
        assertNull(permits.claim(me,"home",103,100));
        arm();
        permits.click(me,good,120,1);
        assertNull(permits.claim(me,"home",121,2));
        arm();
        permits.click(me,good,120,1);
        assertNull(permits.claim(me,"away",121,1));
        arm();
        permits.click(me,good,120,1);
        assertNull(permits.claim(me,"home",30100,1));
    }
    @Test void renamedReplacedUnloadedOrWrongBarrelCancels(){
        for(var other:List.of(new Target("home",123,"工坊",barrel),new Target("home",123,MATERIAL_BARREL,new Object()),
                new Target("home",999,MATERIAL_BARREL,barrel),new Target("away",123,MATERIAL_BARREL,barrel))){
            arm();permits.click(me,other,102,5);
            assertNull(permits.claim(me,"home",103,5));
        }
        arm();good.instance().clear();
        permits.click(me,good,102,5);
        assertNull(permits.claim(me,"home",103,5));
    }
    @Test void inspectionOrDisconnectCancelsAnOlderWithdrawal(){
        arm();
        permits.materials(me,good,104,25,goal,approve,false);
        permits.click(me,good,110,2);
        assertFalse(((Material)permits.claim(me,"home",110,2)).take());
        arm();permits.clear(me);assertFalse(permits.pending(me,130));
        arm();permits.reset();assertFalse(permits.pending(me,130));
        assertThrows(IllegalArgumentException.class,()->permits.materials(me,good,100,31,goal,approve,true));
        var regular=new Target("home",123,"基地分拣",barrel);
        assertThrows(IllegalArgumentException.class,()->permits.materials(me,regular,100,30,goal,approve,true));
    }
    @Test void ceilingsNeverExpandOrCrossItemTypes(){
        assertEquals(Map.of(ORE,3),SourceBill.limit(approve,Map.of(ORE,3,STAR,9)));
        assertEquals(Map.of(ORE,5,DUST,2),SourceBill.limit(approve,Map.of(ORE,6,DUST,7)));
        assertTrue(SourceBill.limit(approve,Map.of()).isEmpty());
        for(String unsafe:List.of(EM,BASE,PEARL,TABLE,"minecraft:barrel","minecraft:diamond","enigmaticlegacy:void_pearl")){
            assertTrue(SourceBill.limit(Map.of(unsafe,1),Map.of(unsafe,1)).isEmpty());
            assertThrows(IllegalArgumentException.class,()->permits.materials(me,good,100,30,goal,Map.of(unsafe,1),true));
        }
    }
}
