package dev.expedition.exchange.client;

import static java.lang.Math.*;
import static dev.expedition.exchange.client.LimboShapes.*;

/** A walking iron lantern. The ribs swing open, exposing a second, red-hot wick. */
final class LightShape {
    private static final int IRON=0x25202c, SEAM=0x4e4453, BRONZE=0xa3653c, GLASS=0xffb34c,
        MILK=0xfff6c7, COAL=0x170e1a, RED=0xff4236;
    private static final Part[][] CACHE=new Part[10*32][];
    static Part[] body(int signal,int tick){
        int slot=Math.floorMod(tick,32);
        int key=32*max(0,min(9,signal))+slot;
        if(CACHE[key]==null)CACHE[key]=build(key/32,slot);
        return CACHE[key];
    }
    private static Part[] build(int pose,int frame){
        int state=pose%5;
        boolean hot=pose>=5,wind=state==1,rush=state==2,open=state==3,turn=state==4;
        double t=frame*PI/16,b=.035*sin(t),h=1.42+b+(open?-.23:wind?.08:0);
        int fire=hot?RED:GLASS;
        var s=new Shape();
        // Suspended taper, feet and a ragged skirt of hanging iron strips.
        for(int i=0;i<10;i++){
            double a=PI*i/5, u=cos(a),v=sin(a);
            s.rod(i%2==0?IRON:SEAM,u*.27,h-.23,v*.27,u*.47,.16+.08*cos(t+a)+.05*(i%3),
                v*.47-(rush?.47:0),.158,.085);
        }
        s.box(COAL,0,h-.03,0,.52,.62,.49);
        s.box(BRONZE,0,h-.32,0,.74,.09,.62);
        s.box(fire,0,h,.265,.145,.48,.08);
        s.box(MILK,0,h+.07,.31,.055,.15,.02);
        for(int sign:new int[]{-1,1}){
            double spread=turn?.76:rush?.55:open?.28:.36;
            double edge=sign*(.35+spread+.045*sin(t+sign));
            double y=h+(wind?.45:open?-.32:.1);
            s.rod(IRON,sign*.23,h+.16,0,edge,y,-.09,.205,.22);
            s.rod(BRONZE,edge,y,-.09,edge+sign*.05,y-.5,rush?.63:.2,.105,.115);
            s.box(COAL,edge,y-.55,rush?.64:.2,.21,.19,.21);
            for(int i=0;i<3;i++)s.rod(i==1?BRONZE:SEAM,edge+(i-1)*.07,y-.6,rush?.65:.22,
                edge+(i-1)*.10,y-.78,rush?.84:.34,.048,.06);
            // Hinged shutters around the chest.
            for(int i=0;i<3;i++){
                double f=open||turn?.65:.30;
                s.rod(i==0?BRONZE:SEAM,sign*.35,h+.13-i*.145,.07,sign*f,h+.07-i*.145,.38,.054,.085);
            }
        }
        double top=h+.66;
        s.box(COAL,0,top,0,.73,.61,.63);
        s.box(BRONZE,0,top-.29,0,.83,.08,.76);
        for(int i=-1;i<=1;i++){
            s.box(fire,i*.207,top,.33,.17,.42,.049);
            s.box(i==0?MILK:IRON,i*.207,top+.04,.36,.095,.155,.022);
        }
        s.box(IRON,0,top+.29,0,.93,.105,.81);
        s.box(SEAM,0,top+.39,0,.58,.10,.56);
        s.arc(BRONZE,0,top+.44,0,.15,0,PI,7,.048);
        for(int i=0;i<(hot?7:3);i++){
            double a=t+i*2*PI/(hot?7:3),r=turn?1.24:.66;
            s.box(i%2==0?MILK:fire,r*cos(a),h+.33*sin(2*a),r*sin(a),.055,.105,.055);
        }
        return s.pieces.toArray(Part[]::new);
    }
}
