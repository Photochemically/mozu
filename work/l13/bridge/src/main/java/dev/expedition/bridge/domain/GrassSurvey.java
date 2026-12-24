package dev.expedition.bridge.domain;

import java.util.*;

/** One calibrated denominator per original island. Newly reserved annex margins are never a source of extra rolls. */
public final class GrassSurvey {
    public record Footprint(String name,int width,int depth,int minTier,int cost) {
        public Footprint {
            if(name.isBlank()||width<7||depth<7||minTier<1||minTier>5||cost<1)throw new IllegalArgumentException();
        }
    }
    public record Plot(Footprint site,int x,int z){}
    public record Result(int ground,int usable,int chancePerTenThousand,List<Plot> plots) {}
    /** Row-major columns after route exclusions, before the first draw. Only the local build report retains this. */
    public record Window(int x,int y,int z,int width,int depth,String open){}
    public Window window(int x,int y,int z){
        return new Window(x,y,z,width,depth,Base64.getEncoder().encodeToString(grass.toByteArray()));
    }
    private final int width,depth;
    private final BitSet grass=new BitSet();
    private int ground;
    public GrassSurvey(int width,int depth){
        if(width<1 || depth<1 || (long)width*depth>1_048_576L)throw new IllegalArgumentException("Oversize field");
        this.width=width;this.depth=depth;
    }
    /** Report each supported column once, including occupied and shaded columns. */
    public void sample(int x,int z,boolean usable) {
        if(x<0||x>=width||z<0||z>=depth)throw new IllegalArgumentException("Outside field");
        ground++;
        if(usable)grass.set(z*width+x);
    }
    public void exclude(int x,int z,int w,int d,int gap){
        int left=Math.max(0,x-gap),right=Math.min(width,x+w+gap);
        if(left>=right)return;
        for(int row=Math.max(0,z-gap);row<Math.min(depth,z+d+gap);row++)grass.clear(row*width+left,row*width+right);
    }
    /** The east and west approaches stay three wide. The two long flanks can take
     * a complete 18x12 memorial only if the inner walking lane is uninterrupted. */
    public void protectWalk(int x,int z,int w,int d){
        exclude(x-3,z-3,3,d+6,0);
        exclude(x+w,z-3,3,d+6,0);
        for(int side:new int[]{-1,1}){
            int row=side<0?z-1:z+d;
            boolean continuous=row>=0 && row<depth && x>=0 && x+w<=width
                    && grass.nextClearBit(row*width+x)>=row*width+x+w;
            int clearance=continuous?1:3;
            exclude(x,side<0?z-clearance:row,w,clearance,0);
        }
    }
    private int[] prefix(){
        int[] a=new int[(width+1)*(depth+1)];
        for(int z=0;z<depth;z++){
            int count=0;
            for(int x=0;x<width;x++){
                if(grass.get(z*width+x))count++;
                a[(z+1)*(width+1)+x+1]=a[z*(width+1)+x+1]+count;
            }
        }
        return a;
    }
    private boolean fits(int[] a,int x,int z,int w,int d){
        int lo=z*(width+1)+x,hi=lo+d*(width+1);
        return a[hi+w]-a[hi]-a[lo+w]+a[lo]==w*d;
    }
    // Count the union of placeable patches. Isolated pixels, thin strips and overlapping rectangles
    // contribute zero, zero and at most one vote per column, respectively.
    public int usable(){
        return usable(List.of(new Footprint("minimum",7,7,1,1)));
    }
    private int usable(List<Footprint> eligible){
        int[] a=prefix();
        var used=new BitSet();
        // A larger rectangle cannot contribute columns outside the union of smaller
        // rectangles that fit inside it. Test only non-dominated dimensions.
        var scanned=new HashSet<Long>();
        for(var site:eligible){
            int w=site.width(),d=site.depth();
            if(!scanned.add(((long)w<<32)|d) || eligible.stream().anyMatch(q->
                    q.width()<=w && q.depth()<=d && (q.width()<w || q.depth()<d)))continue;
            for(int z=0;z<=depth-d;z++)for(int x=0;x<=width-w;x++)if(fits(a,x,z,w,d)){
                for(int k=0;k<d;k++)used.set((z+k)*width+x,(z+k)*width+x+w);
            }
        }
        return used.cardinality();
    }
    public static int chance(int ground,int usable) {
        if(ground<0||usable<0||usable>ground)throw new IllegalArgumentException();
        return ground==0?0:(int)Math.min(9000L,10000L*usable/ground);
    }
    public static int allowance(int tier){
        return switch(tier){case 1->1;case 2->2;case 3->4;case 4->6;case 5->8;default->throw new IllegalArgumentException();};
    }
    public Result plan(int tier,long seed,List<Footprint> pool){
        int credits=allowance(tier);
        var slots=new ArrayList<Plot>();
        var random=new Random(seed^0x47524156454cL);
        var eligible=new ArrayList<>(pool);
        eligible.removeIf(site->site.minTier()>tier || site.cost()>allowance(tier));
        int usable=usable(eligible),chance=chance(ground,usable);
        eligible.sort(Comparator.comparing(Footprint::name));
        if(eligible.stream().map(Footprint::name).distinct().count()!=eligible.size())throw new IllegalArgumentException("Duplicate grave");
        for(int attempt=0;attempt<3 && credits>0;attempt++){
            if(random.nextInt(10000)>=chance/(1<<attempt))break;
            Collections.shuffle(eligible,random);
            var sums=prefix();
            Plot chosen=null;
            for(var site:eligible){
                if(site.cost()>credits||site.width()>width||site.depth()>depth)continue;
                int cols=width-site.width()+1,total=cols*(depth-site.depth()+1),start=random.nextInt(total);
                for(int i=0;i<total;i++){
                    int index=(start+i)%total,x=index%cols,z=index/cols;
                    if(fits(sums,x,z,site.width(),site.depth())){chosen=new Plot(site,x,z);break;}
                }
                if(chosen!=null)break;
            }
            if(chosen==null)break;
            slots.add(chosen);
            var site=chosen.site();
            eligible.remove(site);
            credits-=site.cost();
            exclude(chosen.x(),chosen.z(),site.width(),site.depth(),3);
        }
        return new Result(ground,usable,chance,List.copyOf(slots));
    }
}
