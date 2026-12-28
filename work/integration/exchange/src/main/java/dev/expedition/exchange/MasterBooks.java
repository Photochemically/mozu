package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.*;
import static dev.expedition.exchange.Catalog.*;

/** Each workshop sells a book so that the owner keeps the original gear throughout the trade. */
final class MasterBooks {
    private MasterBooks() {}
    static final String BOOK="minecraft:enchanted_book";
    private record Specialty(String input,int amount,String effect,int rank) {}
    private static final Map<String,Specialty> SPECIALTIES=Map.of(
        "engineer",new Specialty("create:brass_hand",1,"silk_touch",1),
        "machinist",new Specialty("immersiveengineering:component_steel",2,"efficiency",4),
        "electrician",new Specialty("immersiveengineering:component_electronic",2,"respiration",3),
        "outfitter",new Specialty("dimdoors:stable_fabric",3,"feather_falling",4),
        "gunsmith",new Specialty("create:sturdy_sheet",2,"blast_protection",4));

    static Catalog extend(Catalog base,JsonElement data) {
        var orders=new ArrayList<>(base.orders());
        var jobs=new HashSet<String>();
        for(var element:entries(data,"books")) {
            var row=element.getAsJsonObject();
            fields(row,"job","emeralds","input","enchantment","rank");
            String job=row.get("job").getAsString();
            var spec=SPECIALTIES.get(job);
            require(spec!=null && jobs.add(job),"Duplicate or unknown specialty");
            var mark=new Tempering.Mark(row.get("enchantment").getAsString(),integer(row,"rank",4));
            var input=Bundle.read(row.getAsJsonObject("input"));
            int price=integer(row,"emeralds",32);
            require(price>=12 && new Bundle(spec.input,spec.amount).equals(input) &&
                    new Tempering.Mark("minecraft:"+spec.effect,spec.rank).equals(mark),"Invalid book");
            require(base.orders().stream().anyMatch(o->o.level()==5 && o.job().equals(job) && o.mark()==null),
                    "Missing base profession");
            require(base.orders().stream().noneMatch(o->o.job().equals(job) &&
                    (o.input().item().equals(input.item()) || o.result().item().equals(BOOK))),"Ambiguous book");
            require(base.demand().stream().noneMatch(d->BOOK.equals(d.goods().item()) || BOOK.equals(d.support().item())),
                    "Direct book buyback");
            orders.add(new Order(job,5,price,input,new Bundle(BOOK,1),1,10,mark));
        }
        require(jobs.equals(JOBS),"Incomplete master books");
        return new Catalog(List.copyOf(orders),base.nodes(),base.demand());
    }

    // The book must raise the level. An identical rank combines only below the current cap.
    static boolean improves(int stored,int active,int book,int max) {
        return stored>=0 && stored==active && book>=1 && book<=max && active<max && active<=book;
    }

    static int discount(int price,int special) {
        return Math.max(-price/4,special);
    }
}
