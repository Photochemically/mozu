import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.ExteriorStructure.*;
import com.google.gson.*;
import java.io.*;
import java.util.*;

/** Fixed table draws, fully delivered. No game runtime or mod initialization. Amounts are in 1/36 points. */
class Projection {
    static final String[] RANKS={"common","uncommon","rare","epic","mythic","ancient"};
    static final List<String> ids=new ArrayList<>();
    static final List<Integer> costs=new ArrayList<>();
    static int price(String id) {
        return Math.max(ExteriorBudget.price(id),BuildingBudget.quote(5,id,0,false,null,true).price());
    }
    static List<Row> draw(String line) {
        var tokens=new StringTokenizer(line);
        var rows=new ArrayList<Row>();
        while(tokens.hasMoreTokens()) {
            int id=Integer.parseInt(tokens.nextToken()),count=Integer.parseInt(tokens.nextToken());
            rows.add(new Row(ids.get(id),count,costs.get(id),Source.BASE,-1,0));
        }
        return rows;
    }
    // Deliberately saturate the bonus channel. Not a claim about mod probabilities or admissible affixes.
    static List<Row> stress(List<Row> input,int seed) {
        var rows=new ArrayList<>(input);
        int g=seed%6,a=(seed/6)%6,c=(seed/36)%6;
        for(int i=0;i<input.size();i++) {
            var item=input.get(i);
            if(item.count()==1 && item.id().matches("minecraft:.*_(helmet|chestplate|leggings|boots|sword|pickaxe|axe|shovel)")) {
                rows.set(i,new Row(item.id(),1,item.base36(),Source.CONVERSION,c,ExteriorStructure.premium36(c)));
                break;
            }
        }
        rows.add(new Row("apotheosis:gem",1,0,Source.GEM,g,
                GemBudget.price("apotheosis:core/guardian","apotheosis:"+RANKS[g])*36));
        rows.add(new Row("minecraft:iron_chestplate",1,0,Source.EXTRA,a,
                price("minecraft:iron_chestplate")+ExteriorStructure.premium36(a)));
        return rows;
    }
    // Optional pressure scenarios use the same draws, ordering and production
    // allocation code as the control. No additional table rolls are made.
    record Band(String name,int players,int protect,boolean stressed,int opener,int[] caps) {
        static Band read(String line){
            var words=line.substring(1).split(" ");
            int[] caps=new int[10];
            for(int i=0;i<10;i++)caps[i]=Integer.parseInt(words[i+4]);
            return new Band(words[0],Integer.parseInt(words[1]),Integer.parseInt(words[2]),words[3].equals("1"),Integer.parseInt(words[14]),caps);
        }
    }
    static class Stats {
        long spend,bonus,asked,over,restored,blocked,wiped,skipped,peak,emptySource;
        transient boolean fullCarry;
        transient Band band;
        transient Stats control;
        transient Result[] matched;
        long verified;
        long issued,paidSites,zeroBuildings,firstPaid,fronted,overCap,maxOver;
        private static int possibleCarry(Risk risk,Share share){
            var max=ExteriorStructure.available(risk,share,risk.limit36(),risk.dynamic36());
            return max.total()-share.base36();
        }
        int pass(List<List<Row>> group,List<Risk> risks,Limits pool,boolean reverse) {
            int used=0,dynamic=0,extra=0,money=0,premium=0,paid=0;
            int[] personal=band==null?null:new int[band.players];
            int pending=0,advance=0;
            if(band==null && !fullCarry)matched=new Result[group.size()];
            boolean protect=band!=null && (band.protect==2 || band.protect==3 && risks.stream().anyMatch(x->x.grade()>=4));
            if(protect)
                for(int i=0;i<group.size();i++)pending+=possibleCarry(risks.get(i),pool.shares().get(i));
            for(int j=0;j<group.size();j++) {
                int i=reverse?group.size()-1-j:j;
                var share=pool.shares().get(i);var risk=risks.get(i);
                money+=share.base36();premium+=share.dynamic36();
                var budget=fullCarry?ExteriorStructure.clamp(risk,money,premium)
                        :ExteriorStructure.available(risk,share,money,premium);
                var rows=group.get(i);
                var result=ExteriorStructure.decide(risk,budget.total(),budget.dynamic(),rows);
                var p=result.plan();
                if(matched!=null)matched[i]=result;
                if(protect){
                    var original=control.matched[i];
                    if(!Arrays.equals(p.keep(),original.plan().keep()) || !Arrays.equals(result.bonus(),original.bonus())
                            || p.kept36()!=original.plan().kept36() || result.granted36()!=original.granted36())
                        throw new AssertionError("protected contents changed at "+i);
                    verified++;
                }
                int exempt=Math.max(0,p.exempt36()-budget.total());
                used+=p.kept36();dynamic+=result.granted36();extra+=exempt;
                money-=p.kept36()-exempt;premium-=result.granted36();
                if(band!=null){
                    // This site's primary contents are already settled. Future
                    // shares remain reserved. Instant, one-point, fully accepted
                    // probe; no other menu additions or intervening openings.
                    int actor=j%band.players,cap=band.caps[5*actor+risk.grade()-1];
                    int room=(band.protect==1?Math.min(share.base36(),budget.total()):budget.total())-p.kept36();
                    if(protect){
                        // Reserve all remaining carry in guarded buildings.
                        pending-=possibleCarry(risk,share);
                        int slack=money-pending-advance;
                        boolean first=j==0 && group.size()>1 && slack<=0 && band.opener>0;
                        room=Math.min(room,first?band.opener*36:slack);
                    }
                    int add=Math.max(0,Math.min(cap-personal[actor],room))/36*36;
                    if(add>0){paidSites++;if(j==0)firstPaid++;}
                    if(protect && j==0 && add>0 && money<=pending){
                        if(add>band.opener*36 || group.size()<2)throw new AssertionError("opening envelope");
                        advance=add;fronted+=add;
                    }else money-=add;
                    personal[actor]+=add;used+=add;paid+=add;
                }
                if(money<0 || premium<0 || dynamic>pool.dynamic36() || used>pool.cap36()+extra+advance)
                    throw new AssertionError("reserve lost");
                for(int k=0;k<rows.size();k++) {
                    var r=rows.get(k);
                    if(ExteriorBudget.preserve(r.id()) && r.count()!=p.keep()[k])throw new AssertionError("protected loss");
                    if(result.bonus()[k] && r.rank()>risk.maxRank())throw new AssertionError("rank overflow");
                }
                if(p.raw36()>0 && p.kept36()==0){
                    if(p.raw36()==result.asked36())emptySource++;else wiped++;
                }
                asked+=result.asked36();restored+=result.downgraded();blocked+=result.refused();
                if(p.removed()>0 || result.downgraded()>0)skipped++;
            }
            int excess=Math.max(0,used-pool.cap36()-extra);
            overCap+=excess;maxOver=Math.max(maxOver,excess);
            if(money+used!=pool.cap36()+extra+advance || dynamic+premium!=pool.dynamic36())throw new AssertionError("conservation");
            issued+=paid;if(paid==0)zeroBuildings++;
            over+=extra;spend+=used;bonus+=dynamic;peak=Math.max(peak,used);
            return used;
        }
    }
    static class Pair {
        Stats forward=new Stats(),reverse=new Stats();
        int changed,maxDelta;
        long sumDelta;
        Pair(){}
        Pair(Band band){forward.band=reverse.band=band;}
        void add(List<List<Row>> group,List<Risk> risks,Limits pool) {
            int a=forward.pass(group,risks,pool,false),b=reverse.pass(group,risks,pool,true);
            int diff=Math.abs(a-b);sumDelta+=diff;
            if(diff!=0)changed++;
            maxDelta=Math.max(maxDelta,diff);
        }
    }
    public static void main(String[] args) throws IOException {
        var input=new BufferedReader(new InputStreamReader(System.in));
        String line;
        var experiments=new ArrayList<Band>();
        while((line=input.readLine())!=null) {
            if(line.startsWith("~")){experiments.add(Band.read(line));continue;}
            if(line.startsWith("+")) {
                String id=line.substring(1);int v=price(id);
                if(v<=0)throw new IllegalArgumentException(id);
                ids.add(id);costs.add(v);continue;
            }
            var header=line.split(" ");int n=Integer.parseInt(header[0]),size=Integer.parseInt(header[1]);
            var risks=new ArrayList<Risk>();var old=new ArrayList<ExteriorBudget.Rule>();
            for(int j=0;j<size;j++) {
                var parts=input.readLine().split(" ");String id=parts[1];
                var r=ExteriorStructure.vanilla(id);
                if(r==null)r=ExteriorStructure.city(id,Integer.parseInt(parts[2]));
                risks.add(Objects.requireNonNull(r,id));
                old.add(Objects.requireNonNull(ExteriorBudget.find(parts[0],id,id.endsWith(":chests/abandoned_mineshaft"))));
            }
            var pool=ExteriorStructure.limits(risks);long raw=0,single=0;
            var cases=new LinkedHashMap<String,Pair>();
            for(var band:experiments)cases.put(band.name,new Pair(band));
            var normal=new Pair();var stressed=new Pair();var full=new Pair();
            full.forward.fullCarry=full.reverse.fullCarry=true;
            for(var band:experiments){
                var other=band.stressed?stressed:normal;
                var trial=cases.get(band.name);
                trial.forward.control=other.forward;trial.reverse.control=other.reverse;
            }
            for(int i=0;i<n;i++) {
                var before=new ArrayList<List<Row>>();var after=new ArrayList<List<Row>>();
                for(int j=0;j<size;j++) {
                    var rows=draw(input.readLine());
                    var p=ExteriorBudget.plan(old.get(j),rows.stream().map(r->new ExteriorBudget.Line(r.id(),r.base36(),r.count())).toList());
                    raw+=p.raw36();single+=p.kept36();
                    before.add(rows);after.add(stress(rows,i+37*j));
                }
                normal.add(before,risks,pool);stressed.add(after,risks,pool);full.add(before,risks,pool);
                for(var band:experiments)cases.get(band.name).add(band.stressed?after:before,risks,pool);
            }
            var out=new JsonObject();var gson=new Gson();
            if(!cases.isEmpty())out.add("experiments",gson.toJsonTree(cases));
            out.addProperty("raw",raw);out.addProperty("single",single);
            out.addProperty("budget",pool.cap36());out.addProperty("dynamic",pool.dynamic36());
            out.add("baseline",gson.toJsonTree(normal));out.add("stress",gson.toJsonTree(stressed));
            out.add("full",gson.toJsonTree(full));System.out.println(out);
        }
    }
}
