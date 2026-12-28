package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import static dev.expedition.exchange.Catalog.*;
import static dev.expedition.exchange.Weaves.Quality;

/** Master stock uses vanilla cost B, which retains its required grade and count through discounts. */
final class GradedMarket {
    static final String KEY="SGear_Grade";
    private GradedMarket() {}
    private record Spec(String material,int quantity,int cap) {}
    private static final Map<String,Spec> BUYERS=Map.of(
        "engineer",new Spec("silentgear:crimson_steel_dust",1,9),
        "machinist",new Spec("silentgear:tyrian_steel_dust",1,13),
        "electrician",new Spec("silentgear:azure_electrum_dust",1,10),
        "outfitter",new Spec("create:sturdy_sheet",2,8),
        "gunsmith",new Spec("silentgear:blaze_gold_ingot",2,8));
    private static final List<Quality> GRADES=List.of(Quality.C,Quality.A,Quality.S);
    static Catalog extend(Catalog current,JsonElement root) {
        var rows=new ArrayList<>(current.demand());
        var seen=new HashSet<String>();
        for(var data:entries(root,"materials")) {
            var json=data.getAsJsonObject();
            fields(json,"job","material","quantity","C","A","S");
            var job=json.get("job").getAsString();
            var spec=BUYERS.get(job);
            require(spec!=null && seen.add(job) && spec.material.equals(json.get("material").getAsString())
                && integer(json,"quantity",64)==spec.quantity,"Unexpected master material");
            var extra=new Bundle("minecraft:paper",4);
            require(current.orders().stream().noneMatch(o->o.result().item().equals(spec.material) ||
                o.result().item().equals(extra.item())),"Cannot buy back master supplies");
            require(current.demand().stream().noneMatch(d->d.job().equals(job) &&
                d.present(extra.item(),spec.material,CURRENCY)),"Overlapping material request");
            int last=0;
            for(var grade:GRADES) {
                int price=integer(json,grade.name(),spec.cap);
                require(price>last,"Material prices must rise with grade");
                rows.add(new Demand(job,5,extra,new Bundle(spec.material,spec.quantity,grade),price,1,10));
                last=price;
            }
        }
        return new Catalog(current.orders(),current.nodes(),List.copyOf(rows));
    }
    static Quality quality(CompoundTag tag) {
        if(tag==null || tag.isEmpty())return Quality.NONE;
        if(tag.size()!=1 || !tag.contains(KEY,8))return null;
        String code=tag.getString(KEY);
        for(var q:Quality.values())if(q!=Quality.NONE && code.equals(q.name()))return q;
        return null;
    }
    static boolean present(Demand d,String first,Quality a,String second,Quality b,String output) {
        if(!d.present(first,second,output))return false;
        if(d.goods().grade()==Quality.NONE)return true;
        return d.goods().grade()==(first.equals(d.goods().item())?a:b);
    }
    static boolean present(Demand d,MerchantOffer offer) {
        var a=offer.getBaseCostA();
        var b=offer.getCostB();
        return present(d,CareerOrders.id(a),quality(a.getTag()),CareerOrders.id(b),quality(b.getTag()),
            CareerOrders.id(offer.getResult()));
    }
    static Bundle receipt(ItemStack item) {
        var q=quality(item.getTag());
        return new Bundle(CareerOrders.id(item),item.getCount(),q==null?Quality.NONE:q);
    }
    // Ask the native material registry on the explicit check, never on a tick.
    static boolean recognized(Bundle bundle) {
        if(bundle.grade()==Quality.NONE)return true;
        if(!net.minecraftforge.fml.ModList.get().isLoaded("silentgear"))return false;
        try { return Native.recognized(bundle); }
        catch(RuntimeException | LinkageError unavailable) { return false; }
    }
    private static class Native {
        static boolean recognized(Bundle bundle) {
            var sample=Exchange.stack(bundle.withCount(1));
            if(sample.isEmpty())return false;
            var material=net.silentchaos512.gear.gear.material.MaterialInstance.from(sample);
            return material!=null && bundle.grade().name().equals(material.getGrade().name());
        }
    }
    static Optional<Demand> buyer(Catalog catalog,String material,Quality grade) {
        return catalog.demand().stream().filter(d->d.goods().grade()!=Quality.NONE &&
            d.goods().item().equals(material) && d.goods().grade()==grade).findFirst();
    }
}
