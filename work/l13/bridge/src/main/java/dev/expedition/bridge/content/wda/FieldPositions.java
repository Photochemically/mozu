package dev.expedition.bridge.content.wda;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import dev.expedition.bridge.domain.InteriorRoom;

/** Only filtered template entities need a ground projection. Flood on the resolved level only. */
final class FieldPositions {
    private static final Direction[] DIRECTIONS={Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST};
    private static final class Wing {
        final List<BlockPos> roots;
        final Queue<BlockPos> queue=new ArrayDeque<>();
        final Set<BlockPos> seen=new HashSet<>();
        final List<BlockPos> sites=new ArrayList<>();
        final List<BlockPos> visited=new ArrayList<>();
        final InteriorRoom room;
        boolean yard;
        Wing(List<BlockPos> positions,InteriorRoom room){
            this.room=room;
            roots=positions;
            for(var p:positions)offer(p);
        }
        void offer(BlockPos p){
            if(seen.add(p)&&(room==null||LargeEncounterSites.roomSpace(room,p)))queue.add(p);
        }
    }
    private final boolean residentSeeds, dense, asylumRooms;
    private final List<Wing> wings=new ArrayList<>();
    private final List<BlockPos> accepted=new ArrayList<>();
    private int maxPerWing;
    private final int target;
    private enum Cell { SITE, PASSAGE, BLOCKED }
    private final Map<BlockPos,Cell> safe=new HashMap<>();
    private int turn;
    private PubReserve pub;
    private int reserveStage, rejectedLawn;
    private record PubReserve(List<BlockPos> patrons,List<BlockPos> rooms,int street,int needed,Predicate<BlockPos> lawn){}

    // Only the pub has its original patrons seated on furniture. Check more of
    // the building before releasing any of the existing budget to the yard.
    void pubReserve(Collection<BlockPos> fixtures,int street,int retained,Predicate<BlockPos> lawn){
        if(!residentSeeds||wings.isEmpty()||retained>=target)return;
        var patrons=wings.stream().map(wing->wing.roots.get(0)).filter(p->p.getY()>=street).toList();
        if(patrons.isEmpty())return;
        var rooms=new ArrayList<BlockPos>();
        for(var p:fixtures.stream().sorted().toList()){
            if(p.getY()<street||patrons.stream().noneMatch(q->Math.abs(q.getY()-p.getY())<=4&&q.distSqr(p)<=100))continue;
            if(rooms.stream().noneMatch(q->q.distSqr(p)<9))rooms.add(p);
            if(rooms.size()==16)break;
        }
        pub=new PubReserve(patrons,rooms,street,target-retained,lawn);
    }
    private boolean nextReserve(){
        if(pub==null||accepted.size()>=pub.needed())return false;
        if(reserveStage==0){
            reserveStage=1;
            for(var p:pub.rooms()){
                var roots=new ArrayList<BlockPos>();
                for(var d:DIRECTIONS)roots.add(p.relative(d));
                wings.add(new Wing(roots,null));
            }
            if(!pub.rooms().isEmpty())return true;
        }
        if(reserveStage!=1)return false;
        reserveStage=2;
        // Independent, fixed exterior anchors. Never descend from a chair to
        // another floor. No flood from the grass, even into a clear doorway.
        var tried=new HashSet<BlockPos>();
        for(var d:DIRECTIONS){
            var roots=new ArrayList<BlockPos>();
            for(int r=3;r<=9;r+=2)for(var p:pub.patrons()){
                var q=new BlockPos(p.getX(),pub.street(),p.getZ()).relative(d,r);
                if(tried.add(q))roots.add(q);
            }
            var wing=new Wing(roots,null);
            wing.yard=true;
            wings.add(wing);
        }
        return true;
    }
    int yardSites(){return wings.stream().filter(w->w.yard).mapToInt(w->w.sites.size()).sum();}
    int reserveStage(){return reserveStage;}
    FieldPositions(List<LargeEncounterSites.Sector> groups,List<BlockPos> residents,int count){
        this(groups,residents,count,null);
    }
    FieldPositions(List<LargeEncounterSites.Sector> groups,List<BlockPos> residents,int count,PlagueLayout asylum){
        this(groups,residents,count,asylum,false);
    }
    FieldPositions(List<LargeEncounterSites.Sector> groups,List<BlockPos> residents,int count,PlagueLayout asylum,boolean dense){
        this(groups,residents,count,asylum,dense,null);
    }
    FieldPositions(List<LargeEncounterSites.Sector> groups,List<BlockPos> residents,int count,PlagueLayout asylum,
                   boolean dense,KayraLayout keep){
        this.dense=dense;
        asylumRooms=asylum!=null;
        target=count;
        residentSeeds=asylum==null && groups.isEmpty();
        for(var group:groups){
            var owner=asylum==null?null:asylum.rooms().stream().skip(1)
                    .filter(room->group.feet().stream().allMatch(p->LargeEncounterSites.roomSpace(room,p)))
                    .findFirst().orElseThrow();
            // The pinned keep has two additional surveyed pads on each floor.
            // Recheck all six in-world; deployment still uses sectors of at most four.
            var roots=keep!=null&&dense?keep.fullGroups.get(wings.size()):group.feet();
            wings.add(new Wing(roots,owner));
        }
        if(residentSeeds)for(var p:residents.stream().distinct().sorted().limit(32).toList()){
            // The original villager itself may have stood on a path block with fractional footing.
            var origins=new ArrayList<BlockPos>();origins.add(p);
            for(var d:DIRECTIONS)origins.add(p.relative(d));
            wings.add(new Wing(origins,null));
        }
        maxPerWing=wings.isEmpty()?0:Math.min(24,Math.max(4,(count+wings.size()-1)/wings.size()+4));
    }
    boolean step(long started,long nanos,Predicate<BlockPos> clear){
        return step(started,nanos,clear,p->false);
    }
    // Some WDA entities settle up to two blocks after being spawned. A filtered
    // entity never ticks, so follow the open column, stopping at the first obstacle.
    // The resulting feet still require the full safety and ownership check.
    static BlockPos settle(BlockPos start,Predicate<BlockPos> air){
        var p=start;
        for(int i=0;i<2 && air.test(p.below());i++)p=p.below();
        return p;
    }
    boolean step(long started,long nanos,Predicate<BlockPos> clear,Predicate<BlockPos> air){
        return step(started,nanos,clear,air,p->false);
    }
    // A resident may be standing in a narrow aisle. A walkable cell can connect
    // two inspected areas, but can never be used as a deployment point.
    boolean step(long started,long nanos,Predicate<BlockPos> clear,Predicate<BlockPos> air,Predicate<BlockPos> walk){
        int remaining=96;
        while(remaining-->0 && !wings.isEmpty()){
            Wing selected=null;
            for(int i=0;i<wings.size();i++){
                var w=wings.get(turn++%wings.size());
                if(!w.queue.isEmpty() && w.sites.size()<maxPerWing){selected=w;break;}
            }
            if(probes()>=4096)return finish();
            if(selected==null){
                // A short or sealed wing can yield its unused capacity, never its reserved cells.
                if(accepted.size()<target && maxPerWing<24 && wings.stream().anyMatch(w->!w.queue.isEmpty())){
                    maxPerWing=Math.min(24,maxPerWing+4);
                    continue;
                }
                finish();
                if(!nextReserve())return true;
                continue;
            }
            var candidate=selected.queue.remove();
            if(selected.yard&&!pub.lawn().test(candidate)){
                if(!safe.containsKey(candidate))rejectedLawn++;
                if(System.nanoTime()-started>=nanos)return false;
                continue;
            }
            var p=residentSeeds&&!selected.yard&&selected.roots.contains(candidate)?settle(candidate,air):candidate;
            var cell=safe.computeIfAbsent(p,q->clear.test(q)?Cell.SITE:
                    (residentSeeds||dense&&asylumRooms)&&walk.test(q)?Cell.PASSAGE:Cell.BLOCKED);
            if(cell==Cell.SITE){
                if(selected.room!=null||residentSeeds||dense)selected.visited.add(p);
                if(accepted.stream().noneMatch(q->p.distSqr(q)<9)){
                    accepted.add(p);selected.sites.add(p);
                }
            }
            if(!selected.yard&&cell!=Cell.BLOCKED){
                if(selected.seen.size()<768)for(var d:DIRECTIONS){
                    var next=p.relative(d);
                    if(selected.roots.stream().anyMatch(q->q.distSqr(next)<=225))selected.offer(next);
                }
            }
            if(System.nanoTime()-started>=nanos)return false;
        }
        return wings.isEmpty();
    }
    // In tight rooms a centre-first pick can block four safe corners. Repack only already
    // inspected cells. No extra world reads and no transfer through a passage or a wall.
    private boolean finish(){
        for(var wing:wings){
            if(accepted.size()>=target)break;
            if((wing.room==null&&!residentSeeds&&!dense) || wing.visited.size()<=wing.sites.size())continue;
            accepted.removeAll(wing.sites);
            var order=Comparator.comparingInt((BlockPos p)->p.getX()).thenComparingInt(BlockPos::getZ);
            var other=Comparator.comparingInt((BlockPos p)->p.getZ()).thenComparingInt(BlockPos::getX);
            // Only refill a short formation, within the same surveyed component.
            var xz=Comparator.<BlockPos>comparingInt(BlockPos::getX).thenComparing(Comparator.<BlockPos>comparingInt(BlockPos::getZ).reversed());
            var zx=Comparator.<BlockPos>comparingInt(BlockPos::getZ).thenComparing(Comparator.<BlockPos>comparingInt(BlockPos::getX).reversed());
            var orders=dense?List.of(order,order.reversed(),other,other.reversed(),xz,xz.reversed(),zx,zx.reversed())
                    :List.of(order,order.reversed());
            for(var direction:orders){
                wing.visited.sort(direction);
                var packed=new ArrayList<BlockPos>();
                for(var p:wing.visited){
                    if(packed.size()>=maxPerWing)break;
                    if(packed.stream().noneMatch(q->q.distSqr(p)<9) && accepted.stream().noneMatch(q->q.distSqr(p)<9))
                        packed.add(p);
                }
                if(packed.size()>wing.sites.size()){
                    wing.sites.clear();
                    wing.sites.addAll(packed);
                }
            }
            accepted.addAll(wing.sites);
        }
        return true;
    }
    int probes(){return safe.size()+rejectedLawn;}
    int passages(){return Collections.frequency(safe.values(),Cell.PASSAGE);}
    int clearCells(){return Collections.frequency(safe.values(),Cell.SITE);}
    // The seed order of template entities often clusters the first few squads.
    // Spread small budgets across reachable wings. Keep original wing order for
    // every authored formation and keep the points within each sector together.
    private List<Wing> deploymentOrder(){
        if(!residentSeeds)return wings;
        var left=new ArrayList<Wing>();
        for(var wing:wings)if(!wing.yard&&!wing.sites.isEmpty())left.add(wing);
        var order=new ArrayList<Wing>();
        var nearest=new HashMap<Wing,Double>();
        while(!left.isEmpty()){
            var next=left.remove(0);
            order.add(next);
            for(var other:left)nearest.merge(other,next.sites.get(0).distSqr(other.sites.get(0)),Math::min);
            left.sort(Comparator.comparingDouble((Wing a)->nearest.get(a)).reversed());
        }
        return order;
    }
    List<List<BlockPos>> surveyed(){return wings.stream().map(w->List.copyOf(w.sites)).toList();}
    List<LargeEncounterSites.Sector> sectors(){
        var result=new ArrayList<LargeEncounterSites.Sector>();
        // Round-robin across wings first. Heavy roles go to distinct clusters before ordinary guards.
        var order=deploymentOrder();
        for(int k=0;k<maxPerWing;k+=4)for(var w:order)if(w.sites.size()>k)
            result.add(new LargeEncounterSites.Sector(w.sites.subList(k,Math.min(k+4,w.sites.size()))));
        // Give a seated patron's indoor room priority over every lawn slot.
        for(int k=0;k<maxPerWing;k+=4)for(var w:wings)if(w.yard&&w.sites.size()>k)
            result.add(new LargeEncounterSites.Sector(w.sites.subList(k,Math.min(k+4,w.sites.size()))));
        return List.copyOf(result);
    }
}
