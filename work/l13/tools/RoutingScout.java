import dev.expedition.bridge.domain.NaturalEntryPlan;
import dev.expedition.bridge.domain.FieldEdition;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.*;

/** Offline source launcher. Uses only the local build's pure layout classes. Never loads a world. */
class RoutingScout {
    record Window(int x,int z,List<NaturalEntryPlan.Candidate> slots,int score,Map<String,Integer> rolls) {
        boolean separate(List<Window> selected){
            return selected.stream().noneMatch(p->Math.max(Math.abs(p.x-x),Math.abs(p.z-z))<36);
        }
        int coverage(Set<String> missing){
            int value=0;
            for(var e:rolls.entrySet())if(missing.contains(e.getKey()))value+=100000-e.getValue();
            return value;
        }
    }
    private static int first(long seed){return new Random(seed^0x47524156454cL).nextInt(10000);}
    public static void main(String[] args) throws Exception {
        long seed=Long.parseLong(new BufferedReader(new InputStreamReader(System.in)).readLine());
        var plan=new NaturalEntryPlan(seed,NaturalEntryPlan.Policy.defaults());
        var windows=new ArrayList<Window>();
        // Look well beyond the origin. A world with an unusual spawn still needs a fresh-chunk check.
        for(int x=168;x<=344;x+=8)for(int z=168;z<=344;z+=8){
            var slots=new ArrayList<NaturalEntryPlan.Candidate>();
            var types=EnumSet.noneOf(NaturalEntryPlan.Type.class);
            var rolls=new HashMap<String,Integer>();
            int score=0;
            for(int i=x-8;i<=x+8;i++)for(int j=z-8;j<=z+8;j++)for(var c:plan.chunk(i,j)){
                slots.add(c);
                if(Math.max(Math.abs(i-x),Math.abs(j-z))>5||!plan.survivesSpacing(c))continue;
                if(types.add(c.type()))score+=c.type()==NaturalEntryPlan.Type.CHERRY?40:4;
                if(c.type()==NaturalEntryPlan.Type.CHERRY)
                    rolls.merge(FieldEdition.job(c.contentSeed()),first(c.contentSeed()),Integer::min);
                score+=plan.surfaceOptions(c).size()>1?4:3;
            }
            windows.add(new Window(x,z,slots,score,rolls));
        }
        windows.sort(Comparator.comparingInt(Window::score).reversed());
        var selected=new ArrayList<Window>();
        for(var w:windows){
            if(!w.separate(selected))continue;
            selected.add(w);
            if(selected.size()==3)break;
        }
        // Preserve all three original control centers. Only suggest additional, still disjoint areas for gaps.
        if(args.length==1&&args[0].equals("careers")){
            var missing=new HashSet<>(FieldEdition.JOBS);
            for(var w:selected)missing.removeAll(w.rolls.keySet());
            while(!missing.isEmpty()){
                var next=windows.stream().filter(w->w.separate(selected)&&w.coverage(missing)>0)
                        .max(Comparator.comparingInt(w->w.coverage(missing))).orElse(null);
                if(next==null)break;
                selected.add(next);
                missing.removeAll(next.rolls.keySet());
            }
        }
        for(var w:selected){
            System.out.println("CENTER "+w.x+" "+w.z);
            for(var c:w.slots){
                var options=plan.surfaceOptions(c);
                System.out.println(c.id()+" "+c.x()+" "+c.z()+" "+c.type()+" "+options.size());
                if(c.type()==NaturalEntryPlan.Type.CHERRY&&!options.isEmpty()){
                    long s=c.contentSeed();
                    String map=FieldEdition.cherryTarget(new Random(s^0x504f434b45544cL).nextInt(100));
                    System.out.println("CAREER "+s+" "+FieldEdition.job(s)+" "+map+" "+first(s));
                }
            }
        }
    }
}
