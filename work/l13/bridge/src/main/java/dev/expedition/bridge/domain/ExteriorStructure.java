package dev.expedition.bridge.domain;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** The containing structure sets the risk. The child table of a city wrapper never sets it. */
public final class ExteriorStructure {
    private ExteriorStructure() {}
    private static final String PREFIX="minecraft:chests/";
    private static final JsonObject CONFIG=load();
    private static final List<String> RARITY=List.of("common","uncommon","rare","epic","mythic","ancient");
    private static JsonObject load() {
        try(var in=Objects.requireNonNull(ExteriorStructure.class.getResourceAsStream("/b4/exterior-buildings-v1.json"))) {
            var json=JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject();
            if(json.get("version").getAsInt()!=1)throw new IllegalStateException("Invalid building policy");
            return json;
        } catch(IOException e){throw new UncheckedIOException(e);}
    }
    public record Risk(String family,int grade,int limit36) {
        public Risk {
            if(family.isBlank() || grade<1 || grade>5 || limit36<=0 || limit36>720*36)throw new IllegalArgumentException("Invalid risk");
        }
        public int dynamic36(){return limit36*CONFIG.getAsJsonArray("dynamicPercent").get(grade-1).getAsInt()/100;}
        public int maxRank(){return RARITY.indexOf(CONFIG.getAsJsonArray("maxRarity").get(grade-1).getAsString());}
    }
    public static int rank(String rarity) {
        return rarity!=null && rarity.startsWith("apotheosis:")?RARITY.indexOf(rarity.substring(11)):-1;
    }
    public static int premium36(int rank){return CONFIG.getAsJsonObject("premium").get(RARITY.get(rank)).getAsInt()*36;}
    public static Risk monsterRoom() {
        var row=CONFIG.getAsJsonArray("monsterRoom");
        return new Risk("room",row.get(0).getAsInt(),36*row.get(1).getAsInt());
    }
    public static Risk vanilla(String table) {
        if(FoundryBudget.limit(table)>0)return new Risk(FoundryBudget.FAMILY,5,FoundryBudget.limit(table));
        if(EngineerLoot.ROOT.equals(table))return EngineerLoot.risk();
        if(!table.startsWith(PREFIX))return null;
        var name=table.substring(PREFIX.length());
        var rules=CONFIG.getAsJsonObject("vanilla");
        var a=rules.getAsJsonArray(name);
        if(a==null && name.startsWith("village/") && ExteriorBudget.find("minecraft:overworld",table,false)!=null)
            a=rules.getAsJsonArray("village/*");
        return a==null?null:new Risk(a.get(0).getAsString(),a.get(1).getAsInt(),36*a.get(2).getAsInt());
    }
    public static boolean discoveryFamily(String id){
        return id!=null && (Set.of("all","room","city","rail",FoundryBudget.FAMILY).contains(id)
                || CONFIG.getAsJsonObject("families").has(id));
    }
    public static boolean observedStart(String filter,String structure){
        if(FoundryBudget.START.equals(structure))return "all".equals(filter)||FoundryBudget.FAMILY.equals(filter);
        if(!structure.startsWith("minecraft:"))return false;
        var id=new JsonPrimitive(structure.substring(10));
        for(var row:CONFIG.getAsJsonObject("families").entrySet())
            if((filter.equals("all") || filter.equals(row.getKey())) && row.getValue().getAsJsonArray().contains(id))return true;
        return false;
    }
    public static boolean matches(Risk risk,String structure) {
        if(risk!=null&&FoundryBudget.FAMILY.equals(risk.family))return FoundryBudget.START.equals(structure);
        return risk!=null && structure.startsWith("minecraft:")
            && CONFIG.getAsJsonObject("families").getAsJsonArray(risk.family)!=null
            && CONFIG.getAsJsonObject("families").getAsJsonArray(risk.family).contains(new JsonPrimitive(structure.substring(10)));
    }
    public static Risk city(String table,int floor) {
        var source=ExteriorBudget.find("minecraft:overworld",table,false);
        if(source==null || !Set.of("rail","city").contains(source.profile()))return null;
        String kind=source.profile().equals("rail")?"rail":floor<0?"cellar":floor>=3?"upper":"street";
        var row=CONFIG.getAsJsonObject("city").getAsJsonArray(kind);
        return new Risk(kind,row.get(0).getAsInt(),36*row.get(1).getAsInt());
    }
    public record Footprint(String id,int x,int z,int width,int depth) {
        public static Footprint city(String id,int chunkX,int chunkZ,int offsetX,int offsetZ,int width,int depth) {
            if(id==null || id.isBlank() || width<1 || depth<1 || width>16 || depth>16
                    || offsetX<0 || offsetX>=width || offsetZ<0 || offsetZ>=depth)
                throw new IllegalArgumentException("Unverified city footprint");
            return new Footprint(id,chunkX-offsetX,chunkZ-offsetZ,width,depth);
        }
    }
    public record Allowance(int total,int dynamic) {}
    // Only a fraction of the gap between the reservation and the nominal ceiling is transferable.
    private static int ceiling(int reserved,int nominal) {
        int percent=CONFIG.get("carryPercent").getAsInt();
        if(percent<0 || percent>100 || reserved<0 || reserved>nominal)throw new IllegalArgumentException("Invalid carry policy");
        return reserved+(nominal-reserved)*percent/100;
    }
    public static Allowance available(Risk risk,Share share,long funds,long dynamic) {
        return clamp(risk,Math.min(funds,ceiling(share.base36,risk.limit36())),
                Math.min(dynamic,ceiling(share.dynamic36,risk.dynamic36())));
    }
    public static Allowance clamp(Risk risk,long funds,long dynamic) {
        int amount=(int)Math.max(0,Math.min(funds,risk.limit36()));
        return new Allowance(amount,(int)Math.max(0,Math.min(Math.min(dynamic,amount),risk.dynamic36())));
    }
    public record Share(int base36,int dynamic36) {}
    public record Limits(int cap36,int dynamic36,List<Share> shares) {}
    // Compute by value, not coordinates or opening sequence. Do not give two first allowances to a double chest.
    public static Limits limits(List<Risk> sites) {
        return limits(sites,null);
    }
    public static Limits limits(List<Risk> sites,FoundryBudget.Stock stock) {
        if(sites.isEmpty() || sites.size()>256)throw new IllegalArgumentException("Invalid building size");
        var sorted=sites.stream().sorted(Comparator.comparingInt(Risk::limit36).reversed()).toList();
        int nominal=0,cap=0;
        for(int i=0;i<sorted.size();i++) {
            int percent=CONFIG.getAsJsonArray("marginalPercent").get(i==0?0:i<4?1:i<12?2:3).getAsInt();
            int weight=sorted.get(i).limit36;
            nominal+=weight;cap+=weight*percent/100;
        }
        if(sites.stream().anyMatch(s->FoundryBudget.FAMILY.equals(s.family))){
            if(sites.stream().anyMatch(s->!FoundryBudget.FAMILY.equals(s.family)))
                throw new IllegalArgumentException("Mixed foundry sources");
            cap=Math.max(0,Math.min(cap,FoundryBudget.CAP)-(stock==null?0:stock.units()));
        }else if(stock!=null)throw new IllegalArgumentException("Unexpected structure debit");
        int remaining=cap,left=nominal,dynamic=0;
        List<Share> shares=new ArrayList<>();
        for(var site:sites) {
            int n=(int)((long)remaining*site.limit36/left);
            int d=(int)((long)n*site.dynamic36()/site.limit36);
            shares.add(new Share(n,d));dynamic+=d;remaining-=n;left-=site.limit36;
        }
        return new Limits(cap,dynamic,List.copyOf(shares));
    }

    public enum Source { BASE, CONVERSION, EXTRA, GEM }
    // For a conversion the original and the premium are separate. An append has no base component.
    public record Row(String id,int count,int base36,Source source,int rank,int bonus36) {
        public Row {
            if(count<1 || count>64 || base36<0 || bonus36<0 || (long)base36+bonus36>720*36 || source==null
                || id.isBlank() || (source==Source.BASE && bonus36!=0)
                || (source!=Source.BASE && (rank<0 || rank>=6 || count!=1 || bonus36==0))
                || ((source==Source.EXTRA || source==Source.GEM) && base36!=0))
                throw new IllegalArgumentException("Invalid bonus line");
        }
    }
    public record Result(ExteriorBudget.Plan plan,boolean[] bonus,int asked36,int granted36,
                         int conversions,int extras,int gems,int downgraded,int refused) {}
    public static Result decide(Risk risk,int budget,int dynamic,List<Row> rows) {
        return decide(risk,budget,dynamic,rows,CityReward.Window.NONE,Set.of());
    }
    public static Result decide(Risk risk,int budget,int dynamic,List<Row> rows,CityReward.Window window,Set<String> protectedIds) {
        return decide(risk,budget,dynamic,rows,window.maxima(),protectedIds,false);
    }
    public static Result foundry(Risk risk,int budget,int dynamic,List<Row> rows,FoundryBudget.Quota quota,Set<String> protectedIds){
        if(!FoundryBudget.FAMILY.equals(risk.family)||quota==null)throw new IllegalArgumentException("Missing foundry identity");
        for(var row:rows)if(row.base36()+row.bonus36()<FoundryBudget.floor(row.id))
            throw new IllegalArgumentException("Unpriced foundry row");
        return decide(risk,budget,dynamic,rows,FoundryBudget.maxima(quota,rows),protectedIds,true);
    }
    private static Result decide(Risk risk,int budget,int dynamic,List<Row> rows,int[] caps,Set<String> protectedIds,boolean foundry) {
        if(caps!=null && caps.length!=rows.size())throw new IllegalArgumentException("Child size changed");
        if(budget<0 || budget>risk.limit36 || dynamic<0 || dynamic>Math.min(budget,risk.dynamic36()) || rows.size()>512)
            throw new IllegalArgumentException("Invalid building allowance");
        List<ExteriorBudget.Line> ordinary=new ArrayList<>();
        var index=new ArrayList<Integer>();
        int raw=0,asked=0,conv=0,extra=0,gem=0;
        for(int i=0;i<rows.size();i++) {
            var r=rows.get(i);
            raw+=(r.base36+r.bonus36)*r.count;
            asked+=r.bonus36;
            if(r.source==Source.CONVERSION)conv++;
            if(r.source==Source.EXTRA){extra++;continue;}
            if(r.source==Source.GEM){gem++;continue;}
            ordinary.add(new ExteriorBudget.Line(r.id,r.base36,r.count));index.add(i);
        }
        int[] maxima=caps==null?null:index.stream().mapToInt(i->caps[i]).toArray();
        var base=ExteriorBudget.plan(new ExteriorBudget.Rule(risk.family,budget),ordinary,maxima,protectedIds);
        int[] keep=new int[rows.size()];boolean[] grant=new boolean[rows.size()];
        for(int i=0;i<index.size();i++)keep[index.get(i)]=base.keep()[i];
        int spent=0,downgraded=0,blocked=0;
        for(var source:List.of(Source.CONVERSION,Source.GEM,Source.EXTRA))for(int i=0;i<rows.size();i++) {
            var r=rows.get(i);
            if(r.source!=source)continue;
            if((!foundry||caps[i]>0) && r.rank<=risk.maxRank() && spent+r.bonus36<=dynamic && spent+r.bonus36+base.kept36()<=budget
                    && (source!=Source.CONVERSION || keep[i]>0)) {
                spent+=r.bonus36;grant[i]=true;keep[i]=1;
            } else if(source==Source.CONVERSION) {
                if(keep[i]>0)downgraded++;
            } else blocked++;
        }
        var plan=new ExteriorBudget.Plan(keep,raw,base.kept36()+spent,base.exempt36(),base.removed()+blocked,base.unknown(),base.watch());
        return new Result(plan,grant,asked,spent,conv,extra,gem,downgraded,blocked);
    }
}
