package dev.expedition.bridge.domain;

import com.google.gson.JsonObject;
import java.util.*;

/** B4 v1. Whole points, only standalone gems appended by Apotheosis. */
public final class GemBudget {
    private GemBudget() {}
    private static final Map<String,Set<String>> ROOTS=Map.of(
            "shiraz_palace",Set.of("elite","gardens","library","normal","rooms","supply","towers","treasure"),
            "bandit_towers",Set.of("barrels","normal","rooms","supply","treasure","gardens"));
    private static final List<String> RARITY=List.of("common","uncommon","rare","epic","mythic","ancient");
    private static final List<Integer> PRICE=List.of(4,6,10,16,24,40);
    private static final List<Integer> MAIN=List.of(30,55,90,150,240);
    private static final Set<String> CORE=Set.of("ballast","brawlers","breach","combatant","guardian","lightning",
            "lunar","samurai","slipstream","solar","splendor","tyrannical","warlord");

    public static boolean supports(String target) {
        return "dungeons_arise:shiraz_palace".equals(target) || "dungeons_arise:bandit_towers".equals(target);
    }

    public static boolean eligible(String target,String table) {
        if(!supports(target) || table==null)return false;
        String key=target.substring("dungeons_arise:".length());
        String prefix="dungeons_arise:chests/"+key+"/"+key+"_";
        return table.startsWith(prefix) && ROOTS.get(key).contains(table.substring(prefix.length()));
    }

    public static int price(String gem,String rarity) {
        if(gem==null || !gem.startsWith("apotheosis:core/") || !CORE.contains(gem.substring("apotheosis:core/".length()))
                || rarity==null || !rarity.startsWith("apotheosis:"))return 0;
        int ordinal=RARITY.indexOf(rarity.substring("apotheosis:".length()));
        return ordinal<0?0:PRICE.get(ordinal);
    }

    public static int units(String target,int tier) {
        if(!supports(target) || tier<1 || tier>5)throw new IllegalArgumentException("Invalid budget scope");
        return MAIN.get(tier-1)*(target.endsWith(":shiraz_palace")?6:3)*18;
    }

    public record Rules(int percent,boolean settlement) {
        public Rules(int percent){this(percent,false);}
        public Rules {
            if(percent<10 || percent>25)throw new IllegalArgumentException("Invalid gem share");
        }
        public int cap(String target,int tier) {
            return units(target,tier)*percent/3600;
        }
    }

    public static Rules read(JsonObject obj) {
        if(!obj.keySet().equals(Set.of("schema","share_percent")))throw new IllegalArgumentException("Invalid gem budget");
        TechSupplies.number(obj.get("schema"),1,1);
        return new Rules(TechSupplies.number(obj.get("share_percent"),10,25));
    }

    public enum Decision { NONE, UNVERIFIED, OVER_TIER, OVER_BUDGET, HOLD, REPLAY }

    public static Decision decide(int tier,int remaining,int price) {
        if(price==0)return Decision.NONE;
        int rank=PRICE.indexOf(price);
        if(rank<0 || tier<1 || tier>5)return Decision.UNVERIFIED;
        if(rank>=tier)return Decision.OVER_TIER;
        return price>remaining?Decision.OVER_BUDGET:Decision.HOLD;
    }
}
