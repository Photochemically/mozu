package dev.expedition.bridge.portal;

import java.util.UUID;
import net.minecraft.core.BlockPos;

/** Do not displace a working vanilla path. A path being repeatedly rebuilt at
 * the same obstruction does not itself constitute physical progress. */
final class PursuitSample {
    enum Decision { NO_TARGET, INELIGIBLE, RANGE, COOLDOWN, IDLE, VANILLA, IDLE_REQUEST, STUCK_REQUEST, FOLLOWING, RELEASED }
    private long sampled, since;
    private UUID target;
    private BlockPos feet, goal;
    private double x,y,z;
    private Object path;
    private int index;

    Decision observe(long now,UUID player,BlockPos destination,BlockPos pos,double px,double py,double pz,
                     Object activePath,int node){
        boolean idle=activePath==null;
        if(feet==null||now-sampled!=10||!feet.equals(pos)||!player.equals(target)
                ||GarrisonPursuit.drifted(goal,destination)||idle!=(path==null)
                ||!idle&&path==activePath&&node!=index||moved(px,py,pz)){
            since=now;
            feet=pos;goal=destination;target=player;
            x=px;y=py;z=pz;
        }
        path=activePath;index=node;sampled=now;
        if(idle)return now-since>=10?Decision.IDLE_REQUEST:Decision.IDLE;
        return now-since>=40?Decision.STUCK_REQUEST:Decision.VANILLA;
    }
    private boolean moved(double px,double py,double pz){
        double dx=x-px,dy=y-py,dz=z-pz;
        return dx*dx+dy*dy+dz*dz>=0.25*0.25;
    }
    boolean current(UUID player,BlockPos destination,BlockPos pos,double px,double py,double pz,
                    Object activePath,int node){
        return feet!=null&&target.equals(player)&&feet.equals(pos)&&!moved(px,py,pz)
                &&!GarrisonPursuit.drifted(goal,destination)&&path==activePath&&index==node;
    }
    void clear(){feet=null;path=null;}
}
