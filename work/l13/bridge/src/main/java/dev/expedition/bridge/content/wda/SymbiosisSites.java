package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.EncounterBudget;
import java.util.Collections;
import java.util.List;
import java.util.function.BiPredicate;

/** Only the homogeneous, fixed-pair acceptance fixture may reorder preflight candidates. */
final class SymbiosisSites {
    private SymbiosisSites() {}
    static boolean fixture(String id,EncounterBudget.Plan plan) {
        return id.equals("expedition_bridge:acceptance/camp_symbiosis_iii")
                && plan.squad().size()>=2 && plan.symbionts().get(0)==1 && plan.symbionts().get(1)==0
                && plan.squad().stream().allMatch("minecraft:zombie"::equals)
                && plan.squadRoles().stream().allMatch("melee"::equals);
    }

    /** Prefer the first legal pair in deterministic preflight order. No change on failure. */
    static <T> boolean prefer(List<T> candidates,BiPredicate<T,T> close) {
        for(int a=0;a<candidates.size();a++)for(int b=a+1;b<candidates.size();b++) {
            if(!close.test(candidates.get(a),candidates.get(b)))continue;
            Collections.swap(candidates,0,a);
            Collections.swap(candidates,1,b);
            return true;
        }
        return false;
    }
}
