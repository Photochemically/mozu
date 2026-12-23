package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BuildingBudget.*;
import net.minecraft.nbt.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** One immutable-template debit per verified memorial. Career crates remain unopened signed sites. */
final class FieldStock {
    record Rate(int terrain,Usage usage){}
    private static final Map<String,Rate> RATES=read();
    private static Map<String,Rate> read(){
        var rates=new TreeMap<String,Rate>();
        try(var reader=new BufferedReader(new InputStreamReader(Objects.requireNonNull(
                FieldStock.class.getResourceAsStream("/b4/field-stock-v1.tsv")),StandardCharsets.UTF_8))){
            for(String line;(line=reader.readLine())!=null;){
                String[] v=line.split("\t",-1);
                if(v.length!=11 || !FieldTemplates.ALL.containsKey(v[0]) || FieldTemplates.ALL.get(v[0]).house())
                    throw new IOException("Invalid memorial rate");
                var usage=Usage.from(Arrays.stream(v,2,11).mapToInt(Integer::parseInt).toArray());
                int terrain=Integer.parseInt(v[1]);
                if(terrain<36 || terrain>=usage.units() || !usage.fits(usage)
                        || rates.putIfAbsent(v[0],new Rate(terrain,usage))!=null)throw new IOException("Invalid memorial debit");
            }
            if(rates.size()!=19)throw new IOException("Missing memorials");
        }catch(IOException e){throw new UncheckedIOException(e);}
        return Map.copyOf(rates);
    }

    static Offer career(String id,Offer original){
        int price=EngineerLoot.price(EngineerLoot.ROOT,id);
        if(price<=0 || original==Offer.BLOCK)return original;
        if(original==Offer.PASS)return new Offer(Group.BULK,price,0,0,false);
        return new Offer(original.group(),Math.max(price,original.price()),original.loose(),original.salvage(),original.book());
    }

    private final int tier;
    private final String house;
    private final long seed;
    private final Set<String> eligible=new HashSet<>();
    private final List<String> graves=new ArrayList<>();
    private int credits,terrain;
    private Usage paid=Usage.ZERO;
    FieldStock(String target,int tier,String house,long seed){
        this.tier=tier;this.house=house;this.seed=seed;
        if(!house.isEmpty() && (tier!=1 || !FieldEdition.CHERRY.contains(target)
                || FieldEdition.JOBS.stream().noneMatch(job->FieldTemplates.house(job,seed).id().equals(house))))
            throw new IllegalArgumentException("Invalid career house");
        // A fixed allowance for one station (including multi-block halves) and both crate shells.
        // It is not a second inventory charge or a payment for villager trades.
        paid=new Usage(house36(),0,0,0,0,0,0,0,0);
        for(var site:FieldTemplates.graves(tier,true))eligible.add(site.name());
    }
    boolean matches(PortalRecord portal){
        var choice=portal.selection();
        return seed==portal.seed() && choice!=null && !choice.field().isEmpty()
                && house.equals(choice.hasHouse()?FieldTemplates.house(choice.field(),seed).id():"");
    }
    int crates(){return house.isEmpty()?0:2;}
    int house36(){return house.isEmpty()?0:3*BuildingBudget.UNIT;}
    Usage debit(){return paid;}
    boolean empty(){return house.isEmpty()&&graves.isEmpty();}
    private boolean accepts(String id){
        return eligible.contains(id)&&graves.size()<3&&!graves.contains(id)
                &&credits+FieldTemplates.ALL.get(id).credits()<=GrassSurvey.allowance(tier);
    }
    private static final String PAIR="grave_tem_187";
    // Two separately slotted scraps are one indivisible V-only lot. Reserve one additional
    // growth slot as well as the sole apex slot and the artifact, without discounting any units.
    private Usage charge(String id){
        var raw=RATES.get(id).usage();
        if(!PAIR.equals(id))return raw;
        if(tier!=5 || raw.apex()!=2 || raw.growth()!=0 || raw.artifact()!=1 || raw.units()!=10641)
            throw new IllegalArgumentException("Unrecognized paired memorial");
        return new Usage(raw.units(),1,1,raw.artifact(),raw.gear(),raw.loose(),raw.potential(),raw.books(),raw.secondary());
    }
    private boolean special(){
        return graves.contains(PAIR)||graves.stream().anyMatch(FieldTemplates.COMPANIONS::contains);
    }
    boolean permits(String id,Usage existing,int reserved,Usage limit){
        return accepts(id)&&fits(paid.plus(charge(id)),existing,reserved,limit);
    }
    private boolean fits(Usage value,Usage existing,int reserved,Usage limit){
        // Protect at least a quarter of the unallocated budget for unopened main/IE sites.
        int free=limit.units()-existing.units()-reserved-house36();
        return (value.units()-house36())*4<=free*3 && existing.plus(value).fits(limit)
                && value.fits(BuildingBudget.limits(limit.units(),tier,BuildingBudget.gates(List.of(),tier,seed)));
    }
    void record(String id){
        if(!accepts(id))throw new IllegalArgumentException("Unexpected field plot");
        graves.add(id);
        credits+=FieldTemplates.ALL.get(id).credits();
        var rate=RATES.get(id);
        paid=paid.plus(charge(id));
        terrain+=rate.terrain();
    }
    void validate(int count,Usage existing,int reserved,Usage limit){
        if(count!=crates() || !fits(paid,existing,reserved,limit))
            throw new IllegalArgumentException("Invalid field settlement");
    }
    CompoundTag save(){
        var n=new CompoundTag();
        n.putString("House",house);
        n.putLong("Seed",seed);
        n.putIntArray("Paid",paid.fields());
        if(special())n.putInt("WholePlot",1);
        var list=new ListTag();
        for(String id:graves)list.add(StringTag.valueOf(id));
        n.put("Graves",list);
        return n;
    }
    static FieldStock load(String target,int tier,CompoundTag n){
        if(!n.contains("House",Tag.TAG_STRING)||!n.contains("Seed",Tag.TAG_LONG)
                || !(n.get("Graves") instanceof ListTag list)||list.size()>3
                || !list.isEmpty()&&list.getElementType()!=Tag.TAG_STRING)
            throw new IllegalArgumentException("Invalid field record");
        var stock=new FieldStock(target,tier,n.getString("House"),n.getLong("Seed"));
        for(int i=0;i<list.size();i++)stock.record(list.getString(i));
        if(stock.special()? !n.contains("WholePlot",Tag.TAG_INT)||n.getInt("WholePlot")!=1 : n.contains("WholePlot"))
            throw new IllegalArgumentException("Wrong whole plot policy");
        if(!Arrays.equals(n.getIntArray("Paid"),stock.paid.fields()))throw new IllegalArgumentException("Wrong field debit");
        return stock;
    }
    JsonObject snapshot(int opened,int charged){
        var out=new JsonObject();
        out.addProperty("house",house);out.addProperty("crates",crates());
        out.addProperty("opened",opened);out.addProperty("crate36",charged);
        out.addProperty("house36",house36());
        out.addProperty("credits",credits);out.addProperty("fixed36",paid.units()-terrain-house36());
        out.addProperty("terrain36",terrain);out.addProperty("total36",paid.units()+charged);
        if(special())out.addProperty("wholePlot",1);
        if(graves.contains(PAIR)){
            out.addProperty("scrapPieces",2);
            out.addProperty("pairApex",1);
            out.addProperty("pairGrowth",1);
        }
        var ids=new JsonArray();
        graves.forEach(ids::add);
        out.add("graves",ids);
        return out;
    }
}
