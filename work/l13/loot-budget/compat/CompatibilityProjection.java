import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.ExteriorStructure.*;
import com.google.gson.Gson;
import java.io.*;
import java.util.*;

/** Native base draws only. The late branch is a fixed accounting stress case, never an added loot pool. */
class CompatibilityProjection {
    static final String BLUEPRINT="immersiveengineering:blueprint";
    static class Totals {
        long raw,base,plus,late,outside,skipped,empty,blueprints,retained;
        int peak;
        // Each engineering item keeps its own counter. Synthetic additions never count as rolled supply.
        final Map<String,long[]> supplies=new TreeMap<>();
        void run(List<List<Row>> input,List<String> roots,List<Risk> risks,Limits limits,boolean stress,boolean reverse){
            int carry=0,spent=0,exceptions=0;
            for(int step=0;step<input.size();step++){
                int i=reverse?input.size()-1-step:step;
                var rows=input.get(i);var risk=risks.get(i);var share=limits.shares().get(i);
                carry+=share.base36();
                var room=ExteriorStructure.available(risk,share,carry,share.dynamic36());
                var p=ExteriorStructure.decide(risk,room.total(),room.dynamic(),rows,CityReward.Window.NONE,
                        EngineerLoot.protectedIds(roots.get(i),Set.of())).plan();
                int over=Math.max(0,p.kept36()-room.total());
                if(over>0 && p.exempt36()!=p.kept36())throw new AssertionError("Bad exception");
                int offer=stress?3*ExteriorBudget.price("minecraft:iron_ingot"):0;
                int debit=Math.min(offer,Math.max(0,room.total()-p.kept36()));
                carry-=p.kept36()-over+debit;
                spent+=p.kept36()+debit;exceptions+=over;
                if(carry<0 || spent>limits.cap36()+exceptions)throw new AssertionError("Overdrawn group");
                for(int k=0;k<rows.size();k++){
                    var row=rows.get(k);int kept=p.keep()[k];
                    if((row.id().equals(BLUEPRINT)||ExteriorBudget.preserve(row.id())) && kept!=row.count())
                        throw new AssertionError("Missing protected item");
                    if(EngineerLoot.ROOT.equals(roots.get(i))){
                        var counts=supplies.computeIfAbsent(row.id(),key->new long[3]);
                        if(!stress)counts[0]+=row.count();
                        counts[stress?2:1]+=kept;
                    }
                }
                if(!stress){
                    raw+=p.raw36();base+=p.kept36();
                    if(p.removed()>0)skipped++;
                    if(p.raw36()>0 && p.kept36()==0)empty++;
                    for(int k=0;k<rows.size();k++){
                        var row=rows.get(k);
                        if(row.id().equals(BLUEPRINT)){blueprints+=row.count();retained+=p.keep()[k];}
                    }
                }else{
                    plus+=p.kept36();late+=debit;outside+=offer-debit;
                }
            }
            if(carry+spent!=limits.cap36()+exceptions)throw new AssertionError("Bad remainder");
            if(!stress)peak=Math.max(peak,spent);
        }
    }
    public static void main(String[] args)throws IOException {
        var in=new BufferedReader(new InputStreamReader(System.in));var ids=new ArrayList<String>();
        String line;
        while((line=in.readLine())!=null) {
            if(line.startsWith("+")){ids.add(line.substring(1));continue;}
            var parts=line.split(" ");int count=Integer.parseInt(parts[0]);
            var roots=Arrays.asList(parts).subList(1,parts.length);
            var risks=roots.stream().map(id->id.equals("minecraft:chests/simple_dungeon")?ExteriorStructure.monsterRoom():
                    Objects.requireNonNull(ExteriorStructure.vanilla(id))).toList();
            var pool=ExteriorStructure.limits(risks);
            var result=new Totals();var reversed=new Totals();
            for(int i=0;i<count;i++){
                var sites=new ArrayList<List<Row>>();
                for(String root:roots){
                    var rows=new ArrayList<Row>();var t=new StringTokenizer(in.readLine());
                    while(t.hasMoreTokens()){
                        String id=ids.get(Integer.parseInt(t.nextToken()));
                        int unit=Math.max(EngineerLoot.price(root,id),Math.max(ExteriorBudget.price(id),
                                BuildingBudget.quote(5,id,0,false,null,true).price()));
                        if(unit<1)throw new AssertionError(id);
                        rows.add(new Row(id,Integer.parseInt(t.nextToken()),unit,Source.BASE,-1,0));
                    }
                    sites.add(rows);
                }
                for(boolean stress:new boolean[]{false,true}){
                    result.run(sites,roots,risks,pool,stress,false);
                    reversed.run(sites,roots,risks,pool,stress,true);
                }
            }
            System.out.println(new Gson().toJson(Map.of("limit36",pool.cap36(),"totals",result,"reverse",reversed)));
        }
    }
}
