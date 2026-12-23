package dev.expedition.bridge.domain;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Pinned v1 first-fill rules. Points use integer thirty-sixths, including nuggets and half-size caps. */
public final class BuildingBudget {
    private BuildingBudget() {}
    public static final int UNIT=36;
    public enum Group { GROWTH, APEX, ARTIFACT, GEAR, BULK, WORKSHOP, SECONDARY, OTHER, BLOCKED }
    private static final List<Group> RARE=List.of(Group.GROWTH,Group.APEX,Group.ARTIFACT,Group.GEAR);
    private static final List<String> AFFIX=List.of("common","uncommon","rare","epic","mythic","ancient");
    private static final JsonObject RULES=read();
    private static final JsonObject ITEMS=RULES.getAsJsonObject("items"), TABLES=RULES.getAsJsonObject("tables");
    private static JsonObject read() {
        try(var in=Objects.requireNonNull(BuildingBudget.class.getResourceAsStream("/b4/settlement-v1.json"))) {
            var obj=JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject();
            if(obj.get("version").getAsInt()!=1 || obj.get("scale").getAsInt()!=UNIT)
                throw new IllegalStateException("Unsupported building budget");
            return obj;
        } catch(IOException e){throw new UncheckedIOException(e);}
    }

    public record Usage(int units,int growth,int apex,int artifact,int gear,int loose,int potential,int books,int secondary) {
        public static final Usage ZERO=new Usage(0,0,0,0,0,0,0,0,0);
        public int[] fields(){return new int[]{units,growth,apex,artifact,gear,loose,potential,books,secondary};}
        public static Usage from(int[] a) {
            if(a.length!=9 || Arrays.stream(a).anyMatch(x->x<0 || x>720*UNIT))
                throw new IllegalArgumentException("Invalid stored usage");
            return new Usage(a[0],a[1],a[2],a[3],a[4],a[5],a[6],a[7],a[8]);
        }
        public Usage plus(Usage d) {return new Usage(units+d.units,growth+d.growth,apex+d.apex,artifact+d.artifact,
                gear+d.gear,loose+d.loose,potential+d.potential,books+d.books,secondary+d.secondary);}
        public Usage minus(Usage d) {return new Usage(units-d.units,growth-d.growth,apex-d.apex,artifact-d.artifact,
                gear-d.gear,loose-d.loose,potential-d.potential,books-d.books,secondary-d.secondary);}
        public boolean fits(Usage limit) {
            return units>=0 && units<=limit.units && growth>=0 && growth<=limit.growth && apex>=0 && apex<=limit.apex
                    && artifact>=0 && artifact<=limit.artifact && gear>=0 && gear<=limit.gear && loose>=0 && loose<=limit.loose
                    && potential>=loose && potential<=limit.potential && books>=0 && books<=limit.books
                    && secondary>=0 && secondary<=limit.secondary && secondary<=units;
        }
    }

    public record Offer(Group group,int price,int loose,int salvage,boolean book) {
        public static final Offer PASS=new Offer(Group.OTHER,0,0,0,false);
        public static final Offer BLOCK=new Offer(Group.BLOCKED,0,0,0,false);
        public Usage charge(int count) {
            if(count<0 || count>64)throw new IllegalArgumentException("Invalid count");
            int cost=price*count;
            return new Usage(cost,group==Group.GROWTH?count:0,group==Group.APEX?count:0,
                    group==Group.ARTIFACT?count:0,group==Group.GEAR?count:0,
                    loose*count,(loose+salvage)*count,book?count:0,group==Group.SECONDARY?cost:0);
        }
    }

    public static boolean managed(String item) {
        return ITEMS.has(item) || "minecraft:enchanted_book".equals(item);
    }

    public static boolean managed(String item,boolean extended) {
        return managed(item) || extended && (TierCatalog.item(item)!=null || TierCatalog.restricted(item));
    }
    public static boolean restricted(int tier,String item,boolean extended) {
        return extended && tier<3 && TierCatalog.restricted(item);
    }

    // The final stack has no reliable enchantment-request level. Price visible levels without editing its NBT.
    public static Offer quote(int tier,String item,int level,boolean treasure,String rarity) {
        return quote(tier,item,level,treasure,rarity,false);
    }
    public static Offer quote(int tier,String item,int level,boolean treasure,String rarity,boolean extended) {
        if(restricted(tier,item,extended))return Offer.BLOCK;
        boolean book="minecraft:enchanted_book".equals(item);
        var row=ITEMS.getAsJsonObject(book?"minecraft:book":item);
        if(extended && row==null)row=TierCatalog.item(item);
        if(row==null)return Offer.PASS;
        var group=Group.valueOf(row.get("group").getAsString().toUpperCase(Locale.ROOT));
        int premium=level<=0?0:switch(level){case 1->1;case 2->2;case 3->4;case 4->7;default->10;};
        if(treasure) {
            if(tier<3)return Offer.BLOCK;
            premium+=3;
        }
        if(rarity!=null) {
            String id=rarity.startsWith("apotheosis:")?rarity.substring("apotheosis:".length()):"";
            if(AFFIX.contains(id)) {
                var max=RULES.getAsJsonArray("maxConversion").get(tier-1);
                if(max.isJsonNull() || AFFIX.indexOf(id)>AFFIX.indexOf(max.getAsString()))return Offer.BLOCK;
                premium+=RULES.getAsJsonObject("affixPremium").get(id).getAsInt();
            } else if(!extended || !TierCatalog.restricted(item))return unknownAffix(group,tier);
        }
        if(group==Group.OTHER) {
            if(premium==0)return Offer.PASS;
            group=Group.BULK;
        }
        int cost=Math.max(row.get("cost").getAsInt(),row.get("wear").getAsInt()+UNIT*premium);
        int loose="minecraft:diamond".equals(item)?1:extended && "minecraft:diamond_block".equals(item)?9:0;
        return new Offer(group,cost,loose,row.get("salvage").getAsInt(),book);
    }

    private static Offer unknownAffix(Group group,int tier) {
        return tier<3 && (group==Group.GROWTH || group==Group.APEX)?Offer.BLOCK:Offer.PASS;
    }

    private static String key(Group g){return g.name().toLowerCase(Locale.ROOT);}
    private static JsonObject rates(String root) {
        return TABLES.has(root)?TABLES.getAsJsonObject(root):TierCatalog.table(root);
    }
    public static int weight(String table) {
        if(EngineerLoot.ROOT.equals(table))return 1;
        return rates(table).get("priority").getAsBoolean()?3:1;
    }

    // One reproducible opportunity per rare group. Use actual registered table counts, not layout averages.
    public static int gates(Collection<String> roots,int tier,long seed) {
        return gates(roots,tier,seed,false);
    }
    public static int gates(Collection<String> roots,int tier,long seed,boolean physicalApex) {
        return gates(roots,tier,seed,physicalApex?Set.of(Group.APEX):Set.of());
    }
    public static int gates(Collection<String> roots,int tier,long seed,Set<Group> physical) {
        var rng=new SplittableRandom(seed ^ 0x49c18af6137732dfL);
        int mask=0;
        for(Group g:RARE) {
            // A real deposit is a guaranteed candidate. Never divide its ceiling by a rare chest hit.
            double miss=physical.contains(g)?0:1;
            for(var root:roots)
                miss*=1-rates(root).getAsJsonObject("hit").get(key(g)).getAsDouble();
            double limit=RULES.getAsJsonObject("ceilings").getAsJsonArray(key(g)).get(tier-1).getAsDouble();
            double chance=miss==1?limit:Math.min(1,limit/(1-miss));
            if(rng.nextDouble()<chance)mask|=1<<g.ordinal();
        }
        return mask;
    }

    private static int pieces(Group group,int tier,int gates) {
        return (gates & (1<<group.ordinal()))==0?0:
                RULES.getAsJsonObject("pieces").getAsJsonArray(key(group)).get(tier-1).getAsInt();
    }
    public static Usage limits(String target,int tier,int gates) {
        return limits(GemBudget.units(target,tier),tier,gates);
    }
    public static Usage limits(int cap,int tier,int gates) {
        if(gates<0 || gates>15 || cap<=0 || cap>720*UNIT || tier<1 || tier>5)
            throw new IllegalArgumentException("Invalid building rolls");
        return new Usage(cap,pieces(Group.GROWTH,tier,gates),pieces(Group.APEX,tier,gates),
                pieces(Group.ARTIFACT,tier,gates),pieces(Group.GEAR,tier,gates),
                RULES.getAsJsonArray("looseDiamondUnits").get(tier-1).getAsInt(),
                RULES.getAsJsonArray("diamondWithSalvage").get(tier-1).getAsInt(),
                RULES.getAsJsonArray("bookLimit").get(tier-1).getAsInt(),cap*15/100);
    }

    public record Line(Offer offer,int count) {
        public Line {if(count<1 || count>64)throw new IllegalArgumentException("Invalid generated stack");}
    }
    public record Plan(int[] kept,Usage held,int nuggets,boolean consolation) {}
    private static int priority(Offer offer) {
        if(RARE.contains(offer.group))return offer.group.ordinal();
        if(offer.book)return 4;
        return 5;
    }

    /** No unopened table is rolled. Protect a proportional share for later boxes, with limited borrowing. */
    public static Plan plan(List<Line> lines,Usage limits,Usage paid,int gemPoints,int weight,int future) {
        return plan(lines,limits,paid,gemPoints,weight,future,null);
    }

    public static boolean metal(String target) {
        return "dungeons_arise:scorched_mines".equals(target) || "dungeons_arise:mechanical_nest".equals(target);
    }

    // Pilot only. In these two metal-rich maps a draw can consist entirely of forbidden equipment.
    // No new roll. A naturally empty source, any surviving stack or a replay never earns extra material.
    public static Plan plan(List<Line> lines,Usage limits,Usage paid,int gemPoints,int weight,int future,String target) {
        return plan(lines,limits,paid,gemPoints,weight,future,target,0);
    }

    // One draw per signed physical source, whether opened by hand or by automation.
    // This changes spending order only. Rare gates, material shares and total limits still apply.
    public static Plan plan(List<Line> lines,Usage limits,Usage paid,int gemPoints,int weight,int future,
                            String target,int ordinal) {
        boolean expedition=ordinal>0 && (KayraSite.target(target)||MiningSite.target(target)
                ||FoundrySite.target(target)||AviarySite.target(target)||SkySite.find(target)!=null);
        boolean metal=metal(target);
        int remaining=limits.units-paid.units-gemPoints*UNIT;
        if(remaining<0 || weight<1 || future<0 || !paid.fits(limits))
            throw new IllegalArgumentException("Invalid opening state");
        int[] kept=new int[lines.size()];
        int fair=(int)((long)remaining*weight/(future+weight));
        boolean covered=lines.stream().anyMatch(row->row.offer.group==Group.OTHER);
        int normal=covered?fair:Math.min(remaining,fair+fair/4);
        int rare=remaining-Math.min(future*UNIT,remaining/3);
        if(expedition && ordinal<=5){
            normal=Math.max(normal,Math.min(60*UNIT,remaining/8));
            rare=remaining;
        }
        int available=metal?remaining-Math.min(remaining/3,future*24):remaining;
        var order=new ArrayList<Integer>();
        for(int i=0;i<lines.size();i++) {
            var row=lines.get(i);
            if(row.offer.group==Group.OTHER)kept[i]=row.count;
            else if(row.offer.group!=Group.BLOCKED)order.add(i);
        }
        order.sort(Comparator.comparingInt((Integer i)->priority(lines.get(i).offer))
                .thenComparingInt(i->lines.get(i).offer.price));
        Usage held=Usage.ZERO;
        // Give one unit to each affordable line before growing a stack.
        boolean more;
        do {
            more=false;
            for(int i:order) {
                var line=lines.get(i);
                if(kept[i]>=line.count)continue;
                var o=line.offer;
                var next=held.plus(o.charge(1));
                int limit=RARE.contains(o.group)?Math.max(rare,normal):normal;
                // Only a box with no unmetered stack may borrow up to one diamond's price for its first item.
                if(!covered && held.units==0)limit=Math.max(limit,Math.min(rare,10*UNIT));
                if(next.units>Math.min(limit,available) || !paid.plus(next).fits(limits))continue;
                held=next;
                kept[i]++;
                if(kept[i]<line.count)more=true;
            }
        } while(more);
        int nuggets=0;
        if(metal && !covered && !lines.isEmpty() && held.equals(Usage.ZERO)) {
            var gold=quote(1,"minecraft:gold_nugget",0,false,null);
            nuggets=Math.min(3,available/gold.price);
            held=gold.charge(nuggets);
        }
        // No bonus for a naturally empty source, a replay, or a box that kept any loot.
        boolean token=expedition && remaining==0 && !covered && !lines.isEmpty()
                && Arrays.stream(kept).allMatch(n->n==0);
        return new Plan(kept,held,nuggets,token);
    }
}
