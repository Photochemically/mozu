package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import dev.expedition.bridge.domain.EncounterBudget;
import dev.expedition.bridge.domain.EncounterScale;
import dev.expedition.bridge.domain.InteriorRoom;
import net.minecraft.core.BlockPos;
import java.util.*;

/** Only for inspected, rigid WDA layouts. Columns match the rank order in EncounterScale.
 * Template-local feet, no terrain changes or searches into another room.
 * The plague asylum derives its sectors from the assembled room bounds instead of a
 * fixed table: its native graph is optional-branch, so no rigid template coordinate
 * can be pinned ahead of placement. */
final class LargeEncounterSites {
    private LargeEncounterSites() {}

    /** Hind: three fossil sections, one sector each. Feet are template-local. */
    static final List<Cell> HIND=List.of(
            new Cell(30,17,8),new Cell(70,17,21),new Cell(118,17,21),
            new Cell(34,17,12),new Cell(74,17,25),new Cell(122,17,25),
            new Cell(30,17,12),new Cell(70,17,25),new Cell(118,17,25),
            new Cell(34,17,8),new Cell(74,17,21),new Cell(122,17,21));
    /** Palace: four sectors across the three-tier main body. Feet are template-local. */
    static final List<Cell> PALACE=List.of(
            new Cell(28,34,100),new Cell(109,33,98),new Cell(33,33,45),new Cell(115,34,48),
            new Cell(28,34,95),new Cell(112,33,97),new Cell(36,33,45),new Cell(118,34,48),
            new Cell(25,34,96),new Cell(114,33,95),new Cell(31,33,47),new Cell(116,34,52),
            new Cell(31,34,92),new Cell(118,33,98),new Cell(35,33,48),new Cell(115,34,56));
    /** Infested temple: four sectors on the even floors of the rigid shell, alternating
     * west and east wings. Even floors only: odd floors rotate the template 180 degrees,
     * so a pinned foot would drift across the layout. Local shell coordinates. */
    static final List<Cell> INFESTED=List.of(
            new Cell(13,1,38),new Cell(15,1,37),new Cell(20,1,35),new Cell(23,1,33),
            new Cell(13,33,48),new Cell(14,33,37),new Cell(23,33,27),new Cell(25,33,41),
            new Cell(43,65,35),new Cell(44,65,35),new Cell(48,65,27),new Cell(49,65,28),
            new Cell(43,81,35),new Cell(44,81,35),new Cell(48,81,27),new Cell(49,81,28));
    /** Thornborn towers: main-tower lower and upper halls, then the roof chamber above.
     * The support tower under the main keeps its embedded room socket and stays clear.
     * Piece-local coordinates; the layout resolves each piece against the assembled
     * graph, so every foot follows the native rotation and relocation. */
    static final List<PieceCell> THORNBORN=List.of(
            new PieceCell("part_0_main",5,1,2),new PieceCell("part_0_main",6,1,13),
            new PieceCell("part_0_main",10,1,14),new PieceCell("part_0_main",12,1,6),
            new PieceCell("part_0_main",4,9,8),new PieceCell("part_0_main",8,9,4),
            new PieceCell("part_0_main",12,9,12),new PieceCell("part_0_main",4,9,12),
            new PieceCell("part_0_main",3,1,2),new PieceCell("part_0_main",5,1,6),
            new PieceCell("part_0_main",6,1,11),new PieceCell("part_0_main",7,1,3),
            new PieceCell("roof",5,2,6),new PieceCell("roof",6,2,11),
            new PieceCell("roof",11,2,6),new PieceCell("roof",11,2,11));

    /** A foot inside one assembled tower piece; the piece key resolves to its native frame. */
    record PieceCell(String piece,int x,int y,int z) {}

    static List<BlockPos> forLayout(PerimeterLayout layout,EncounterBudget.Config cfg) {
        if(cfg==null || cfg.role("elite")==null)return List.of();
        if(layout instanceof HindLayout hind && cfg.sizeBonus()==EncounterScale.L.bonus())
            return HIND.stream().map(p->pos(hind.at(p.x(),p.y(),p.z()))).toList();
        if(layout instanceof ShirazLayout palace && cfg.sizeBonus()==EncounterScale.X.bonus())
            return PALACE.stream().map(p->pos(palace.at(p.x(),p.y(),p.z()))).toList();
        if(layout instanceof InfestedLayout infested && cfg.sizeBonus()==EncounterScale.L.bonus())
            return INFESTED.stream().map(p->pos(infested.at(p.x(),p.y(),p.z()))).toList();
        if(layout instanceof ThornbornLayout thorn && cfg.sizeBonus()==EncounterScale.X.bonus())
            return THORNBORN.stream().map(p->thorn.at(p.piece(),p.x(),p.y(),p.z())).toList();
        return List.of();
    }

    /**
     * Plague asylum sectors come from the assembled underground rooms: the native graph
     * keeps optional branches, so no rigid template foot can be pinned. The four largest
     * rooms after the start room each contribute four feet around their center at one
     * block above the floor; the usual whole-batch preflight still verifies every foot
     * before any world write, and blocked sectors only under-fill.
     */
    static List<BlockPos> forPlague(PlagueLayout layout,EncounterBudget.Config cfg) {
        if(layout==null || cfg==null || cfg.role("elite")==null || cfg.sizeBonus()!=EncounterScale.L.bonus())
            return List.of();
        var rooms=new ArrayList<>(layout.rooms());
        if(rooms.size()<=1)return List.of();
        rooms.remove(0); // keep the player arrival in the start room clear
        var order=new ArrayList<InteriorRoom>(rooms);
        order.sort(Comparator.<InteriorRoom>comparingInt(r->-r.bounds().width()*r.bounds().depth())
                .thenComparingInt(rooms::indexOf));
        var out=new ArrayList<BlockPos>();
        for(var room:order) {
            if(out.size()>=16)break;
            var b=room.bounds();
            int cx=b.minX()+(b.width()-1)/2,cy=b.minY()+1,cz=b.minZ()+(b.depth()-1)/2;
            int[][] ring={{0,0},{1,0},{0,1},{1,1},{-1,0},{0,-1},{-1,-1},{1,-1},{-1,1}};
            int inRoom=0;
            for(var o:ring) {
                if(inRoom==4)break;
                var p=new BlockPos(cx+o[0],cy,cz+o[1]);
                boolean nearPassage=room.passages().stream().anyMatch(q->
                        Math.abs(q.x()-p.getX())<=2 && Math.abs(q.z()-p.getZ())<=2
                                && Math.abs(q.y()-p.getY())<=2);
                if(!nearPassage) {out.add(p);inRoom++;}
            }
            // A room can only lose its passage-adjacent ring feet; pad deterministically so
            // every sector always contributes exactly four feet.
            int[][] pad={{-2,-2},{2,-2},{-2,2},{2,2}};
            for(var o:pad) {
                if(inRoom==4)break;
                out.add(new BlockPos(cx+o[0],cy,cz+o[1]));inRoom++;
            }
        }
        return out;
    }

    /** Keep each rank in its intended sector, trying that sector's spare feet first.
     * If a sector is blocked, never move another leader onto an occupied leader sector. */
    static void place(List<BlockPos> positions,List<String> roles,java.util.function.BiPredicate<Integer,BlockPos> trySite) {
        int sectors=positions.size()/4;
        int[] rank=new int[sectors];
        boolean[] leader=new boolean[sectors];
        for(int slot=0;slot<roles.size();slot++) {
            String role=roles.get(slot);
            boolean heavy=role.equals("boss") || role.equals("elite");
            boolean placed=false;
            for(int offset=0;offset<sectors && !placed;offset++) {
                int area=(slot+offset)%sectors;
                if(heavy && leader[area])continue;
                while(rank[area]<4) {
                    var pos=positions.get(area+sectors*rank[area]++);
                    if(!trySite.test(slot,pos))continue;
                    leader[area]|=heavy;
                    placed=true;
                    break;
                }
            }
            if(!placed)break; // only a prefix can be charged or linked
        }
    }

    private static BlockPos pos(Cell cell){return new BlockPos(cell.x(),cell.y(),cell.z());}
}
