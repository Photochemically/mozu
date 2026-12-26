import dev.expedition.bridge.domain.NaturalEntryPlan;
import java.io.*;
import java.util.*;
import java.util.stream.Collectors;

/** Feed saved chunk coordinates through the exact pure proposal code. No game or world APIs. */
class SettlementReplay {
    private static String list(List<NaturalEntryPlan.Candidate> sites){
        return sites.stream().map(s->Integer.toString(NaturalEntryPlan.padCode(s))).collect(Collectors.joining(","));
    }
    public static void main(String[] args)throws IOException{
        var input=new BufferedReader(new InputStreamReader(System.in));
        long seed=Long.parseLong(input.readLine());
        int panel=Integer.parseInt(args[0]);
        if(panel!=0&&panel!=8&&panel!=32)throw new IllegalArgumentException("layout count");
        var plans=new NaturalEntryPlan[panel+1];
        for(int i=0;i<=panel;i++)plans[i]=new NaturalEntryPlan(seed+0x9e3779b97f4a7c15L*i,
                NaturalEntryPlan.Policy.defaults().forSettlements());
        for(String line;(line=input.readLine())!=null;){
            String[] row=line.split(",");
            int x=Integer.parseInt(row[0]),z=Integer.parseInt(row[1]);
            for(int i=0;i<=panel;i++)for(var c:plans[i].chunk(x,z)){
                var plan=plans[i];
                var options=plan.surfaceOptions(c);
                System.out.println(i+" "+line+" "+c.facing()+" "+NaturalEntryPlan.wildernessTicket(c)
                        +" "+list(options)+" "+list(plan.settlementPads(c))+" "+list(plan.wildernessPads(c))
                        +(args.length>1?" "+c.id()+" "+c.type().block+" "+c.type().kind+" "
                        +c.type().naturalTier(c.contentSeed())+" "+c.contentSeed()+" "+plan.survivesSpacing(c):""));
            }
        }
    }
}
