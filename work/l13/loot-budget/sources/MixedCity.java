import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.ExteriorStructure.*;
import java.util.*;
import java.io.*;
import com.google.gson.Gson;

/** Paired full-building replay for city chestloot. Opening order varies, membership and shares never do. */
class MixedCity {
    record Site(String root,Risk risk,List<Row> rows,BitSet child){}
    record Pass(int cost,int dust,int supplies,int empty){}
    static Pass pass(List<Site> group,Limits pool,boolean reverse,boolean apply) {
        int carry=0,paid=0,over=0,dust=0,extras=0,empty=0;
        for(int step=0;step<group.size();step++){
            int index=reverse?group.size()-step-1:step;
            Site site=group.get(index);
            Share share=pool.shares().get(index);
            carry+=share.base36();
            Allowance room=ExteriorStructure.available(site.risk,share,carry,share.dynamic36());
            var w=apply?CityReward.plan(site.root,site.risk,room.total(),site.rows,site.child):CityReward.Window.NONE;
            var p=ExteriorStructure.decide(site.risk,room.total(),room.dynamic(),site.rows,w,Set.of()).plan();
            if(p.kept36()>Math.max(room.total(),p.exempt36()))throw new AssertionError("site cap");
            if(p.raw36()>0 && p.kept36()==0)empty++;
            paid+=p.kept36();
            over+=Math.max(0,p.kept36()-room.total());
            carry-=Math.min(room.total(),p.kept36());
            if(carry<0)throw new AssertionError("reservation");
            for(int i=0;i<site.rows.size();i++){
                var row=site.rows.get(i);
                if(ExteriorBudget.preserve(row.id()) && row.count()!=p.keep()[i])throw new AssertionError("protected");
                if(!site.child.get(i))extras+=p.keep()[i];
                if(row.id().equals(CityReward.DUST))dust+=p.keep()[i];
            }
        }
        if(paid+carry!=pool.cap36()+over)throw new AssertionError("ledger");
        return new Pass(paid,dust,extras,empty);
    }
    static class Totals {
        long oldCost,cost,oldDust,dust,oldBonus,bonus,oldEmpty,empty,changed,more;
        List<Integer> final36=new ArrayList<>();
        void record(Pass old,Pass now){
            oldCost+=old.cost;cost+=now.cost;oldDust+=old.dust;dust+=now.dust;
            oldBonus+=old.supplies;bonus+=now.supplies;oldEmpty+=old.empty;empty+=now.empty;
            if(!old.equals(now))changed++;
            if(now.cost>old.cost)more++;
            final36.add(now.cost);
        }
    }
    public static void main(String[] args)throws IOException{
        var in=new BufferedReader(new InputStreamReader(System.in));
        var ids=new ArrayList<String>();var prices=new ArrayList<Integer>();
        String line;
        while((line=in.readLine())!=null){
            if(line.startsWith("+")){
                String id=line.substring(1);ids.add(id);
                prices.add(Math.max(ExteriorBudget.price(id),BuildingBudget.quote(5,id,0,false,null,true).price()));continue;
            }
            var head=line.split(" ");int n=Integer.parseInt(head[0]),size=Integer.parseInt(head[1]);
            var f=new Totals();var r=new Totals();
            int gap=0,unequal=0,hits=0,buildings=0;
            for(int run=0;run<n;run++){
                var group=new ArrayList<Site>();boolean targeted=false;
                for(int i=0;i<size;i++){
                    var t=new StringTokenizer(in.readLine());
                    String root=t.nextToken();int floor=Integer.parseInt(t.nextToken());
                    if(!CityReward.child(root).isEmpty()){targeted=true;hits++;}
                    var rows=new ArrayList<Row>();var child=new BitSet();
                    while(t.hasMoreTokens()){
                        int token=Integer.parseInt(t.nextToken()),idx=Math.abs(token)-1;
                        if(token>0)child.set(rows.size());
                        rows.add(new Row(ids.get(idx),Integer.parseInt(t.nextToken()),prices.get(idx),Source.BASE,-1,0));
                    }
                    group.add(new Site(root,Objects.requireNonNull(ExteriorStructure.city(root,floor)),rows,child));
                }
                if(targeted)buildings++;
                var pool=ExteriorStructure.limits(group.stream().map(Site::risk).toList());
                var a=pass(group,pool,false,false);var b=pass(group,pool,false,true);
                var c=pass(group,pool,true,false);var d=pass(group,pool,true,true);
                if(!targeted && (!a.equals(b)||!c.equals(d)))throw new AssertionError("untargeted change");
                f.record(a,b);r.record(c,d);gap+=Math.abs(b.cost-d.cost);
                if(b.cost!=d.cost)unequal++;
            }
            System.out.println(new Gson().toJson(Map.of("forward",f,"reverse",r,"hits",hits,"buildings",buildings,"gap",gap,"unequal",unequal)));
        }
    }
}
