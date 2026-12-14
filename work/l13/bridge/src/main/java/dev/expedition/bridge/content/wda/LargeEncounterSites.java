package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import dev.expedition.bridge.domain.EncounterBudget;
import dev.expedition.bridge.domain.EncounterScale;
import net.minecraft.core.BlockPos;
import java.util.*;

/** Only for inspected, rigid WDA layouts. Columns match the rank order in EncounterScale.
 * Template-local feet, no terrain changes or searches into another room. */
final class LargeEncounterSites {
    private LargeEncounterSites() {}

    static final List<Cell> HIND=List.of(
            new Cell(30,17,8),new Cell(70,17,21),new Cell(118,17,21),
            new Cell(34,17,12),new Cell(74,17,25),new Cell(122,17,25),
            new Cell(30,17,12),new Cell(70,17,25),new Cell(118,17,25),
            new Cell(34,17,8),new Cell(74,17,21),new Cell(122,17,21));
    static final List<Cell> PALACE=List.of(
            new Cell(28,34,100),new Cell(109,33,98),new Cell(33,33,45),new Cell(115,34,48),
            new Cell(28,34,95),new Cell(112,33,97),new Cell(36,33,45),new Cell(118,34,48),
            new Cell(25,34,96),new Cell(114,33,95),new Cell(31,33,47),new Cell(116,34,52),
            new Cell(31,34,92),new Cell(118,33,98),new Cell(35,33,48),new Cell(115,34,56));

    static List<BlockPos> forLayout(PerimeterLayout layout,EncounterBudget.Config cfg) {
        if(cfg==null || cfg.role("elite")==null)return List.of();
        if(layout instanceof HindLayout hind && cfg.sizeBonus()==EncounterScale.L.bonus())
            return HIND.stream().map(p->pos(hind.at(p.x(),p.y(),p.z()))).toList();
        if(layout instanceof ShirazLayout palace && cfg.sizeBonus()==EncounterScale.X.bonus())
            return PALACE.stream().map(p->pos(palace.at(p.x(),p.y(),p.z()))).toList();
        return List.of();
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
