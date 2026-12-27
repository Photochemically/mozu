package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.GemBudget;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PocketReleaseTest {
    @Test void exactlyOneReviewedSettlementProfileAndNoTrialFeatures(){
        var approved=new GemBudget.Rules(15,true);
        var profile=new TechSupplyPilot.Profiles(null,null,approved,true);
        assertTrue(TechSupplyPilot.tierOnly(profile,1));
        assertFalse(TechSupplyPilot.tierOnly(null,1));
        assertFalse(TechSupplyPilot.tierOnly(profile,2));
        assertFalse(TechSupplyPilot.tierOnly(new TechSupplyPilot.Profiles(null,null,approved,false),1));
        assertFalse(TechSupplyPilot.tierOnly(new TechSupplyPilot.Profiles(null,null,approved,true,null,true),1));
        for(int n=10;n<=25;n++)if(n!=15)
            assertFalse(TechSupplyPilot.tierOnly(new TechSupplyPilot.Profiles(null,null,new GemBudget.Rules(n,true),true),1));
    }
}
