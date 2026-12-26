package dev.expedition.bridge.domain;

import java.util.*;

/** Pure deterministic proposals; spacing is resolved without loading neighboring chunks. */
public final class NaturalEntryPlan {
    public record Policy(int regionChunks,int minAttempts,int maxAttempts,int minDistance,List<Integer> weights,boolean settlements) {
        public Policy(int regionChunks,int minAttempts,int maxAttempts,int minDistance,List<Integer> weights){
            this(regionChunks,minAttempts,maxAttempts,minDistance,weights,false);
        }
        // Store the actual cell size. A pinned plan must never be subdivided again on reload.
        public Policy forSettlements(){
            return settlements?this:new Policy(Math.max(4,regionChunks/3),minAttempts,maxAttempts,minDistance,weights,true);
        }
        public Policy {
            weights=List.copyOf(weights);
            if(regionChunks<4 || regionChunks>64 || minAttempts<1 || maxAttempts<minAttempts || maxAttempts>4
                    || minDistance<16 || minDistance>256 || weights.size()!=7
                    || weights.stream().anyMatch(w->w<0 || w>1_000_000) || weights.stream().mapToLong(Integer::longValue).sum()==0)
                throw new IllegalArgumentException("Invalid natural entrance policy");
        }
        public static Policy defaults(){return new Policy(12,1,2,48,DimensionDoorProfile.OVERWORLD.weights());}
    }
    public enum Type {
        CHERRY(PortalKind.EXPLORATION,1,"minecraft_cherry"), OAK(PortalKind.EXPLORATION,2,"minecraft_oak"),
        DARK_OAK(PortalKind.EXPLORATION,3,"minecraft_dark_oak"), WARPED(PortalKind.EXPLORATION,4,"minecraft_warped"),
        CRIMSON(PortalKind.EXPLORATION,5,"minecraft_crimson"), GOLD(PortalKind.GOLD,0,"dimdoors_gold"),
        UNSTABLE(PortalKind.UNSTABLE,0,"minecraft_bamboo"),
        EMBER(PortalKind.EXPLORATION,3,"expedition_bridge:ember_door"),
        ECHO(PortalKind.EXPLORATION,4,"expedition_bridge:echo_door");

        public final PortalKind kind;
        /** Fixed tier for ordinary doors, lower bound for the two dimension-specific doors. */
        public final int tier;
        public final String block;
        Type(PortalKind kind,int tier,String id) {
            this.kind=kind; this.tier=tier;
            block=id.contains(":")?id:"dimdoors:block_ag_dim_"+id+"_door";
        }
        public boolean exclusive(){return this==EMBER || this==ECHO;}
        public boolean allowedIn(String source) {
            return switch(this) {
                case EMBER -> SourceDimensions.NETHER.equals(source);
                case ECHO -> SourceDimensions.END.equals(source);
                case CHERRY -> SourceDimensions.OVERWORLD.equals(source);
                default -> SourceDimensions.isManagedEntrance(source);
            };
        }
        public int naturalTier(long seed){return exclusive()?tier+(int)(mix(seed^0x54494552L)&1):tier;}
        public boolean accepts(int value){return value==tier || (exclusive() && value==tier+1);}
        public static Type standard(PortalKind kind,int tier) {
            for(var t:values())if(!t.exclusive() && t.kind==kind && t.tier==tier)return t;
            throw new IllegalArgumentException("Invalid standard entrance");
        }
    }
    /** Immutable proposal, including the door identity independently of its challenge tier. */
    public record Candidate(int regionX,int regionZ,int slot,int x,int z,long priority,long contentSeed,Type type,int facing,UUID id,
                            String dimension,DimensionDoorProfile.Door door) {
        public Candidate {
            Objects.requireNonNull(id);Objects.requireNonNull(dimension);Objects.requireNonNull(door);
            if(!Objects.requireNonNull(type).allowedIn(dimension) || !door.name().equals(type.name()))
                throw new IllegalArgumentException("Door does not match source or placement type");
        }
        public int chunkX(){return Math.floorDiv(x,16);} public int chunkZ(){return Math.floorDiv(z,16);}
    }
    private final long seed;private final Policy policy;private final String dimension;private final long salt;
    private final List<Integer> typeWeights;private final DimensionDoorProfile.Door firstDoor;
    public NaturalEntryPlan(long seed,Policy policy){this(seed,policy,SourceDimensions.OVERWORLD);}
    public NaturalEntryPlan(long seed,Policy policy,String dimension) {
        this.seed=seed;this.policy=Objects.requireNonNull(policy);this.dimension=Objects.requireNonNull(dimension);
        if(policy.settlements()&&!SourceDimensions.OVERWORLD.equals(dimension))
            throw new IllegalArgumentException("Settlement layout outside overworld");
        this.salt=SourceDimensions.planSalt(dimension)^(policy.settlements()?0x534554544c4532L:0L);
        var profile=SourceDimensions.profile(dimension);
        this.firstDoor=profile.first();
        // Profiles supply defaults when a world is initialized. Never bypass its saved weights.
        this.typeWeights=policy.weights();
    }
    public String dimension(){return dimension;}
    public Policy policy(){return policy;}
    // Server plans live for a save. Keep a bounded, per-plan cache of immutable
    // regions so visiting 144 default chunks does not re-roll a region 144 times.
    private final Map<Long,List<Candidate>> regions=new LinkedHashMap<>(64,0.75f,true);
    public synchronized List<Candidate> region(int x,int z) {
        long index=((long)x<<32)|Integer.toUnsignedLong(z);
        var cached=regions.get(index);if(cached!=null)return cached;
        var value=roll(x,z);
        if(regions.size()>=64)regions.remove(regions.keySet().iterator().next());
        regions.put(index,value);
        return value;
    }
    private List<Candidate> roll(int x,int z) {
        long cell=mix(seed^salt^mix(x)^Long.rotateLeft(mix(z),32)^0x454e545259L);
        var random=new Random(cell);int count=policy.minAttempts()+random.nextInt(policy.maxAttempts()-policy.minAttempts()+1);
        var out=new ArrayList<Candidate>();
        for(int i=0;i<count;i++) {
            // Keep the 5x5 platform inside the chunk. Longer safety probes must check neighbor availability.
            int px=Math.toIntExact(((long)x*policy.regionChunks()+random.nextInt(policy.regionChunks()))*16+2+random.nextInt(12));
            int pz=Math.toIntExact(((long)z*policy.regionChunks()+random.nextInt(policy.regionChunks()))*16+2+random.nextInt(12));
            long key=mix(cell^mix(i+1));var typeRandom=new Random(mix(key^0x54595045L));
            long sample=typeRandom.nextLong(typeWeights.stream().mapToLong(Integer::longValue).sum());
            int slot=DimensionDoorProfile.slot(typeWeights,sample);
            var door=slot==0?firstDoor:DimensionDoorProfile.Door.values()[slot];
            var type=Type.valueOf(door.name());
            out.add(new Candidate(x,z,i,px,pz,mix(key^0x5052494fL),mix(key^0x434f4e54454e54L),type,
                    (int)(mix(key^0x46414345L)&3),new UUID(mix(key^0x5555494431L),mix(key^0x5555494432L)),dimension,door));
        }
        return List.copyOf(out);
    }
    public List<Candidate> chunk(int x,int z) {
        var rows=region(Math.floorDiv(x,policy.regionChunks()),Math.floorDiv(z,policy.regionChunks()));
        for(var row:rows)if(row.chunkX()==x&&row.chunkZ()==z)
            return rows.stream().filter(c->c.chunkX()==x && c.chunkZ()==z).toList();
        return List.of();
    }
    // Snapshot export, fallback pads and adjacent region probes frequently ask about the
    // same immutable draw. Cache only the mathematical decision, never the environment.
    private final Map<Candidate,Boolean> winners=new LinkedHashMap<>(256,0.75f,true);
    public synchronized boolean survivesSpacing(Candidate candidate) {
        if(!policy.settlements())return evaluateSpacing(candidate);
        var found=winners.get(candidate);
        if(found!=null)return found;
        boolean result=evaluateSpacing(candidate);
        if(winners.size()>=512)winners.remove(winners.keySet().iterator().next());
        winners.put(candidate,result);
        return result;
    }
    private boolean evaluateSpacing(Candidate candidate) {
        if(!candidate.dimension().equals(dimension))throw new IllegalArgumentException("Candidate from another dimension");
        int reach=(policy.minDistance()+policy.regionChunks()*16-1)/(policy.regionChunks()*16);
        for(int dx=-reach;dx<=reach;dx++)for(int dz=-reach;dz<=reach;dz++)
            for(var other:region(candidate.regionX()+dx,candidate.regionZ()+dz)) {
                if(other.id().equals(candidate.id()))continue;
                if(tooClose(candidate.x(),candidate.z(),other.x(),other.z(),policy.minDistance()) && precedes(other,candidate))return false;
            }
        return true;
    }
    /** A failed surface probe may move once, never into another chunk or into a neighbour's possible move. */
    public List<Candidate> surfaceOptions(Candidate base){
        if(!dimension.equals(SourceDimensions.OVERWORLD)||!dimension.equals(base.dimension())||
                !region(base.regionX(),base.regionZ()).contains(base))throw new IllegalArgumentException("Foreign surface draw");
        if(!survivesSpacing(base))return List.of();
        var options=new ArrayList<Candidate>();
        options.add(base);
        int radius=3,margin=policy.minDistance()+radius;
        int reach=(margin+policy.regionChunks()*16-1)/(policy.regionChunks()*16);
        for(int i=0;i<4;i++){
            int side=(base.facing()+i)&3;
            int x=base.x()+(side==1?radius:side==3?-radius:0);
            int z=base.z()+(side==2?radius:side==0?-radius:0);
            if((x>>4)!=base.chunkX()||(z>>4)!=base.chunkZ()||(x&15)<2||(x&15)>13||(z&15)<2||(z&15)>13)continue;
            boolean clear=true;
            for(int dx=-reach;clear&&dx<=reach;dx++)for(int dz=-reach;clear&&dz<=reach;dz++)
                for(var other:region(base.regionX()+dx,base.regionZ()+dz))
                    if(!other.id().equals(base.id())&&tooClose(x,z,other.x(),other.z(),margin)){clear=false;break;}
            if(clear)options.add(new Candidate(base.regionX(),base.regionZ(),base.slot(),x,z,base.priority(),
                    base.contentSeed(),base.type(),base.facing(),base.id(),dimension,base.door()));
        }
        return List.copyOf(options);
    }
    /** Keep the full grid for towns and a bounded prefix for ticketed open sites. Preserve every draw and
     * its four axial moves. Infill avoids the full legal rectangle of each nearby winner. */
    public static final int PAD_RADIUS=8;
    // Wilderness and historical placements use the original sparse grid.
    // Settlements may then try farther grid points followed by interleaved rows.
    public static final int INFILL_LIMIT=80, INFILL_CHECKS=28;
    private static final int INFILL_FLAG=1<<16;
    private static boolean sparse(int axis){return axis==2||axis==12||(axis&1)!=0;}
    private static boolean interleaved(int code){return !sparse(code>>4)||!sparse(code&15);}
    public static final int WILD_RADIUS=8,WILD_LIMIT=32;
    public static boolean infill(Candidate base,Candidate pad){
        int x=base.x()-pad.x(),z=base.z()-pad.z();
        int r=x*x+z*z;
        return r!=0&&r!=9&&(interleaved(padCode(pad))||r>PAD_RADIUS*PAD_RADIUS);
    }
    // Sort local offsets once by pass, r², x, z. Do not retain candidates or levels.
    private static final class Grid {
        static final int[][] CODES=build();
        private static int[][] build(){
            int[][] grid=new int[256][];
            for(int center=0;center<grid.length;center++){
                var sorted=new ArrayList<Integer>();
                for(int i=2;i<=13;i++)for(int j=2;j<=13;j++){
                    int dx=i-(center>>4),dz=j-(center&15),r=dx*dx+dz*dz;
                    int code=(i<<4)|j;
                    if(r==0||r==9)continue;
                    int pass=interleaved(code)?2:r>PAD_RADIUS*PAD_RADIUS?1:0;
                    sorted.add((pass*INFILL_FLAG)|(r<<8)|code);
                }
                grid[center]=sorted.stream().mapToInt(Integer::intValue).sorted().toArray();
            }
            return grid;
        }
    }
    public List<Candidate> settlementPads(Candidate base){return pads(base,false,INFILL_LIMIT);}
    /** Without a village mask the first 28 infill sites consume the entire
     * check allowance. Retain one sentinel to record a truncated search. */
    public List<Candidate> cityPads(Candidate base){return pads(base,false,INFILL_CHECKS+1);}
    public List<Candidate> wildernessPads(Candidate base){return pads(base,true,0);}
    private List<Candidate> pads(Candidate base,boolean wild,int limit) {
        if(!policy.settlements()||!dimension.equals(base.dimension())
                ||!region(base.regionX(),base.regionZ()).contains(base))throw new IllegalArgumentException("Not a settlement draw");
        if((wild&&!wildernessTicket(base))||!survivesSpacing(base))return List.of();
        int margin=policy.minDistance()+PAD_RADIUS,side=policy.regionChunks()*16;
        // Both final sites stay inside their original regions. Beyond this
        // ring even the two closest region boundaries clear the sparse margin.
        int reach=(margin+side-1)/side;
        var near=new ArrayList<Candidate>();
        for(int i=-reach;i<=reach;i++)for(int j=-reach;j<=reach;j++)
            for(var other:region(base.regionX()+i,base.regionZ()+j))
                if(!other.id().equals(base.id())&&tooClose(base.x(),base.z(),other.x(),other.z(),policy.minDistance()+32)
                        &&survivesSpacing(other))
                    near.add(other);
        var pads=new ArrayList<Candidate>();
        int extra=0;
        for(int code:Grid.CODES[padCode(base)]){
            boolean dense=code>=INFILL_FLAG;
            if(dense&&(wild||extra>=limit))break;
            if(wild&&((code>>8)>WILD_RADIUS*WILD_RADIUS||pads.size()>=WILD_LIMIT))break;
            int x=(base.chunkX()<<4)+((code>>4)&15),z=(base.chunkZ()<<4)+(code&15);
            boolean clear=true;
            for(var other:near){
                // Preserve old permissions for the original grid. Only new choices
                // must clear even the nearest legal corner of a neighbour's chunk.
                int cornerX=(other.chunkX()<<4),cornerZ=(other.chunkZ()<<4);
                if(dense?tooClose(x,z,Math.max(cornerX+2,Math.min(x,cornerX+13)),
                        Math.max(cornerZ+2,Math.min(z,cornerZ+13)),policy.minDistance())
                        :tooClose(x,z,other.x(),other.z(),margin)){clear=false;break;}
            }
            if(clear&&dense)extra++;
            if(clear)pads.add(new Candidate(base.regionX(),base.regionZ(),base.slot(),x,z,base.priority(),
                    base.contentSeed(),base.type(),base.facing(),base.id(),dimension,base.door()));
        }
        return List.copyOf(pads);
    }
    public static int padCode(Candidate pad){return ((pad.x()&15)<<4)|(pad.z()&15);}
    // Terrain and village metadata are consulted only for the winning proposal in the loaded chunk.
    // Use a separate salt; do not consume a door type, tier or map draw.
    public static final int WILD_DIVISOR=128;
    public static boolean wildernessTicket(Candidate c){
        return Long.remainderUnsigned(mix(c.priority()^0x57494c4432L),WILD_DIVISOR)==0;
    }
    private static boolean precedes(Candidate a,Candidate b) {
        int compare=Long.compareUnsigned(a.priority(),b.priority());
        if(compare!=0)return compare<0;
        if(a.regionX()!=b.regionX())return a.regionX()<b.regionX();
        if(a.regionZ()!=b.regionZ())return a.regionZ()<b.regionZ();
        return a.slot()<b.slot();
    }
    public static boolean tooClose(int x,int z,int otherX,int otherZ,int distance) {
        long dx=(long)x-otherX,dz=(long)z-otherZ;
        return Math.abs(dx)<distance && Math.abs(dz)<distance && dx*dx+dz*dz<(long)distance*distance;
    }
    static Type choose(List<Integer> weights,long sample) {
        return Type.values()[DimensionDoorProfile.slot(weights,sample)];
    }
    private static long mix(long value) {
        value=(value^(value>>>30))*0xbf58476d1ce4e5b9L;value=(value^(value>>>27))*0x94d049bb133111ebL;return value^(value>>>31);
    }
}
