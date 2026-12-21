import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.ExteriorStructure.*;
import java.io.*;
import java.util.*;
import com.google.gson.Gson;

/** Replay the same unmodified stack list through both policies with guaranteed delivery. */
class CityProjection {
    static class Stats {
        long raw,old,proposed,extras,retained,oldExtras,over,empty,dust,oldDust,newDust,starHits,oldHits,newHits,adjusted;
        void roll(Risk risk,String root,int room,List<Row> rows,BitSet high) {
            var w=CityReward.plan(root,risk,room,rows,high);
            int d=Math.min(room,risk.dynamic36());
            var before=ExteriorStructure.decide(risk,room,d,rows).plan();
            var after=ExteriorStructure.decide(risk,room,d,rows,w,Set.of()).plan();
            if(after.raw36()!=before.raw36() || after.kept36()>Math.max(room,before.exempt36()))throw new AssertionError(root);
            raw+=before.raw36();old+=before.kept36();proposed+=after.kept36();
            if(!Arrays.equals(before.keep(),after.keep()))adjusted++;
            if(after.raw36()>0 && after.kept36()==0)empty++;
            if(w.limit36()>room)over++;
            int origin=0,delivered=0,was=0;
            for(int i=0;i<rows.size();i++){
                var row=rows.get(i);
                if(ExteriorBudget.preserve(row.id()) && row.count()!=after.keep()[i])throw new AssertionError("protected");
                if(high.get(i))origin+=row.base36()*after.keep()[i];
                else {extras+=row.count();retained+=after.keep()[i];oldExtras+=before.keep()[i];}
                if(row.id().equals(CityReward.DUST)){
                    dust+=row.count();was+=before.keep()[i];delivered+=after.keep()[i];
                }
            }
            if(origin>w.limit36() || delivered>(risk.grade()==2?1:2))throw new AssertionError("overdrawn child");
            if(w.dust()>0)starHits++;
            if(was>0)oldHits++;
            if(delivered>0)newHits++;
            oldDust+=was;newDust+=delivered;
        }
    }
    public static void main(String[] args)throws IOException {
        var input=new BufferedReader(new InputStreamReader(System.in));
        List<String> names=new ArrayList<>();
        List<Integer> prices=new ArrayList<>();
        String line;
        while((line=input.readLine())!=null){
            if(line.startsWith("+")) {
                String id=line.substring(1);
                names.add(id);prices.add(Math.max(ExteriorBudget.price(id),BuildingBudget.quote(5,id,0,false,null,true).price()));
                continue;
            }
            var parts=line.split(" ");String root=parts[0];int rolls=Integer.parseInt(parts[1]);
            List<List<Row>> sites=new ArrayList<>();List<BitSet> marks=new ArrayList<>();
            for(int i=0;i<rolls;i++){
                var t=new StringTokenizer(input.readLine());var high=new BitSet();List<Row> rows=new ArrayList<>();
                while(t.hasMoreTokens()){
                    int k=Integer.parseInt(t.nextToken());
                    if(k>0)high.set(rows.size());
                    int idx=Math.abs(k)-1;
                    rows.add(new Row(names.get(idx),Integer.parseInt(t.nextToken()),prices.get(idx),Source.BASE,-1,0));
                }
                sites.add(rows);marks.add(high);
            }
            for(int floor:new int[]{0,3,-1})for(int size:new int[]{1,13}) {
                var risk=Objects.requireNonNull(ExteriorStructure.city(root,floor));
                var pool=ExteriorStructure.limits(Collections.nCopies(size,risk));
                var share=pool.shares().get(0);var stats=new Stats();
                for(int i=0;i<rolls;i++)stats.roll(risk,root,share.base36(),sites.get(i),marks.get(i));
                System.out.println(new Gson().toJson(Map.of("root",root,"family",risk.family(),"size",size,
                        "room",share.base36(),"out",stats)));
            }
        }
    }
}
