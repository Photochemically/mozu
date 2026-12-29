package dev.expedition.exchange.client;

import dev.expedition.exchange.LimboEffect;
import static dev.expedition.exchange.client.LimboShapes.*;
import static java.lang.Math.*;

/** Sky, boundary and site motifs. One unit on a PILLAR projection is a tenth of a block. */
final class LimboScenery {
    private LimboScenery(){}
    static void draw(Shape b,LimboEffect fx,int cue,double f){
        double t=2*PI*f;
        switch(fx){
            case HUSH,CINDER -> air(b,fx==LimboEffect.HUSH,cue,t);
            case RIM -> rim(b,cue,t);
            case SHORE,LANDMARK,PORTENT -> landmark(b,fx,cue,t);
            case CANOPY,CARILLON,LEAVES,SIGNAL,THREAD -> lintel(b,fx,cue,t);
            case FOLIO -> folio(b,cue,f);
            default -> throw new IllegalArgumentException("not scenery");
        }
    }
    // Loose horizontal ink strokes in the silent region, oblique falling ash in the other.
    // The base layer always leaves the centre and the player's feet unobstructed.
    private static void air(Shape b,boolean still,int cue,double t){
        boolean calm=cue==0,warning=cue==3;
        int count=calm?9:cue==1?18:14;
        for(int j=0;j<count;j++){
            double a=j*2*PI/count+.035*sin(t+j),s=sin(a),c=cos(a);
            double r=(calm?54:41)+3*cos(t+.7*j)+j%4;
            double x=r*s,z=r*c;
            double cycle=t/(2*PI)+j*.618034;
            cycle-=floor(cycle);
            double size=.12+.77*pow(sin(PI*cycle),2);
            int tint=calm?ASH:warning?GOLD:still?FOG:BONE;
            if(still){
                double y=9+j%5*5+sin(t+j)*3;
                double w=2+size*(calm?2:6);
                b.rod(j%3==0?tint:SLATE,x-c*w,y,z+s*w,x+c*w,y,z-s*w,size*.92,.68);
                b.rod(calm?SLATE:tint,x,y-.9,z,x,y-.9-size*3,z,.51,.51);
                if(!calm)b.rod(POOL,x-w*c*.65,y-2,z+w*s*.65,x+w*c*.65,y-2,z-w*s*.65,.48,.45);
            }else{
                double y=42-37*cycle;
                b.rod(j%2==0?tint:ASH,x,y,z,x+size*2,y-size*(calm?3:7),z-1,size,.56);
                b.box(calm?SLATE:tint,x+3,y+3,z-1,size*1.6,.33,size*1.4);
                if(!calm)b.rod(SLATE,x+1,47-y,z+1,x+2,48-y,z+2,.66,.44);
            }
        }
        if(calm)return;
        // Core has paired, hanging ribs. Flooded arms have only one row. The last ten
        // seconds before a flood use two broken gold bands instead of either silhouette.
        for(int j=0;j<6;j++){
            double a=j*PI/3+.22,s=sin(a),c=cos(a),x=s*50,z=c*50;
            double h=32+2*cos(t+j);
            if(warning){
                for(int k=0;k<2;k++)b.rod(k==0?BRASS:GOLD,x-c*5,h+3*k,z+s*5,x+c*5,h+3*k,z-s*5,1,.8);
            }else{
                int n=cue==1?2:1;
                for(int k=0;k<n;k++){
                    double u=x+4*k*c,v=z-4*k*s;
                    b.rod(still?POOL:SLATE,u,h,v,u+2*s,h+11-k*3,v+2*c,2,1.4);
                    b.box(still?FOG:WAX,u,h-1,v,1.65,.8,1.65);
                }
            }
        }
    }
    // Local +Z is ALWAYS the hazardous side. Marks hang over the edge without suggesting a bridge.
    private static void rim(Shape b,int cue,double t){
        boolean warning=cue>=2,still=(cue&1)==0;
        int color=warning?GOLD:still?LIGHT:BONE;
        for(int i:new int[]{-3,-1,1,3}){
            double x=i*6.8,h=4+sin(t+i)*.75;
            b.rod(warning?BRASS:VEIN,x,h-.8,0,x,h+5,0,1,.65);
            b.box(color,x,h+5,0,2.65,.7,.7);
            for(int k=0;k<(warning?2:1);k++){
                double y=h+k*2.7;
                if(still)b.box(color,x,y,2.4,4.6,.65,1);
                else b.rod(color,x-1.5,y+1.3,2.2,x+1.5,y-1.3,2.2,.85,.6);
            }
            if(!warning)for(int s:new int[]{-1,1})
                b.rod(RED,x+s*1.65,h+1.6,3,x,h+4.5,4.4,.87,.7);
        }
    }
    private static void lantern(Shape b,double x,double y,double z,int color){
        b.box(INK,x,y,z,3.7,5,2);
        b.box(color,x,y,z,2.1,3.4,2.4);
        b.box(BRASS,x,y+2.7,z,4.4,.62,2.6);
        b.box(WAX,x,y-2.6,z,4,.45,2.5);
    }
    private static void bell(Shape b,double x,double y,double z,double swing){
        b.rod(ASH,x,y+5,z,x+swing,y+1,z,.7,.7);
        b.box(BRASS,x+swing,y,z,3.4,3,2.6);
        b.box(GOLD,x+swing,y-1.6,z,5,.67,3.1);
        b.box(WAX,x+1.5*swing,y-2.8,z,1,1,1);
    }
    private static void page(Shape b,double x,double y,double z,int color,double fold){
        for(int s:new int[]{-1,1}){
            b.rod(color,x,y,z,x+s*3.9,y+fold,z-1,4.8,.66);
            b.box(BRASS,x+s*1.85,y+fold*.5,z,2,.48,.54);
        }
    }
    private static void threads(Shape b,double x,double y,double z,double t){
        for(int j=-1;j<=1;j++)
            b.rod(j==0?FOG:BONE,x+j*2,y+3,z,x+j*2+1.4*sin(t+j),y-3,z+.9,.65,.5);
    }
    private static void landmark(Shape b,LimboEffect fx,int cue,double t){
        // Four small emblems facing inward. They float above the sightline, independent of camera yaw.
        for(int i=0;i<4;i++){
            double a=i*PI*.5,h=31+2*sin(t+a);
            int start=b.pieces.size();
            if(fx==LimboEffect.SHORE){
                if(cue!=1)lantern(b,-4,h,0,LIGHT);
                if(cue!=2)bell(b,4,h,0,sin(t)*1.4);
                if(cue!=0)threads(b,cue==1?-4:4,h,0,t);
                b.rod(POOL,-8,h-6,0,8,h-6,0,.52,.5);
            }else if(fx==LimboEffect.LANDMARK){
                if(cue==0){
                    b.box(ASH,0,h+4,0,14,.9,1.8);
                    lantern(b,4*sin(t),h,0,GOLD);
                }else if(cue==1){
                    b.box(POOL,0,h+5,0,13,1,1);
                    for(int j=-1;j<=1;j++)
                        bell(b,4.8*j,h-abs(j)*1.7,0,1.1*sin(t+j));
                }else{
                    page(b,0,h,0,BONE,1.8+sin(t));
                    b.drop(FOG,0,h+5,0,1.48);
                }
            }else{
                if((cue&1)==0){
                    for(int j=-2;j<=2;j++){
                        double k=1+.75*sin(t+j);
                        b.box(j==0?GOLD:FOG,3*j,h,0,1.45,1.6*k,1.1);
                    }
                    b.box(SLATE,0,h-2,0,16,.8,1);
                }else{
                    threads(b,-3,h,0,t);threads(b,3,h,0,t+1.7);
                    b.rod(POOL,-5,h+3,0,5,h+3,0,.8,.8);
                }
                if(cue>=2)for(int j:new int[]{-1,1})
                    b.rod(GOLD,j*9,h+4,0,j*8,h-4,0,.9,.72);
            }
            // Quarter turns about Y keep the same handedness as the rest of the models.
            double c=cos(a),s=sin(a);
            for(int n=start;n<b.pieces.size();n++){
                Part p=b.pieces.get(n);
                double z=p.z()-43;
                b.pieces.set(n,new Part(p.color(),c*p.x()-s*z,p.y(),s*p.x()+c*z,
                    c*p.ax()-s*p.az(),p.ay(),s*p.ax()+c*p.az(),
                    c*p.bx()-s*p.bz(),p.by(),s*p.bx()+c*p.bz(),
                    c*p.cx()-s*p.cz(),p.cy(),s*p.cx()+c*p.cz()));
            }
        }
    }
    private static void lintel(Shape b,LimboEffect fx,int cue,double t){
        // Symmetric movement, well above all three lanes. Even on a successful step a seal is
        // centred, not placed over any particular lane. The train has just two stops.
        int total=fx==LimboEffect.SIGNAL?2:3;
        for(int i=0;i<total;i++){
            double x=(i-(total-1)*.5)*4.6;
            if(i<cue)b.drop(GOLD,x,1,2,1.45);
            else b.box(ASH,x,1,2,2.25,.44,.71);
        }
        for(int s:new int[]{-1,1}){
            b.rod(SLATE,0,9,-1,s*19,6,-1,1.85,1.7);
            b.rod(POOL,s*19,6,-1,s*30,1,-1,1.45,1.2);
            b.rod(BRASS,s*26,3,0,s*29,1,0,.63,.88);
            switch(fx){
                case CANOPY -> {
                    double x=s*(15+4*cos(t));
                    b.box(WAX,s*15,7,0,23,.63,1.8);
                    b.rod(ASH,x,7,0,x,4,0,.72,.6);
                    lantern(b,x,1,0,LIGHT);
                }
                case CARILLON -> {
                    for(int k=0;k<2;k++){
                        double x=s*(13+8*k);
                        bell(b,x,3-k*2,0,s*1.9*sin(t+k*.7));
                        b.arc(FOG,x,1-2*k,0,3.8+sin(t+k),PI+.38,PI-.76,6,.47);
                    }
                }
                case LEAVES -> {
                    for(int k=0;k<3;k++)
                        page(b,s*(11+7*k),3+sin(t+k)-k,0,k==1?WAX:BONE,2+sin(t+k*.8));
                }
                case SIGNAL -> {
                    // Continuous canopy ticker, not the two answer lights on the tracks below.
                    for(int k=0;k<10;k++){
                        double h=1+.85*sin(t+k*.5);
                        b.box(k%3==0?WAX:ASH,s*(10+k*1.9),1,0,1,h*2,.94);
                    }
                }
                case THREAD -> {
                    for(int k=0;k<3;k++){
                        double x=s*(10+7*k);
                        b.rod(INK,x,7-k,0,x,1-k,1,.95,.88);
                        threads(b,x,1-k,1,t+k);
                    }
                }
                default -> throw new IllegalArgumentException();
            }
        }
    }
    private static void folio(Shape b,int cue,double f){
        // One new fragment, the three bound locations, or both rare entries. Never an item drop.
        double k=sin(f*PI),y=7+f*14;
        for(int j=0;j<(cue==1?3:1);j++)
            page(b,0,y+j*2.8,0,j==0?BONE:WAX,1+3*k);
        for(int s:new int[]{-1,1}){
            b.arc(cue==0?FOG:GOLD,0,y+1,1,5+6*k,(s==-1?0:PI)+f*2,2.22,9,.72);
            if(cue==2){
                b.rod(GOLD,0,y+6,0,s*5,y+11,0,.86,.79);
                b.rod(GOLD,0,y+16,0,s*5,y+11,0,.86,.79);
            }
        }
        if(cue==2)b.drop(LIGHT,0,y+11,0,1.8);
    }
}
