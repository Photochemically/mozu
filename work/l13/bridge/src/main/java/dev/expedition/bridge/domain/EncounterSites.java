package dev.expedition.bridge.domain;

import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import java.util.*;

/** Ordered, template-local feet grouped by physical sector. The empty value preserves legacy placement. */
public record EncounterSites(List<List<Cell>> sectors) {
    public static final EncounterSites NONE=new EncounterSites(List.of());
    public static final int MAX_SECTORS=4, MAX_FEET=4;

    public EncounterSites {
        if(sectors.size()>MAX_SECTORS)throw new IllegalArgumentException("Too many encounter sectors");
        sectors=sectors.stream().map(List::copyOf).toList();
        for(var group:sectors)if(group.isEmpty() || group.size()>MAX_FEET)
            throw new IllegalArgumentException("Expected 1..4 feet in an encounter sector");
    }
    public boolean configured(){return !sectors.isEmpty();}

    void validate(String target,DungeonSpec.Environment environment) {
        if(!configured())return;
        if(!target.equals("dungeons_arise:illager_fort") || environment==null
                || environment.entryMode()!=DungeonSpec.EntryMode.PERIMETER
                || (environment.surface()!=IslandPlan.Surface.GRASS && environment.surface()!=IslandPlan.Surface.ROCK))
            throw new IllegalArgumentException("No audited encounter anchor for this layout");
        // The two balconies flank the original stairs. Keep the doorway lane free and
        // never split one wing into several sectors to bypass the one-leader limit.
        var wings=new HashSet<Boolean>();
        var seen=new ArrayList<Cell>();
        for(var group:sectors) {
            boolean west=group.get(0).x()<27;
            if(!wings.add(west))throw new IllegalArgumentException("Duplicate fort encounter wing");
            for(var foot:group) {
                int inward=west?foot.x():54-foot.x();
                if(foot.y()!=12 || inward<4 || inward>20 || foot.z()<14 || foot.z()>37
                        || (foot.z()>17 && foot.z()<28))
                    throw new IllegalArgumentException("Foot outside the reviewed fort balconies");
                for(var prev:seen)if(Math.abs(foot.x()-prev.x())<2 && Math.abs(foot.z()-prev.z())<2)
                    throw new IllegalArgumentException("Overlapping encounter feet");
                seen.add(foot);
            }
        }
    }
}
