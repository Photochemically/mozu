package dev.expedition.bridge.domain;

import java.util.Objects;
import java.util.UUID;

/** One first summon per isolated altar. A confirmed root is not a boss defeat. */
public final class PumpkinTrigger {
    public static final int ARENA_RADIUS=16;
    public static final String BLOCK="born_in_chaos_v1:infernal_evil_pumpkin_s";
    public static final String PLAIN="born_in_chaos_v1:infernal_evil_pumpkin";
    public enum Branch {
        SIR("sir_pumpkinhead"), LORD("lord_pumpkinhead");
        public final String root;
        Branch(String name){root="born_in_chaos_v1:"+name;}
    }
    public enum State { ARMED, CLAIMED, JOINED }
    public record Claim(Branch branch,UUID entity) {
        public Claim { Objects.requireNonNull(branch); Objects.requireNonNull(entity); }
    }
    public enum Result { DENIED, RETRY, UNCERTAIN, JOINED }
    public enum Use { DENY, MINE_ONLY, SUMMON }

    /** All methods run synchronously on the owning server thread. Never retry an ambiguous insertion. */
    public interface Attempt {
        boolean checkpoint();
        boolean remove();
        boolean unchanged();
        boolean restore();
        Result insert(Claim claim);
    }
    public interface Recovery {
        boolean verifyOrRestore();
        boolean checkpoint();
    }

    private final PortalRecord.Site site;
    private final int pocket;
    private Claim claim;
    private PumpkinChain chain;
    private State state;
    // Derived from the pinned tier on every bind, including a save reload.
    private boolean sealed;
    private UUID actor;
    private boolean beforeAdmission,busy;
    private long lastAttemptTick=Long.MIN_VALUE;
    public UUID actor(){return actor;}
    public boolean beforeAdmission(){return beforeAdmission;}
    public boolean busy(){return busy;}
    public void restoreOperator(UUID player,boolean prepared){
        if(busy || actor!=null || claim==null || prepared && state!=State.CLAIMED)
            throw new IllegalArgumentException("Invalid pumpkin operator journal");
        actor=Objects.requireNonNull(player);
        beforeAdmission=prepared;
    }
    void seal(){sealed=true;}

    public PumpkinTrigger(PortalRecord.Site site,int pocket,State state,Claim claim) {
        this(site,pocket,state,claim,java.util.List.of());
    }

    public PumpkinTrigger(PortalRecord.Site site,int pocket,State state,Claim claim,java.util.List<PumpkinChain.Entry> saved) {
        this(site,pocket,state,claim,saved,PumpkinMinions.History.EMPTY);
    }

    public PumpkinTrigger(PortalRecord.Site site,int pocket,State state,Claim claim,java.util.List<PumpkinChain.Entry> saved,
                          PumpkinMinions.History history) {
        this.site=Objects.requireNonNull(site);
        this.pocket=pocket;
        this.state=Objects.requireNonNull(state);
        if((state==State.ARMED)!=(claim==null))throw new IllegalArgumentException("Inconsistent pumpkin claim");
        this.claim=claim;
        if(state==State.JOINED)chain=new PumpkinChain(claim,saved,history);
        else if(!saved.isEmpty() || !history.equals(PumpkinMinions.History.EMPTY))throw new IllegalArgumentException("Unconfirmed pumpkin phase chain");
    }

    // A boss standing on water can retry its write every tick. Reuse the immutable fixture.
    private static final DungeonSpec PILOT_SPEC=BicPilot.PUMPKIN.spec();

    public static boolean pilot(PortalRecord portal) {
        return PumpkinSite.selected(portal) || portal!=null && portal.kind()==PortalKind.EXPLORATION && portal.selection()!=null
                && portal.effectiveTier()==BicPilot.PUMPKIN.tier && PILOT_SPEC.equals(portal.selection().content());
    }

    /** The fixed dry perimeter entrance is always three blocks east of the reserved arena. */
    public boolean aligned(PortalRecord.Destination d) {
        var arrival=d.arrival();
        return pocket==d.nativePocketId() && d.dimension().equals(site.dimension())
                && d.bounds().contains(site.x(),site.y(),site.z())
                && (long)arrival.x()-site.x()==ARENA_RADIUS+3 && arrival.y()==site.y() && arrival.z()==site.z();
    }

    /** A copied or spent S block can still be mined without invoking its summon procedure. */
    public Use use(PortalRecord.Site at,Branch branch,boolean peaceful,boolean defeated) {
        if(sealed && site.equals(at))return Use.DENY;
        if(!site.equals(at) || state==State.JOINED || defeated)
            return branch==Branch.SIR?Use.MINE_ONLY:Use.DENY;
        return state==State.ARMED && !peaceful ? Use.SUMMON:Use.DENY;
    }

    public PortalRecord.Site site(){return site;}
    public int pocket(){return pocket;}
    public State state(){return state;}
    public Claim claim(){return claim;}
    public PumpkinChain chain(){return chain;}

    public boolean matches(UUID id,String type) {
        return claim!=null && claim.entity().equals(id) && claim.branch().root.equals(type);
    }

    /** Missing entity tags can block a duplicate native split but never authorize a replacement. */
    public boolean reserved(UUID id) {
        if(claim==null)return false;
        if(claim.entity().equals(id))return true;
        return chain!=null && (chain.minions().get(id)!=null || chain.entries().stream().anyMatch(e->e.entity().equals(id)));
    }

    /** Only after a world lookup of the marked, living entity in its original pocket. */
    public boolean confirm(UUID id,String type) {
        if(busy || beforeAdmission || state!=State.CLAIMED || !matches(id,type))return false;
        joined();
        return true;
    }

    private void joined() {
        state=State.JOINED;
        chain=new PumpkinChain(claim,java.util.List.of());
    }

    public Result attempt(PortalRecord.Site at,Branch branch,Attempt action) {
        return run(at,branch,null,action);
    }

    /** The server thread serializes clicks. Also exclude nested callbacks and two choices in one tick. */
    public Result attemptPlayer(PortalRecord portal,PortalRecord.Site at,Branch branch,UUID player,long tick,Attempt action){
        if(!PumpkinSite.participant(portal,player) || portal.pumpkin()!=this || !site.equals(at)
                || busy || lastAttemptTick==tick)return Result.DENIED;
        lastAttemptTick=tick;
        return run(at,branch,player,action);
    }
    private Result run(PortalRecord.Site at,Branch branch,UUID player,Attempt action){
        if(busy || sealed || state!=State.ARMED || !site.equals(at))return Result.DENIED;
        busy=true;
        try{return claimAndInsert(branch,player,action);}
        finally{busy=false;}
    }
    private Result claimAndInsert(Branch branch,UUID player,Attempt action){
        claim=new Claim(branch,UUID.randomUUID());
        actor=player;
        beforeAdmission=player!=null;
        state=State.CLAIMED;
        // Record the chosen branch and root UUID before ANY removal or entity callback.
        if(!action.checkpoint()) {
            release();
            return Result.RETRY;
        }
        if(!action.remove())return action.unchanged()?retry(action):Result.UNCERTAIN;
        // Before invoking any entity code durably close the only provably safe re-arm window.
        if(beforeAdmission){
            beforeAdmission=false;
            if(!action.checkpoint()){
                beforeAdmission=true;
                return action.restore() && action.unchanged()?retry(action):Result.UNCERTAIN;
            }
        }
        var result=action.insert(claim);
        if(result==Result.JOINED) {
            joined();
            action.checkpoint(); // Failure leaves a durable locked claim, never an armed altar.
            return Result.JOINED;
        }
        if(result==Result.RETRY && state==State.CLAIMED && action.restore() && action.unchanged())
            return retry(action);
        return Result.UNCERTAIN;
    }

    private Result retry(Attempt action) {
        release();
        action.checkpoint();
        return Result.RETRY;
    }
    /** No world search, elapsed time or empty chunk can prove that an add did not happen. */
    public boolean recoverPrepared(UUID ticket,Recovery recovery){
        if(busy || !beforeAdmission || state!=State.CLAIMED || !claim.entity().equals(ticket))return false;
        busy=true;
        try{
            if(!recovery.verifyOrRestore())return false;
            var original=claim;
            var player=actor;
            release();
            boolean saved=false;
            try{return saved=recovery.checkpoint();}
            finally{
                if(!saved){
                    state=State.CLAIMED;claim=original;actor=player;beforeAdmission=true;
                }
            }
        }finally{busy=false;}
    }
    private void release(){state=State.ARMED;claim=null;actor=null;beforeAdmission=false;}
}
