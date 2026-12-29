package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.FactoryPlan.*;

/** Only the ordinary two-input offers with known identities. Quotes do not open a menu. */
final class FactorySupply {
    private FactorySupply(){}
    private record Listing(String key,String title,Catalog.Order expected){}
    private static final List<Listing> GOODS=List.of(
        new Listing(plate("iron"),"二级结构工程师",new Catalog.Order("engineer",2,1,
            new Catalog.Bundle(IRON_BITS,18),new Catalog.Bundle(sheet("iron"),2),4,5)),
        new Listing(plate("brass"),"四级军火商",new Catalog.Order("gunsmith",4,2,
            new Catalog.Bundle(C+"brass_nugget",36),new Catalog.Bundle(sheet("brass"),4),2,10)),
        new Listing(WirePlan.wire("electrum"),"二级电工",new Catalog.Order("electrician",2,1,
            new Catalog.Bundle(IE+"nugget_electrum",9),new Catalog.Bundle(WirePlan.wire("electrum"),2),4,5)),
        new Listing(POLISHED,"一级电工",new Catalog.Order("electrician",1,2,
            new Catalog.Bundle(V+"quartz",2),new Catalog.Bundle(POLISHED,2),5,3))
    );
    static int combinedFee(int wheels,int plates){
        if(wheels<0 || plates<0)throw new IllegalArgumentException("fee");
        return Math.addExact(wheels,plates);
    }
    static Map<String,Supply> active(List<Catalog.Order> orders,Routes routes){
        var offers=new LinkedHashMap<String,Supply>();
        for(var listing:GOODS){
            var o=listing.expected();
            if(!orders.contains(o) || listing.key().startsWith("#") && !routes.accepts(listing.key(),o.result().item()))continue;
            var tag=WirePlan.asTag(listing.key());
            if(tag!=null && !routes.accepts("#"+tag,o.result().item()))continue;
            var rule=new Rule(o.result().count(),List.of(new Input(o.input().item(),o.input().count()),
                new Input(Catalog.CURRENCY,o.emeralds())),List.of(new Method(listing.title()+"代工")));
            offers.put(listing.key(),new Supply(rule,o.uses()));
        }
        return Map.copyOf(offers);
    }
}
