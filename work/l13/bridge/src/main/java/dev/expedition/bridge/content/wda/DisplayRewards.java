package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.BuildingBudget;
import dev.expedition.bridge.domain.BuildingBudget.*;
import dev.expedition.bridge.content.wda.MaterialReceipt.*;
import java.util.*;

/** Pinned display scope. The item is priced only in its actual slot, never by the stand's inventory size. */
final class DisplayRewards {
    private DisplayRewards() {}
    record Key(Origin origin,String item,String potion) {}
    record Quote(Offer offer,int minTier,String alternative,Usage alternativeCost) {}
    record Decision(Evidence source,String delivered,Usage cost,String reason) {
        boolean changed(){return !delivered.equals(source.item());}
    }
    record Allocation(List<Decision> rows,Usage debit) {
        static final Allocation NONE=new Allocation(List.of(),Usage.ZERO);
        Allocation {rows=List.copyOf(rows);}
    }

    private static final Map<Key,Quote> PRICES=new HashMap<>();
    private static final Set<Key> REVIEWED=new HashSet<>();
    static {
        // Keep the original entity, facing and pose. Low-value decor uses one pilot point when unpriced.
        frame("ancient_debris",3,"brown_concrete");
        frame("netherite_hoe",3,"wooden_hoe");
        frame("enchanted_golden_apple",3,"apple");
        frame("golden_apple",1,"apple");
        frame("ender_eye",2,"lime_dye");
        frame("gold_block",1,"yellow_concrete");
        frame("clock",1,"sunflower");
        frame("compass",1,"flint");
        frame("comparator",1,"polished_andesite_slab");
        frame("redstone_lamp",1,"brown_concrete");
        frame("iron_hoe",1,"wooden_hoe");
        frame("golden_axe",1,"wooden_axe");
        frame("golden_sword",1,"stone_sword");
        frame("iron_sword",1,"stone_sword");
        for(var id:List.of("stone_sword","bone","book"))frame(id,1,null);
        register(Origin.HEAD,"diamond_helmet",3,"leather_helmet");
        register(Origin.HEAD,"golden_helmet",1,"leather_helmet");
        for(var metal:List.of("golden","iron")) {
            register(Origin.LEGS,metal+"_leggings",1,"leather_leggings");
            register(Origin.FEET,metal+"_boots",1,"leather_boots");
        }
        register(Origin.HEAD,"leather_helmet",1,null);
        register(Origin.CHEST,"leather_chestplate",1,null);
        register(Origin.LEGS,"leather_leggings",1,null);
        register(Origin.FEET,"leather_boots",1,null);

        // Source-specific rates, in 36ths. Never promote a chest's OTHER entry or charge a placed hopper.
        reviewed(Origin.FRAME,"amethyst_cluster","",270,"purple_dye",9);
        reviewed(Origin.FRAME,"spyglass","",252,"glass_pane",36);
        reviewed(Origin.FRAME,"glowstone","",288,"yellow_dye",36);
        reviewed(Origin.FRAME,"hopper","",792,"flower_pot",36);
        reviewed(Origin.FRAME,"potion","minecraft:strong_healing",108,"glass_bottle",18);
        reviewed(Origin.FRAME,"potion","minecraft:strong_regeneration",144,"glass_bottle",18);
        // Leather would cost more than the original chainmail. Do not award an upgrade on rejection.
        reviewed(Origin.HEAD,"chainmail_helmet","",108,"air",0);
        reviewed(Origin.CHEST,"chainmail_chestplate","",180,"air",0);
        reviewed(Origin.LEGS,"chainmail_leggings","",144,"air",0);
        reviewed(Origin.FEET,"chainmail_boots","",108,"air",0);
        reviewed(Origin.HEAD,"turtle_helmet","",216,"leather_helmet",180);
    }
    private static void reviewed(Origin slot,String name,String potion,int units,String alt,int fallback) {
        var key=new Key(slot,"minecraft:"+name,potion);
        var offer=new Offer(Group.BULK,units,0,0,false);
        var cost=new Offer(Group.BULK,fallback,0,0,false).charge(1);
        if(fallback<0 || fallback>=units || (fallback==0)!=alt.equals("air") || !REVIEWED.add(key)
                || PRICES.putIfAbsent(key,new Quote(offer,1,"minecraft:"+alt,cost))!=null)
            throw new IllegalStateException("Invalid reviewed display "+key);
    }
    private static void frame(String id,int minTier,String alternative){register(Origin.FRAME,id,minTier,alternative);}
    private static void register(Origin origin,String id,int minTier,String alternative) {
        var item="minecraft:"+id;
        var offer=BuildingBudget.quote(5,item,0,false,null,true);
        if(offer.price()<=0)throw new IllegalStateException("Missing display price "+item);
        var replacement=alternative==null?"minecraft:air":"minecraft:"+alternative;
        var cost=BuildingBudget.quote(5,replacement,0,false,null,true).charge(1);
        if(alternative!=null && cost.equals(Usage.ZERO))cost=new Offer(Group.BULK,BuildingBudget.UNIT,0,0,false).charge(1);
        if(cost.units()>offer.price() || cost.apex()>0 || cost.potential()>0 || cost.gear()>0 || cost.artifact()>0)
            throw new IllegalStateException("Invalid display alternative "+replacement);
        if(PRICES.putIfAbsent(new Key(origin,item,""),new Quote(offer,minTier,replacement,cost))!=null)
            throw new IllegalStateException("Repeated display price "+item);
    }
    static boolean tracks(Origin origin,String id,String potion){return PRICES.containsKey(new Key(origin,id,potion));}
    private static Key key(Evidence e){return new Key(e.origin(),e.item(),e.potion());}
    static boolean reviewed(Evidence e){return REVIEWED.contains(key(e));}
    static Quote price(Evidence e){return Objects.requireNonNull(PRICES.get(key(e)));}
    static EnumSet<Group> groups(List<Evidence> observations) {
        var groups=EnumSet.noneOf(Group.class);
        for(var e:observations)if(e.origin()!=Origin.HOPPER)groups.add(price(e).offer.group());
        return groups;
    }
    private static int priority(Evidence e) {
        return switch(price(e).offer.group()) {
            case APEX -> 0;
            case ARTIFACT,GEAR,GROWTH -> 1;
            default -> 2;
        };
    }
    // UUIDs are instance identities, never tie breakers. Stable order resolves coincident slots.
    private static final Comparator<Evidence> ORDER=Comparator.comparingInt((Evidence e)->reviewed(e)?1:0)
            .thenComparingInt(DisplayRewards::priority)
            .thenComparingInt(e->price(e).offer.price()).thenComparingInt(e->e.pos().x())
            .thenComparingInt(e->e.pos().z()).thenComparingInt(e->e.pos().y())
            .thenComparing(Evidence::origin).thenComparing(Evidence::item).thenComparing(Evidence::potion);

    static Allocation plan(List<Evidence> observations,int tier,Usage limits,int ceiling) {
        if(tier<1 || tier>5 || ceiling<0 || ceiling>limits.units())throw new IllegalArgumentException("Invalid display budget");
        var rows=new ArrayList<Decision>();
        Usage paid=Usage.ZERO;
        var ordered=observations.stream().filter(e->e.origin()!=Origin.HOPPER).sorted(ORDER).toList();
        // First replay the original slots exactly. Reserving a new substitute against that pass
        // can displace an older premium even when the new reward ultimately won't fit.
        int baseFallback=0, extraFallback=0;
        for(var e:ordered) {
            int points=price(e).alternativeCost.units();
            if(reviewed(e))extraFallback+=points;
            else baseFallback+=points;
        }
        for(var e:ordered) {
            if(e.count()!=1)throw new IllegalArgumentException("Unexpected display stack");
            var q=price(e);
            boolean extra=reviewed(e);
            if(extra)extraFallback-=q.alternativeCost.units();
            else baseFallback-=q.alternativeCost.units();
            int fallback=extra?extraFallback:baseFallback;
            var cost=q.offer.charge(1);
            var next=paid.plus(cost);
            String reason;
            if(tier<q.minTier || BuildingBudget.restricted(tier,e.item(),true))reason="tier";
            else if(!next.fits(limits))reason="limit";
            else if(next.units()+fallback>ceiling)reason="budget";
            else {
                rows.add(new Decision(e,e.item(),cost,"keep"));
                paid=next;
                continue;
            }
            var reduced=paid.plus(q.alternativeCost);
            if(reduced.units()<=ceiling && reduced.fits(limits) && q.alternativeCost.units()>0) {
                rows.add(new Decision(e,q.alternative,q.alternativeCost,reason));
                paid=reduced;
            } else rows.add(new Decision(e,"minecraft:air",Usage.ZERO,reason));
        }
        return new Allocation(rows,paid);
    }
}
