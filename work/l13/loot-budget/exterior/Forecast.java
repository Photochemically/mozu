import dev.expedition.bridge.domain.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Read compact synthetic draws on stdin, apply the actual compiled policy. No game classes. */
class Forecast {
    static final class Scope {
        final ExteriorBudget.Rule rule;
        final int[] raw,planned;
        int n,changed,over,protectedOver,earlyHits,keptHits,items,after;
        int wiped,wipedLooser,changedLooser,protectedSamples;
        long before36,after36,looser36;
        Scope(ExteriorBudget.Rule rule,int trials){this.rule=rule;raw=new int[trials];planned=new int[trials];}
        void accept(List<ExteriorBudget.Line> lines) {
            var p=ExteriorBudget.plan(rule,lines);
            if(p.unknown()!=0 || p.kept36()>Math.max(p.exempt36(),rule.cap36()))throw new IllegalArgumentException("Invalid forecast");
            var looser=ExteriorBudget.plan(new ExteriorBudget.Rule(rule.profile(),rule.cap36()*5/4),lines);
            if(p.raw36()>0 && p.kept36()==0)wiped++;
            if(looser.raw36()>0 && looser.kept36()==0)wipedLooser++;
            if(looser.removed()>0)changedLooser++;
            if(p.exempt36()>0)protectedSamples++;
            looser36+=looser.kept36();
            if(p.removed()>0)changed++;
            if(p.raw36()>rule.cap36())over++;
            if(p.exempt36()>rule.cap36())protectedOver++;
            boolean had=false,kept=false;
            for(int i=0;i<lines.size();i++) {
                var line=lines.get(i);
                if(line.id().equals("enigmaticlegacy:astral_dust")) {
                    had=true;kept|=p.keep()[i]>0;items+=line.count();after+=p.keep()[i];
                }
                if(ExteriorBudget.preserve(line.id()) && p.keep()[i]!=line.count())throw new AssertionError("Protected loss");
            }
            if(had)earlyHits++;
            if(kept)keptHits++;
            raw[n]=p.raw36();planned[n++]=p.kept36();before36+=p.raw36();after36+=p.kept36();
        }
        void print() {
            if(n!=raw.length)throw new IllegalArgumentException("Incomplete trials");
            Arrays.sort(raw);Arrays.sort(planned);
            int i=(n*95+99)/100-1;
            System.out.println(n+" "+before36+" "+after36+" "+raw[i]+" "+planned[i]+" "+changed+" "+over+" "
                    +protectedOver+" "+earlyHits+" "+keptHits+" "+items+" "+after+" "+wiped+" "
                    +protectedSamples+" "+looser36+" "+changedLooser+" "+wipedLooser);
        }
    }
    public static void main(String[] args) throws Exception {
        var ids=new ArrayList<String>();var costs=new ArrayList<Integer>();
        var in=new BufferedReader(new InputStreamReader(System.in,StandardCharsets.UTF_8));
        Scope scope=null;
        String line;
        while((line=in.readLine())!=null) {
            if(line.startsWith("+")) {
                String id=line.substring(1);
                int value=Math.max(ExteriorBudget.price(id),BuildingBudget.quote(5,id,0,false,null,true).price());
                if(value<=0)throw new IllegalArgumentException(id);
                ids.add(id);costs.add(value);
            } else if(line.startsWith("#")) {
                if(scope!=null)scope.print();
                var head=line.substring(1).split(" ");
                var rule=ExteriorBudget.find(head[0],head[1],head[1].equals("minecraft:chests/abandoned_mineshaft"));
                scope=new Scope(Objects.requireNonNull(rule),Integer.parseInt(head[2]));
            } else {
                var draw=new ArrayList<ExteriorBudget.Line>();
                var s=new StringTokenizer(line);
                while(s.hasMoreTokens()) {
                    int index=Integer.parseInt(s.nextToken());
                    draw.add(new ExteriorBudget.Line(ids.get(index),costs.get(index),Integer.parseInt(s.nextToken())));
                }
                scope.accept(draw);
            }
        }
        if(scope!=null)scope.print();
    }
}
