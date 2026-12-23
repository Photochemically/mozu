package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import dev.expedition.bridge.domain.EncounterBudget;
import dev.expedition.bridge.domain.EncounterScale;
import dev.expedition.bridge.domain.EncounterSites;
import dev.expedition.bridge.domain.InteriorRoom;
import dev.expedition.bridge.domain.PortalRecord;
import net.minecraft.core.BlockPos;
import java.util.*;

/** Only for inspected, rigid WDA layouts. Each group of four cells is one sector.
 * Template-local feet, no terrain changes or searches into another room.
 * The plague asylum derives its sectors from the assembled room bounds instead of a
 * fixed table: its native graph is optional-branch, so no rigid template coordinate
 * can be pinned ahead of placement. */
final class LargeEncounterSites {
    private LargeEncounterSites() {}

    /** Hind: three fossil sections, one sector each. Feet are template-local. */
    static final List<Cell> HIND=List.of(
            new Cell(30,17,8),new Cell(34,17,12),new Cell(30,17,12),new Cell(34,17,8),
            new Cell(70,17,21),new Cell(74,17,25),new Cell(70,17,25),new Cell(74,17,21),
            new Cell(118,17,21),new Cell(122,17,25),new Cell(118,17,25),new Cell(122,17,21));
    /** Palace: four sectors across the three-tier main body. Feet are template-local. */
    static final List<Cell> PALACE=List.of(
            new Cell(28,34,100),new Cell(28,34,95),new Cell(25,34,96),new Cell(31,34,92),
            new Cell(109,33,98),new Cell(112,33,97),new Cell(114,33,95),new Cell(118,33,98),
            new Cell(33,33,45),new Cell(36,33,45),new Cell(31,33,47),new Cell(35,33,48),
            new Cell(115,34,48),new Cell(118,34,48),new Cell(116,34,52),new Cell(115,34,56));
    /** Four even floors; these 3x3 patches are clear in all three original floor variants. */
    static final List<Cell> INFESTED=List.of(
            new Cell(28,1,24),new Cell(31,1,24),new Cell(34,1,24),new Cell(36,1,24),
            new Cell(38,33,38),new Cell(38,33,40),new Cell(38,33,44),new Cell(38,33,47),
            new Cell(28,65,24),new Cell(31,65,24),new Cell(34,65,24),new Cell(36,65,24),
            new Cell(38,81,38),new Cell(38,81,41),new Cell(38,81,45),new Cell(38,81,48));
    static final List<Cell> LOWER=List.of(new Cell(3,1,6),new Cell(13,1,6),new Cell(6,1,13),new Cell(10,1,13));
    static final List<Cell> UPPER=List.of(new Cell(8,9,3),new Cell(3,9,8),new Cell(13,9,8),new Cell(8,9,13));
    static final List<Cell> ROOF=List.of(new Cell(5,2,6),new Cell(6,2,11),new Cell(11,2,6),new Cell(10,2,11));
    // Complete 3x3 birch floors in the second and third tiers, away from native encounter sockets.
    static final List<Cell> PALACE_HIGH=List.of(
            new Cell(130,52,117),new Cell(134,52,117),new Cell(127,52,114),new Cell(132,52,121),
            new Cell(12,65,21),new Cell(8,65,21),new Cell(12,65,17),new Cell(16,65,21),
            new Cell(27,52,18),new Cell(23,52,18),new Cell(27,52,14),new Cell(27,52,22),
            new Cell(130,65,119),new Cell(132,65,115),new Cell(134,65,119),new Cell(136,65,115),
            new Cell(12,52,21),new Cell(12,52,17),new Cell(12,52,25),new Cell(16,52,20),
            new Cell(27,65,18),new Cell(23,65,18),new Cell(27,65,14),new Cell(31,65,19));

    private static List<Sector> templeFloors(InfestedLayout temple){
        var floors=new ArrayList<Sector>();
        // The 39x39 inserts alternate (12,12) and a half-turn around (50,50).
        for(int i=0;i<12;i++){
            int y=1+8*i;
            boolean flip=(i&1)!=0;
            int start=(i%4<2)?0:4;
            floors.add(new Sector(INFESTED.subList(start,start+4).stream()
                    .map(p->pos(temple.at(flip?62-p.x():p.x(),y,flip?62-p.z():p.z()))).toList()));
        }
        return List.copyOf(floors);
    }

    /** A sector is one physical floor, wing or room. Missing feet never shift sector boundaries. */
    record Sector(List<BlockPos> feet) {
        Sector {
            feet=List.copyOf(feet);
            if(feet.isEmpty() || feet.size()>4 || new HashSet<>(feet).size()!=feet.size())
                throw new IllegalArgumentException("Invalid encounter sector");
        }
    }

    /** Feet on the flat apron, off the central approach and outside even the rotated piece.
     * Each group has its own elite cap. The arrival is always on the east side. */
    static List<Sector> external(dev.expedition.bridge.domain.IslandPlan island) {
        var box=island.building();
        int x=box.minX(),y=island.entryY(),north=box.minZ(),south=box.maxZ();
        if(island.padding()<6 || box.width()<9 || box.depth()<9)
            throw new IllegalStateException("External site lacks its audited apron");
        return List.of(new Sector(List.of(new BlockPos(x-3,y,north+2),new BlockPos(x-3,y,north-2),
                        new BlockPos(x,y,north-4),new BlockPos(x-5,y,north-5))),
                new Sector(List.of(new BlockPos(x-3,y,south-2),new BlockPos(x-3,y,south+2),
                        new BlockPos(x,y,south+4),new BlockPos(x-5,y,south+5))));
    }

    private static Sector tower(ThornbornLayout.Landing frame,List<Cell> feet) {
        return new Sector(feet.stream().map(p->pos(frame.at(p.x(),p.y(),p.z()))).toList());
    }

    /** Retain all submitted slots through the draw. A blocked foot cannot change the roll
     * or collapse an empty wing into a neighbour. Fit and refund use original slot IDs. */
    static List<Sector> explicit(PerimeterLayout layout,EncounterSites sites) {
        if(!(layout instanceof FortLayout fort) || !sites.configured())
            throw new IllegalStateException("Missing audited encounter anchor");
        return sites.sectors().stream().map(group->new Sector(group.stream()
                .map(c->pos(fort.at(c.x(),c.y(),c.z()))).toList())).toList();
    }

    static boolean clearOfFortContent(PerimeterLayout layout,BlockPos foot,List<Cell> exits) {
        if(!(layout instanceof FortLayout fort))return false;
        if(exits.isEmpty())return false;
        for(int i=0;i<exits.size();i++)if(tooClose(foot,pos(exits.get(i)),i))return false;
        // Entity queries alone can miss original mobs while remote chunks are not ticking.
        for(var mob:fort.inhabitants())if(foot.distSqr(mob.pos())<9)return false;
        for(var device:fort.features())if(foot.distSqr(pos(device.pos()))<9)return false;
        return true;
    }

    static List<Sector> forLayout(PerimeterLayout layout,EncounterBudget.Config cfg) {
        if(cfg==null || cfg.role("elite")==null && cfg.garrison()==null)return List.of();
        if(layout instanceof HindLayout hind && cfg.sizeBonus()==EncounterScale.L.bonus())
            return sectors(HIND,p->pos(hind.at(p.x(),p.y(),p.z())));
        if(layout instanceof ShirazLayout palace && cfg.sizeBonus()==EncounterScale.X.bonus()){
            var anchors=new ArrayList<>(PALACE);
            if(cfg.garrison()!=null)anchors.addAll(PALACE_HIGH);
            return sectors(anchors,p->pos(palace.at(p.x(),p.y(),p.z())));
        }
        if(layout instanceof InfestedLayout infested && cfg.sizeBonus()==EncounterScale.L.bonus())
            return cfg.garrison()!=null?templeFloors(infested):sectors(INFESTED,p->pos(infested.at(p.x(),p.y(),p.z())));
        if(layout instanceof ThornbornLayout thorn && cfg.sizeBonus()==EncounterScale.X.bonus()) {
            if(cfg.garrison()!=null){
                var all=new ArrayList<Sector>();
                for(var floor:List.of(LOWER,UPPER,ROOF))for(var pair:thorn.towers())
                    all.add(tower(floor==ROOF?pair.roof():pair.main(),floor));
                return List.copyOf(all);
            }
            var root=thorn.towers().get(0);
            if(thorn.towers().size()==1)return List.of(tower(root.main(),LOWER),
                    tower(root.roof(),ROOF),tower(root.main(),UPPER));
            var next=thorn.towers().get(1);
            return List.of(tower(root.main(),LOWER),tower(next.roof(),ROOF),
                    tower(root.main(),UPPER),tower(next.main(),LOWER));
        }
        return List.of();
    }

    private static List<Sector> sectors(List<Cell> cells,java.util.function.Function<Cell,BlockPos> transform) {
        var result=new ArrayList<Sector>();
        for(int i=0;i<cells.size();i+=4)
            result.add(new Sector(cells.subList(i,i+4).stream().map(transform).toList()));
        return List.copyOf(result);
    }

    private static boolean tooClose(BlockPos foot,BlockPos door,int index) {
        return foot.distSqr(door)<(index==0?144:16);
    }

    static boolean awayFromDoors(BlockPos pos,List<PortalRecord.Site> doors) {
        if(doors.isEmpty())return false;
        for(int i=0;i<doors.size();i++) {
            var door=doors.get(i);
            if(tooClose(pos,new BlockPos(door.x(),door.y(),door.z()),i))return false;
        }
        return true;
    }

    /** Bounded room-local search after the real doors have been selected. No unchecked padding. */
    static List<Sector> forPlague(PlagueLayout layout,List<PortalRecord.Site> doors,
                                  java.util.function.Predicate<BlockPos> clear) {
        return forPlague(layout,doors,clear,4);
    }
    static List<Sector> forPlague(PlagueLayout layout,List<PortalRecord.Site> doors,
                                  java.util.function.Predicate<BlockPos> clear,int limit) {
        if(doors.isEmpty())throw new IllegalStateException("Missing final asylum entrance");
        var order=layout.rooms().stream().skip(1)
                .sorted(Comparator.<InteriorRoom>comparingInt(r->-r.bounds().width()*r.bounds().depth())).toList();
        var result=new ArrayList<Sector>();
        var occupied=new HashSet<BlockPos>();
        int probes=0;
        for(var room:order) {
            if(result.size()==limit || probes>=512)break;
            var b=room.bounds();
            int cx=b.minX()+(b.width()-1)/2,cy=b.minY()+1,cz=b.minZ()+(b.depth()-1)/2;
            var feet=new ArrayList<BlockPos>();
            search: for(int radius=0;radius<=6;radius++) {
                for(int x=-radius;x<=radius;x++)for(int z=-radius;z<=radius;z++) {
                    if(Math.max(Math.abs(x),Math.abs(z))!=radius)continue;
                    var p=new BlockPos(cx+x,cy,cz+z);
                    if(!b.contains(p.getX()-1,cy-1,p.getZ()-1) || !b.contains(p.getX()+1,cy+2,p.getZ()+1)
                            || !awayFromDoors(p,doors) || occupied.contains(p)
                            || feet.stream().anyMatch(q->p.distSqr(q)<4))continue;
                    if(room.passages().stream().anyMatch(q->Math.abs(q.x()-p.getX())<=2
                            && Math.abs(q.z()-p.getZ())<=2 && Math.abs(q.y()-p.getY())<=2))continue;
                    if(++probes>512)break search;
                    if(!clear.test(p))continue;
                    feet.add(p);
                    occupied.add(p);
                    if(feet.size()==4)break search;
                }
            }
            if(!feet.isEmpty())result.add(new Sector(feet));
        }
        return List.copyOf(result);
    }

    static boolean roomSpace(InteriorRoom room,BlockPos p){
        var b=room.bounds();
        if(!b.contains(p.getX()-1,p.getY()-1,p.getZ()-1) || !b.contains(p.getX()+1,p.getY()+2,p.getZ()+1))return false;
        return room.passages().stream().noneMatch(q->Math.abs(q.x()-p.getX())<=2
                && Math.abs(q.z()-p.getZ())<=2 && Math.abs(q.y()-p.getY())<=2);
    }

    /** One leader per real sector. A failed fit for a large mob does not consume an
     * ordinary mob's foot or cause the remainder of the formation to be discarded. */
    static List<Integer> place(List<Sector> sectors,List<String> roles,
                               java.util.function.BiPredicate<Integer,BlockPos> trySite) {
        int count=sectors.size();
        boolean[] leader=new boolean[count];
        var taken=new HashSet<BlockPos>();
        var placed=new ArrayList<Integer>();
        for(int slot=0;slot<roles.size();slot++) {
            String role=roles.get(slot);
            boolean heavy=role.equals("boss") || role.equals("elite");
            search: for(int offset=0;offset<count;offset++) {
                int area=(slot+offset)%count;
                if(heavy && leader[area])continue;
                for(var pos:sectors.get(area).feet()) {
                    if(taken.contains(pos) || !trySite.test(slot,pos))continue;
                    taken.add(pos);
                    placed.add(slot);
                    leader[area]|=heavy;
                    break search;
                }
            }
        }
        return List.copyOf(placed);
    }

    @FunctionalInterface
    interface FootprintProbe {
        boolean accepts(BlockPos cell,boolean floor,boolean body);
    }

    static boolean clearFootprint(BlockPos feet,FootprintProbe probe) {
        for(int y=-1;y<=2;y++)for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++) {
            if(!probe.accepts(feet.offset(dx,y,dz),y<0,y>=0 && dx==0 && dz==0))return false;
        }
        return true;
    }

    private static BlockPos pos(Cell cell){return new BlockPos(cell.x(),cell.y(),cell.z());}
}
