package dev.expedition.bridge.content.wda;

import java.util.function.BooleanSupplier;

/** The permission lives for one synchronous call to the original spawner predicate. */
public final class CagePredicate {
    private static final ThreadLocal<CagePredicate> ACTIVE=new ThreadLocal<>();
    private final Object level;
    private final String entity;
    private final int x,y,z;
    private final BooleanSupplier limit;
    private final boolean strict;
    private boolean used,adapted,full,checked;

    CagePredicate(Object level,String entity,int x,int y,int z,BooleanSupplier limit) {
        this(level,entity,x,y,z,limit,false);
    }
    CagePredicate(Object level,String entity,int x,int y,int z,BooleanSupplier limit,boolean strict) {
        this.strict=strict;
        this.level=level;this.entity=entity;this.x=x;this.y=y;this.z=z;this.limit=limit;
    }
    private boolean capped(){
        if(!checked){full=limit.getAsBoolean();checked=true;}
        return full;
    }

    public boolean adapted(){return adapted;}
    public boolean full(){return full;}

    public static boolean evaluate(CagePredicate call,BooleanSupplier original) {
        var outer=ACTIVE.get();
        if(call==null && outer==null)return original.getAsBoolean();
        ACTIVE.set(call);
        try {
            boolean allowed=original.getAsBoolean();
            // A Forge ALLOW or another earlier return may skip BiC's dimension predicate.
            return allowed && (call==null || !call.strict || !call.capped());
        }
        finally {if(outer==null)ACTIVE.remove();else ACTIVE.set(outer);}
    }

    /** No permission may escape the registration predicate into Forge event callbacks. */
    public static void beforeEvent() {
        var call=ACTIVE.get();
        if(call!=null)call.used=true;
    }

    /** Only reached after the actual BiC gamerule, brightness and exclusion checks. */
    public static boolean adapt(Object level,String entity,double x,double y,double z) {
        var call=ACTIVE.get();
        if(call==null || call.used || call.level!=level || !call.entity.equals(entity)
                || x!=call.x || y!=call.y || z!=call.z)return false;
        call.used=true;
        call.adapted=!call.capped();
        return call.adapted;
    }
}
