import dev.expedition.bridge.domain.NaturalEntryPlan;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.*;

/** Offline source launcher. Uses only the local build's pure layout classes. Never loads a world. */
class RoutingScout {
    record Window(int x,int z,List<NaturalEntryPlan.Candidate> slots,int score) {}
    public static void main(String[] args) throws Exception {
        long seed=Long.parseLong(new BufferedReader(new InputStreamReader(System.in)).readLine());
        var plan=new NaturalEntryPlan(seed,NaturalEntryPlan.Policy.defaults());
        var windows=new ArrayList<Window>();
        // Look well beyond the origin. A world with an unusual spawn still needs a fresh-chunk check.
        for(int x=168;x<=344;x+=8)for(int z=168;z<=344;z+=8){
            var slots=new ArrayList<NaturalEntryPlan.Candidate>();
            var types=EnumSet.noneOf(NaturalEntryPlan.Type.class);
            int score=0;
            for(int i=x-8;i<=x+8;i++)for(int j=z-8;j<=z+8;j++)for(var c:plan.chunk(i,j)){
                slots.add(c);
                if(Math.max(Math.abs(i-x),Math.abs(j-z))>5||!plan.survivesSpacing(c))continue;
                if(types.add(c.type()))score+=c.type()==NaturalEntryPlan.Type.CHERRY?40:4;
                score+=plan.surfaceOptions(c).size()>1?4:3;
            }
            windows.add(new Window(x,z,slots,score));
        }
        windows.sort(Comparator.comparingInt(Window::score).reversed());
        var selected=new ArrayList<Window>();
        for(var w:windows){
            if(selected.stream().anyMatch(p->Math.max(Math.abs(p.x-w.x),Math.abs(p.z-w.z))<36))continue;
            selected.add(w);
            System.out.println("CENTER "+w.x+" "+w.z);
            for(var c:w.slots){
                var options=plan.surfaceOptions(c);
                System.out.println(c.id()+" "+c.x()+" "+c.z()+" "+c.type()+" "+options.size());
            }
            if(selected.size()==3)break;
        }
    }
}
