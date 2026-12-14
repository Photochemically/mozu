package dev.expedition.bridge.client;

import dev.expedition.bridge.portal.CombatCue;
import java.util.ArrayList;
import java.util.List;

/** Client clock only. Restoring a snapshot never replays an impact. */
final class CueTimeline {
    static final int BREAK_TICKS=16, FLASH_TICKS=8, STRIKE_TICKS=9, WOUND_TICKS=12;
    enum Icon { GUARDIAN, GUARDED, SEVERED, ARMOR, TOUGH, FRENZY, STRONG, SYMBIOSIS, UNLINKED, ADAPTATION, SPARK, PIXEL }
    record Badge(Icon icon,String label,int color) {}
    private static final long NEVER=-1_000_000;
    private long shattered=NEVER,hit=NEVER,struck=NEVER,wounded=NEVER;
    private long shared=NEVER,adapted=NEVER;
    private CombatCue cue=CombatCue.EMPTY;
    private List<Badge> badges=List.of();

    void update(CombatCue next,int pulse,long now) {
        if((pulse&CombatCue.BREAK)!=0 && cue.armor()>0)shattered=now;
        else if((pulse&CombatCue.ABSORB)!=0 && cue.armor()>0)hit=now;
        if((pulse&CombatCue.STRIKE)!=0 && cue.strike()!=CombatCue.Stage.NONE)struck=now;
        if(next.wounded() && !cue.wounded() && cue.tough())wounded=now;
        if(next.armor()>0)shattered=NEVER;
        if(next.activePartner()==null || !next.activePartner().equals(cue.activePartner()))shared=NEVER;
        else if((pulse&CombatCue.SHARE)!=0)shared=now;
        if(!next.adapting())adapted=NEVER;
        else if(cue.adapting() && (pulse&CombatCue.ADAPT)!=0)adapted=now;
        cue=next;
        var list=new ArrayList<Badge>(2);
        if(next.guard())list.add(new Badge(Icon.GUARDIAN,next.projecting()?"projecting":"guardian",0x68ffe6));
        if(next.protectedAlly())list.add(next.activeGuard()==null
                ?new Badge(Icon.SEVERED,"severed",0xc1c1d4):new Badge(Icon.GUARDED,"guarded",0x88fff1));
        if(next.armor()>0)list.add(new Badge(Icon.ARMOR,"armor",0xaaddff));
        if(next.tough())list.add(new Badge(Icon.TOUGH,"tough",0xff8999));
        if(next.symbiont())list.add(next.activePartner()==null
                ?new Badge(Icon.UNLINKED,"unlinked",0xb1a4c8):new Badge(Icon.SYMBIOSIS,"symbiosis",0xff8cce));
        if(next.adapting())list.add(new Badge(Icon.ADAPTATION,"adaptation",0xc6b1ff));
        switch(next.frenzy()) {
            case READY -> list.add(new Badge(Icon.FRENZY,"frenzy",0xff9854));
            case WARNING -> list.add(new Badge(Icon.FRENZY,"warning",0xffdb74));
            case ACTIVE -> list.add(new Badge(Icon.FRENZY,"raging",0xff5952));
            default -> { /* spent and unassigned have no live icon */ }
        }
        switch(next.strike()) {
            case READY -> list.add(new Badge(Icon.STRONG,"strong",0xffcf65));
            case WARNING -> list.add(new Badge(Icon.STRONG,"charging",0xffe697));
            case ACTIVE -> list.add(new Badge(Icon.STRONG,"armed",0xff9750));
            default -> {}
        }
        badges=List.copyOf(list);
    }

    CombatCue cue() { return cue; }
    List<Badge> badges() { return badges; }
    private static float progress(double time,long since,int ticks) {
        return (float)Math.max(0,Math.min(1,(time-since)/ticks));
    }
    float transfer(double t) { return progress(t,shared,10); }
    float crystal(double t) { return 1-progress(t,adapted,10); }
    float shatter(double t) { return progress(t,shattered,BREAK_TICKS); }
    float flash(double t) { return 1-progress(t,hit,FLASH_TICKS); }
    float strike(double t) { return 1-progress(t,struck,STRIKE_TICKS); }
    float heart(double t) { return 1-progress(t,wounded,WOUND_TICKS); }
    boolean finished(double t) { return badges.isEmpty() && shatter(t)>=1; }
}
