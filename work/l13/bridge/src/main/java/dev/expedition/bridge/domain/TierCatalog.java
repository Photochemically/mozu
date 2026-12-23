package dev.expedition.bridge.domain;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Only additional v3 scopes. Prior two-building receipts always use their original prices and caps. */
public final class TierCatalog {
    private TierCatalog() {}
    private static final JsonObject DATA=read();
    private static final JsonObject TARGETS=DATA.getAsJsonObject("targets");
    private static final JsonObject TABLES=DATA.getAsJsonObject("tables");
    private static final JsonObject ITEMS=DATA.getAsJsonObject("items");
    private static final Set<String> RESTRICTED=new HashSet<>();

    static {
        DATA.getAsJsonArray("restricted").forEach(id->RESTRICTED.add(id.getAsString()));
        var seen=new HashSet<String>();
        for(String target:TARGETS.keySet()) {
            if(GemBudget.supports(target))throw new IllegalStateException("Overlapping scope "+target);
            for(var root:TARGETS.getAsJsonObject(target).getAsJsonArray("roots"))
                if(!seen.add(root.getAsString()))throw new IllegalStateException("Duplicate root "+root);
        }
        if(!seen.equals(TABLES.keySet()))throw new IllegalStateException("Missing budget roots");
    }
    private static JsonObject read() {
        try(var stream=Objects.requireNonNull(TierCatalog.class.getResourceAsStream("/b4/tiers-v1.json"))) {
            var data=JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject();
            if(data.get("version").getAsInt()!=1 || data.get("scale").getAsInt()!=BuildingBudget.UNIT)
                throw new IllegalStateException("Unsupported tier catalog");
            return data;
        } catch(IOException e){throw new UncheckedIOException(e);}
    }
    public static boolean supports(String target) {return target!=null && (TARGETS.has(target) || ExternalLoot.supports(target));}
    public static boolean recognizes(String root){return root!=null && (TABLES.has(root) || ExternalLoot.table(root)!=null);}
    public static boolean eligible(String target,String root) {
        if(ExternalLoot.supports(target))return ExternalLoot.eligible(target,root);
        return supports(target) && recognizes(root)
                && TARGETS.getAsJsonObject(target).getAsJsonArray("roots").contains(new JsonPrimitive(root));
    }
    static JsonObject table(String root){return TABLES.has(root)?TABLES.getAsJsonObject(root):ExternalLoot.table(root);}
    static JsonObject item(String id){return ITEMS.getAsJsonObject(id);}
    static boolean restricted(String id){return RESTRICTED.contains(id);}

    /** Candidate maps without an encounter size use signed chest/barrel halves, never template counts. */
    public static int units(String target,int tier,int sites) {
        if(!supports(target) || tier<1 || tier>5 || sites<1)throw new IllegalArgumentException("Invalid tier scope");
        if(KayraSite.target(target))return DATA.getAsJsonObject("capacities").getAsJsonArray("X")
                .get(tier-1).getAsInt()+KayraSite.allowance36(tier);
        var ship=SkySite.find(target);
        if(ship!=null)return DATA.getAsJsonObject("capacities").getAsJsonArray(ship==SkySite.CHALLENGER?"X":"L")
                .get(tier-1).getAsInt()+ship.allowance36(tier);
        if(ExternalLoot.supports(target))return DATA.getAsJsonObject("capacities")
                .getAsJsonArray(AviarySite.target(target)||MiningSite.target(target)||FoundrySite.target(target)?"X":DarkSite.target(target)||ExternalLoot.caravan(target)||FleetSite.find(target)!=null?"M":"S").get(tier-1).getAsInt();
        var size=TARGETS.getAsJsonObject(target).get("size");
        String band=size.isJsonNull()?(sites<=6?"S":sites<=16?"M":sites<=40?"L":"X"):size.getAsString();
        return DATA.getAsJsonObject("capacities").getAsJsonArray(band).get(tier-1).getAsInt();
    }

    public static int bonus(TechSupplies.Award award,int tier) {
        if(!TechSupplies.accepts(award.item(),award.count(),tier))throw new IllegalArgumentException("Invalid award");
        return DATA.getAsJsonObject("bonuses").get(award.item()).getAsInt()*award.count();
    }
}
