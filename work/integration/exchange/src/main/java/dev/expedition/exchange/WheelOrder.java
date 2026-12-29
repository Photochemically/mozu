package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.*;
import static dev.expedition.exchange.Catalog.*;

/** One optional supply listing. The second slot always pays the three alloys. */
final class WheelOrder {
    private WheelOrder(){}
    static final String SMALL="create:cogwheel", LARGE="create:large_cogwheel", ALLOY="create:andesite_alloy";
    static final Order LOT=new Order("machinist",3,3,new Bundle(ALLOY,3),new Bundle(SMALL,10),2,5);
    static final int FLOOR=2;

    static Catalog extend(Catalog current,JsonElement data){
        var extra=Catalog.read(data,null).orders();
        require(extra.equals(List.of(LOT)),"Unexpected wheel supply");
        require(current.orders().stream().anyMatch(o->o.job().equals(LOT.job()) &&
            o.input().item().equals(ForgePlan.MECHANISM) && o.result().item().equals("create:mechanical_arm")),
            "No resident machinist");
        for(var row:current.orders()){
            require(!Set.of(SMALL,LARGE).contains(row.result().item()) &&
                !Set.of(SMALL,LARGE).contains(row.input().item()) &&
                !(row.job().equals(LOT.job()) && row.input().item().equals(ALLOY)),"Duplicate wheel listing");
        }
        for(var row:current.demand()){
            // Slot A can be discounted. Only the undiscounted B count may bound the buyback.
            require(!Set.of(SMALL,LARGE).contains(row.support().item()) && !row.goods().item().equals(SMALL)
                && (!row.goods().item().equals(LARGE)
                    || row.goods().count()*FLOOR>LOT.result().count()*row.emeralds()),"Unsafe wheel buyback");
        }
        var all=new ArrayList<>(current.orders());
        all.add(LOT);
        all.sort(Comparator.comparingInt(Order::level));
        return new Catalog(List.copyOf(all),current.nodes(),current.demand());
    }

    // Recognize persisted stock as well. Disabling new listings must not uncap existing discounts.
    static boolean matches(String job,int level,String a,int base,String b,int units,String result,int output,
                           int max,int xp,float multiplier,boolean plain){
        return plain && LOT.matches(job,level) && CURRENCY.equals(a) && base==LOT.emeralds()
            && b.equals(ALLOY) && units==LOT.input().count() && result.equals(SMALL) && output==LOT.result().count()
            && max==LOT.uses() && xp==LOT.xp() && multiplier==0.05f;
    }
    static int discount(int special){return Math.max(special,FLOOR-LOT.emeralds());}
}
