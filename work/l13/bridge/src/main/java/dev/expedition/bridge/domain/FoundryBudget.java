package dev.expedition.bridge.domain;

import java.util.*;
import dev.expedition.bridge.domain.ExteriorStructure.*;

/** Only the signed six tables in one natural foundry. No changes to the shared bastion sub-tables. */
public final class FoundryBudget {
    private FoundryBudget(){}
    public static final String FAMILY="foundry", START="dungeons_arise:foundry",
            ROOT="dungeons_arise:chests/foundry/foundry_";
    public static final int CAP=480*36;
    private static final Map<String,Integer> LIMITS=Map.of(
            "treasure",160,"normal",90,"chains",60,"lava_pit",72,
            "passage_normal",68,"passage_exterior",50);
    public static int limit(String table) {
        return table!=null&&table.startsWith(ROOT)?36*LIMITS.getOrDefault(table.substring(ROOT.length()),0):0;
    }
    private static final class Prices {
        static final Map<String,Integer> ALL=load();
        private static Map<String,Integer> load(){
            var rows=new HashMap<String,Integer>();
            try(var reader=new java.io.InputStreamReader(Objects.requireNonNull(FoundryBudget.class
                    .getResourceAsStream("/b4/foundry-prices-v1.json")),java.nio.charset.StandardCharsets.UTF_8)){
                com.google.gson.JsonParser.parseReader(reader).getAsJsonObject().entrySet().forEach(e->{
                    int price=e.getValue().getAsInt();
                    if(price<1||price>720*36)throw new IllegalArgumentException("Invalid foundry cost");
                    rows.put(e.getKey(),price);
                });
            }catch(java.io.IOException e){throw new java.io.UncheckedIOException(e);}
            if(rows.size()!=118)throw new IllegalStateException("Incomplete foundry prices");
            rows.put("minecraft:netherite_block",9*rows.get("minecraft:netherite_ingot"));
            return Map.copyOf(rows);
        }
    }
    public static int floor(String id){return Prices.ALL.getOrDefault(id,0);}
    public record Quota(int fragments,int diamonds){}
    /** Count original pieces, never the live blocks a player may already have mined. */
    public record Stock(int debris,int goldBlocks,int goldOre) {
        public static final Stock EMPTY=new Stock(0,0,0);
        public Stock {
            if(debris<0||goldBlocks<0||goldOre<0||debris>6*16384||goldBlocks>2*16384||goldOre>4*16384)
                throw new IllegalArgumentException("Invalid foundry material count");
        }
        public int units(){return debris*floor("minecraft:ancient_debris")+goldBlocks*floor("minecraft:gold_block")
                +goldOre*floor("minecraft:gold_ore");}
        public int[] pack(){return new int[]{debris,goldBlocks,goldOre};}
        public static Stock unpack(int[] data){
            if(data.length!=3)throw new IllegalArgumentException("Missing foundry materials");
            return new Stock(data[0],data[1],data[2]);
        }
    }
    public record Chest(UUID ticket,String table,long seed){}
    // The ticket survives movement. Never redistribute the unused part after a disconnect or empty roll.
    public static Map<UUID,Quota> shares(List<Chest> sites,Stock stock){
        var order=new ArrayList<>(sites);
        order.sort(Comparator.<Chest>comparingInt(c->limit(c.table)).reversed()
                .thenComparingLong(Chest::seed).thenComparing(Chest::ticket));
        var quotas=new HashMap<UUID,Quota>();
        int remaining=9,fragments=Math.max(0,4-stock.debris());
        for(var c:order){
            if(limit(c.table)==0)throw new IllegalArgumentException("Unknown foundry table");
            String kind=c.table.substring(ROOT.length());
            boolean scrap=Set.of("treasure","normal","chains","lava_pit","passage_normal").contains(kind);
            int grant=Math.min(fragments,kind.equals("treasure")?4:scrap?1:0);
            int stones=Math.min(remaining,kind.equals("treasure")?6:kind.equals("normal")?3:scrap?2:0);
            fragments-=grant;remaining-=stones;
            if(quotas.putIfAbsent(c.ticket,new Quota(grant,stones))!=null)
                throw new IllegalArgumentException("Duplicate foundry ticket");
        }
        return Map.copyOf(quotas);
    }
    // Native rows get first claim, so a bonus cannot displace a real find. Use exact item units.
    public static int[] maxima(Quota quota,List<Row> rows){
        int[] maxima=new int[rows.size()];
        var balance=new Balance(quota);
        for(boolean extra:new boolean[]{false,true})for(int i=0;i<rows.size();i++){
            var row=rows.get(i);
            if((row.source()==Source.EXTRA||row.source()==Source.GEM)!=extra)continue;
            maxima[i]=balance.take(row.id(),row.count());
        }
        return maxima;
    }
    /** Per opening, never reused after the signed site is consumed. */
    public static final class Balance {
        private int fragments,diamonds;
        public Balance(Quota q){fragments=q.fragments;diamonds=q.diamonds;}
        public int take(String id,int count){
            if(count<1)throw new IllegalArgumentException("Invalid stack count");
            int metal=switch(id){
                case "minecraft:netherite_block" -> 36;
                case "minecraft:netherite_ingot" -> 4;
                case "minecraft:ancient_debris","minecraft:netherite_scrap" -> 1;
                default -> 0;
            };
            int stone=switch(id){
                case "minecraft:diamond_block" -> 9;
                case "minecraft:diamond" -> 1;
                default -> 0;
            };
            int n=count;
            if(metal>0)n=Math.min(n,fragments/metal);
            if(stone>0)n=Math.min(n,diamonds/stone);
            fragments-=n*metal;diamonds-=n*stone;
            return n;
        }
    }
}
