package dev.expedition.exchange;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import static dev.expedition.exchange.LimboBackdrop.Piece;

/** Show only the next walkable tiles. The final red tile means 'stop', never a promised route. */
final class LightPath {
    interface Probe {boolean open(int x,int y,int z);boolean fits(int x,int y,int z);}
    static List<Piece> trace(Probe probe,double dx,double dz,int reach){
        var out=new ArrayList<Piece>();
        double norm=Math.max(Math.abs(dx),Math.abs(dz));
        if(!Double.isFinite(norm) || norm<.01)return List.of();
        int y=0,lastX=0,lastZ=0;
        for(int i=1;i<=Math.min(12,reach);i++){
            int x=(int)Math.round(i*dx/norm),z=(int)Math.round(i*dz/norm);
            // No indication through a corner, solid wall or unloaded tile.
            if(x!=lastX && z!=lastZ && (!probe.open(x,y,lastZ)||!probe.open(lastX,y,z)))break;
            if(!probe.open(x,y,z))break;
            int next=y;
            if(!probe.fits(x,next,z)){
                if(!probe.fits(x,y-1,z)){
                    out.add(new Piece(LightScene.FIRE,x,y+.055f,z,.7f,.06f,.7f));
                    break;
                }
                next--;
            }
            out.add(new Piece(LightScene.GLOW,x,next+.045f,z,.36f,.04f,.36f));
            lastX=x;lastZ=z;y=next;
        }
        return out;
    }
    static List<Piece> read(ServerLevel level,BlockPos start,float yaw,int reach){
        return trace(new Probe(){
            public boolean open(int x,int y,int z){
                var p=start.offset(x,y,z);
                var c=LightSite.loaded(level,p);
                return c!=null && c.getBlockState(p).isAir() && c.getBlockState(p.above()).isAir();
            }
            public boolean fits(int x,int y,int z){
                var p=start.offset(x,y,z);
                return LightSite.stands(LightSite.loaded(level,p),p,false);
            }
        },-Math.sin(Math.toRadians(yaw)),Math.cos(Math.toRadians(yaw)),reach);
    }
}
