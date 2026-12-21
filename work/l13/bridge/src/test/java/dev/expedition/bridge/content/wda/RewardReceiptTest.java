package dev.expedition.bridge.content.wda;

import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.ExteriorLedger.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.Action.*;
import static dev.expedition.bridge.content.wda.SideRewards.*;
import static dev.expedition.bridge.content.wda.BuildingDiscoveryTest.*;

class RewardReceiptTest {
    static final String GIFT="immersiveengineering:gameplay/hero_of_the_village/machinist";
    static final String BOOK="apotheosis:book",ITEM="immersiveengineering:component_steel";
    final UUID player=UUID.randomUUID(),other=UUID.randomUUID(),drop=UUID.randomUUID();
    final BuildingDiscovery d=new BuildingDiscovery(OVER,Mode.SETTLE);
    final RewardReceipts receipts=d.rewards.receipts;
    static Ref line(BuildingDiscovery d,String root,String item,int count,int value){
        int index=d.rewards.append(d,new Sample(root,Stage.GENERATED,
                List.of(new Line(item,count,value,value>SideRewards.base(root,item))),0,0,null));
        return new Ref(index,0);
    }
    static Event ground(Ref ref,String item,UUID uuid){
        var tag=new CompoundTag();tag.putString("id",item);tag.putByte("Count",(byte)1);
        return new Event(ref,DROP,0,6,null,uuid,tag);
    }
    static Event gain(Ref ref,Action action,int count,UUID actor){
        return new Event(ref,action,count,8,actor,null,null);
    }
    Ref gift(int n){return line(d,GIFT,ITEM,n,720);}
    @Test void successBooleansAndVanishingStacksAreNotReceiptEvidence(){
        assertEquals(2,delta(6,8,5,3));assertEquals(0,delta(0,0,1,1));
        assertEquals(-1,delta(1,1,5,0));assertEquals(-1,delta(0,2,1,0));
        assertEquals(-1,delta(4,3,1,0));assertEquals(-1,delta(0,0,1,2));
    }
    @Test void partialPickupIsOwnedByActualRecipientsEvenAcrossSave(){
        var ref=gift(3);
        receipts.add(ground(ref,ITEM,drop));receipts.add(gain(ref,PICKUP,1,player));
        var resumed=BuildingDiscovery.restore(d.checkpoint());var next=resumed.rewards.receipts;
        assertEquals(ref,next.ground(drop).ref());assertEquals(2,next.remaining(ref));
        next.add(gain(ref,PICKUP,2,other));
        assertEquals(720,next.earned(player,0,3));assertEquals(1440,next.earned(other,0,3));
        assertEquals(0,next.earned(other,0,2));assertEquals(0,next.earned(other,1,3));
        assertNull(next.ground(drop));assertThrows(IllegalArgumentException.class,()->next.add(gain(ref,PICKUP,1,other)));
        var text=next.report().toString();
        for(var id:List.of(drop,player,other))assertFalse(text.contains(id.toString()));
        assertEquals(1,next.actor(player));assertEquals(2,next.actor(other));
    }
    @Test void starterAndAdvancementAwardsDoNotCrowdOutOtherSupplies(){
        var ref=line(d,BOOK,"patchouli:guide_book",1,100);
        receipts.add(gain(ref,FULL,0,player));receipts.add(ground(ref,"patchouli:guide_book",drop));
        receipts.add(gain(ref,PICKUP,1,other));
        var direct=line(d,"silentgear:starter_blueprints","silentgear:pickaxe_blueprint",1,140);
        receipts.add(gain(direct,STORE,1,player));
        assertEquals(0,receipts.earned(player,0,4));assertEquals(0,receipts.earned(other,0,4));
        assertEquals(0,receipts.remaining(direct));
        assertThrows(IllegalArgumentException.class,()->receipts.add(gain(direct,STORE,1,other)));
    }
    @Test void refuseCrossSourcePaymentsDuplicateEntitiesAndContradictions(){
        var a=gift(1);var b=gift(2);
        assertThrows(IllegalArgumentException.class,()->receipts.add(gain(a,PICKUP,1,player)));
        assertThrows(IllegalArgumentException.class,()->receipts.add(gain(a,STORE,1,player)));
        receipts.add(ground(a,ITEM,drop));
        assertThrows(IllegalArgumentException.class,()->receipts.add(ground(b,ITEM,drop)));
        assertThrows(IllegalArgumentException.class,()->receipts.add(ground(b,"minecraft:paper",UUID.randomUUID())));
        receipts.add(gain(a,REVIEW,0,null));
        assertNull(receipts.ground(drop));assertThrows(IllegalArgumentException.class,()->receipts.add(gain(a,PICKUP,1,player)));
        receipts.add(gain(b,REFUSED,0,null));assertThrows(IllegalArgumentException.class,()->receipts.add(ground(b,ITEM,UUID.randomUUID())));
        var invalid=line(d,"minecraft:chests/jungle_temple_dispenser","minecraft:arrow",2,18);
        assertThrows(IllegalArgumentException.class,()->receipts.add(ground(invalid,"minecraft:arrow",UUID.randomUUID())));
    }
    @Test void brushReceiptRequiresARealSpawnAndCannotAlsoCreditSelection(){
        String root="minecraft:archaeology/desert_pyramid",id="minecraft:diamond";
        var data=List.of(new Line(id,1,360,false));
        d.rewards.append(d,new Sample(root,Stage.SELECTED,data,0,1,UUID.randomUUID()));
        assertThrows(IllegalArgumentException.class,()->receipts.add(ground(new Ref(1,0),id,drop)));
        d.rewards.append(d,new Sample(root,Stage.SPAWNED,data,1,0,null));
        var ref=new Ref(2,0);receipts.add(ground(ref,id,drop));receipts.add(gain(ref,PICKUP,1,player));
        assertEquals(360,receipts.earned(player,0,2));
        var saved=d.checkpoint();saved.getCompound("SideRewards").getList("Receipts",10).getCompound(1).putInt("Amount",2);
        assertThrows(IllegalArgumentException.class,()->BuildingDiscovery.restore(saved));
    }
    @Test void timeAndReceiptWindowsCannotBeForged(){
        assertEquals(864,SharedRewardLimit.remaining(432,0));
        assertEquals(576,SharedRewardLimit.remaining(720,0));
        assertEquals(0,SharedRewardLimit.remaining(1296,0));
        assertEquals(0,SharedRewardLimit.remaining(Long.MAX_VALUE,200));
        assertThrows(IllegalArgumentException.class,()->new SharedRewardLimit(player,0,0,0,0,0,865,0));
        assertThrows(IllegalArgumentException.class,()->receipts.earned(player,0,1));
    }
}
