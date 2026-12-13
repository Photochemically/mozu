package dev.expedition.bridge.portal;

import java.util.UUID;

/** Only presentation data leaves the server. In particular a strike target is never sent. */
public record CombatCue(boolean guard, boolean projecting, boolean protectedAlly, UUID activeGuard,
                        int armor, Stage frenzy, Stage strike, boolean tough, boolean wounded) {
    public enum Stage { NONE, READY, WARNING, ACTIVE, SPENT }
    public static final CombatCue EMPTY=new CombatCue(false,false,false,null,0,Stage.NONE,Stage.NONE,false,false);
    public static final int ABSORB=1, BREAK=2, STRIKE=4;
    public static final int RANGE=32;

    public static CombatCue from(MechanicView.Snapshot view, boolean raging, boolean belowHalf, boolean guardianPresent) {
        var ids=view.assigned();
        boolean guard=ids.contains(MechanicState.GUARD);
        Stage frenzy=Stage.NONE;
        if(ids.contains(MechanicState.FRENZY)) {
            if(view.frenzyTriggered())frenzy=raging?Stage.ACTIVE:Stage.SPENT;
            else frenzy=view.frenzyWarned()||view.frenzyPending()?Stage.WARNING:Stage.READY;
        }
        Stage strike=!ids.contains(MechanicState.STRONG)?Stage.NONE:
                view.strongWindowOpen()?Stage.ACTIVE:view.strongCharged()?Stage.WARNING:Stage.READY;
        int armor=view.armor() && !view.armorBroken() && view.armorMax()>0 && view.armorPool()>0
                ?Math.min(100,(int)Math.ceil(100*view.armorPool()/view.armorMax())):0;
        boolean tough=view.toughMultiplier()>1;
        return new CombatCue(guard,guard && view.guardedUnitStates().stream().anyMatch(MechanicView.GuardedUnit::inRange),
                view.guarded() && guardianPresent,view.guarded() && guardianPresent && view.guardActive()?view.guardian():null,
                armor,frenzy,strike,tough,tough && belowHalf);
    }

    /** A single changed-state packet, including a blank state on leaving the radius. */
    static boolean shouldSend(CombatCue previous,CombatCue current,int pulse) {
        return !previous.equals(current) || pulse!=0;
    }

    /** One-frame effects belong to existing observers only. Never replay on re-entry. */
    static int pulses(int pending,CombatCue previous,boolean near) {
        if(!near || previous.equals(EMPTY))return 0;
        return (pending&BREAK)!=0?pending&~ABSORB:pending;
    }
}
