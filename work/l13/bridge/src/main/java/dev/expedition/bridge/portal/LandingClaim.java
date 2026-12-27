package dev.expedition.bridge.portal;

import net.minecraft.world.phys.AABB;
import java.util.*;

/**
 * Server-thread reservations during synchronous dismount and dimension callbacks.
 * A traveller can temporarily be absent from both player lists. Never retain a level after the call.
 */
final class LandingClaim implements AutoCloseable {
    private static final ThreadLocal<Map<UUID,LandingClaim>> ACTIVE=ThreadLocal.withInitial(HashMap::new);
    private final UUID player;
    private final Object level;
    private final AABB box;

    private LandingClaim(UUID player,Object level,AABB box){
        this.player=player;this.level=level;this.box=box;
    }
    static boolean moving(UUID player){return ACTIVE.get().containsKey(player);}
    static boolean permits(UUID player,Object level,AABB box){
        var claims=ACTIVE.get();
        var own=claims.get(player);
        if(own!=null)return own.level==level && own.box.equals(box);
        for(var claim:claims.values())if(claim.level==level && claim.box.intersects(box))return false;
        return true;
    }
    static LandingClaim take(UUID player,Object level,AABB box){
        if(moving(player)||!permits(player,level,box))return null;
        var claim=new LandingClaim(player,level,box);
        ACTIVE.get().put(player,claim);
        return claim;
    }
    @Override public void close(){
        var claims=ACTIVE.get();
        claims.remove(player,this);
        if(claims.isEmpty())ACTIVE.remove();
    }
}
