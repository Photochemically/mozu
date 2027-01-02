package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.RegionPaths.*;
import static dev.expedition.exchange.LimboBackdrop.Piece;

/** Inward broken ribs below water, upright twin chimneys in ash. No real fire, light or blocks. */
final class RegionScene {
    static List<Piece> gates(Route r,int next,boolean restored){
        boolean sea=r.kind()==Kind.SEA,alongX=r.direction()%2==0;
        String trim=sea?"prismarine_bricks":"polished_blackstone";
        String glow=sea?"sea_lantern":"shroomlight";
        var pieces=new ArrayList<Piece>();
        for(int i=0;i<3;i++){
            var p=r.point(i).subtract(r.start());
            float y=p.getY(),x=p.getX(),z=p.getZ();
            boolean current=i==next,bright=i<next || restored && i==2;
            for(int side:new int[]{-1,1}){
                float t=side*1.16f;
                float a=alongX?x:x+t,b=alongX?z+t:z;
                float h=sea?.83f:side<0?1.68f:1.06f;
                pieces.add(new Piece(trim,a,y+.05f,b,.22f,h,.22f));
                pieces.add(new Piece(current?"gold_block":bright?glow:trim,a,y+.05f+h,b,.25f,current?.46f:.21f,.25f));
                if(sea)pieces.add(new Piece(bright?glow:trim,alongX?x:x+t*.76f,y+1.45f,alongX?z+t*.76f:z,
                    alongX?.17f:.49f,.18f,alongX?.49f:.17f));
            }
            pieces.add(new Piece(current?glow:bright?"pearlescent_froglight":trim,x,y+.045f,z,
                current?.9f:.48f,.0625f,current?.9f:.48f));
            if(i<2){
                var between=r.at(i*4+2,0).subtract(r.start());
                pieces.add(new Piece(next==i+1?glow:trim,between.getX(),between.getY()+.1f,between.getZ(),.22f,.11f,.22f));
            }
        }
        return pieces;
    }
}
