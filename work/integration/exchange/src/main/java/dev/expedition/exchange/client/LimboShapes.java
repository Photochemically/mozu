package dev.expedition.exchange.client;

import dev.expedition.exchange.LimboRole;
import java.util.ArrayList;
import java.util.List;
import static java.lang.Math.*;

/** Volumes in local space, +Y up, +Z towards the observer. No game objects or render state retained. */
public final class LimboShapes {
    private LimboShapes(){}
    public static final int STEPS=32;
    static final int INK=0x1c1922, PITCH=0x110f16, SLATE=0x413847, ASH=0x76636a,
        POOL=0x244654, FOG=0x529897, LIGHT=0xaaf2df, WHITE=0xfff6da,
        BONE=0xdfceb4, WAX=0xa48978, BRASS=0xb76a3f, GOLD=0xffc466,
        VEIN=0x5c1d33, RED=0xbb2e45, EYE=0xff6262;
    // Centre and half-axes. Each part is a closed, oriented prism, including the thin wing ribs.
    public record Part(int color,double x,double y,double z,double ax,double ay,double az,
                       double bx,double by,double bz,double cx,double cy,double cz) {}
    static final class Shape {
        final List<Part> pieces=new ArrayList<>(80);
        void box(int c,double x,double y,double z,double w,double h,double d){
            pieces.add(new Part(c,x,y,z,w/2,0,0,0,h/2,0,0,0,d/2));
        }
        void rod(int c,double x,double y,double z,double u,double v,double w,double width,double depth){
            double a=u-x,b=v-y,k=w-z,r=hypot(a,b),length=hypot(r,k);
            if(length<1.e-5)throw new IllegalArgumentException("empty segment");
            double nx=r<1.e-6?1:b/r,ny=r<1.e-6?0:-a/r;
            pieces.add(new Part(c,(x+u)/2,(y+v)/2,(z+w)/2,nx*width/2,ny*width/2,0,
                a/2,b/2,k/2,ny*k/length*depth/2,-nx*k/length*depth/2,r/length*depth/2));
        }
        void arc(int c,double x,double y,double z,double radius,double angle,double sweep,int n,double size){
            for(int i=0;i<n;i++){
                double a=angle+sweep*i/n,b=angle+sweep*(i+1)/n;
                rod(c,x+radius*cos(a),y+radius*sin(a),z,x+radius*cos(b),y+radius*sin(b),z,size,size);
            }
        }
        void drop(int c,double x,double y,double z,double s){
            rod(c,x-s*.5,y-s*.5,z,x+s*.5,y+s*.5,z,s*1.42,s);
            box(WHITE,x,y,z+s*.55,s*.47,s*.47,s*.28);
        }
        // Two pairs of fan-shaped wings with a brass leading edge and blind spots below.
        void moth(double t){
            double beat=sin(t),rise=cos(t);
            box(INK,0,4,0,3.2,8,3.1);
            box(POOL,0,7,0,4,3.2,3.8);
            box(GOLD,0,3.8,1.6,1.3,6.5,1.1);
            drop(LIGHT,0,.25,0,1.6);
            for(int s:new int[]{-1,1}){
                rod(BRASS,s,8,0,s*4,13,1,.54,.54);
                box(WHITE,s*4,13,1,1.2,1.3,1.1);
                box(WHITE,s*1.25,7.3,1.95,1.2,.75,.6);
                double fold=.84+.14*rise;
                for(int j=0;j<5;j++){
                    double reach=(18-1.7*j)*fold,tipZ=beat*(reach-1)*.65-j*.35;
                    double end=16-j*3.4+3*rise;
                    rod(j==0?WAX:j==4?POOL:BONE,s*1.1,5.8,0,s*reach,end,tipZ,2.6,1.3);
                    rod(j==0?GOLD:SLATE,s*reach*.8,end*.8+1.1,tipZ*.8+.68,s*reach,end,tipZ+.64,1.45,.6);
                    if(j==2)drop(FOG,s*reach*.7,end*.7+1.6,tipZ*.7+1.3,2.1);
                }
                for(int j=0;j<3;j++)
                    rod(j==1?VEIN:SLATE,s*2,4-j,0,s*(13-j*2.7),-1-j*3+rise,beat*4-1,3.2,1.6);
                rod(BRASS,s*2,3,1,s*7,-8+rise,beat*4,.75,.85);
            }
        }
        void hart(double t){
            double nod=sin(t)*.8;
            box(SLATE,0,13,-4,8,8,14);
            box(INK,0,14,-8,8.4,8,7);
            rod(ASH,0,13,-11,0,12,-15,2,2);
            rod(POOL,0,13,1,0,21+nod,5,6,6);
            box(WAX,0,21+nod,6,7,7.6,6);
            box(BONE,0,20.6+nod,9,5.2,6,2.6);
            box(BONE,0,18.3+nod,10,3.7,4.4,3.6);
            box(PITCH,0,16.8+nod,11,3.1,1.45,2.6);
            box(LIGHT,0,22+nod,10.45,.82,4,.55);
            for(int s:new int[]{-1,1}){
                for(int j=0;j<2;j++){
                    double z=j==0?.8:-9;
                    rod(j==0?ASH:SLATE,s*2.6,13,z,s*3.3,6,z+(j==0?-.7:-2.3),2.3,2.5);
                    rod(POOL,s*3.3,6,z+(j==0?-.7:-2.3),s*3.3,1,z,1.45,1.65);
                    box(WAX,s*3.3,.8,z,1.75,1.6,2.35);
                }
                rod(ASH,3*s,22+nod,6,8*s,24+nod,4,2.2,1.6);
                box(INK,s*2.6,21.3+nod,9.72,2.6,1.75,1.25);
                box(LIGHT,s*2.8,21.4+nod,10.45,1.4,.85,.4);
                rod(FOG,s*2,24+nod,5,s*7,29+nod,4,1.7,1.7);
                rod(LIGHT,s*6.7,28.8+nod,4,s*12,31+nod,2,1.35,1.35);
                rod(FOG,s*11.7,31+nod,2,s*13,35+nod,1,1.1,1.1);
                rod(LIGHT,s*6,28+nod,4,s*5,35+nod,5,1,1);
                rod(BONE,s*8.5,29.5+nod,3.5,s*9,34+nod,6,.82,.82);
                rod(BRASS,s*11,31+nod,2.6,s*(11+.6*sin(t)),27+nod,3,.4,.4);
                drop(GOLD,s*(11+.6*sin(t)),26.6+nod,3,1.25);
            }
            box(BRASS,0,12,6,3,3,2.5);
            box(GOLD,0,10.75,6,4,.8,3);
            drop(LIGHT,.65*sin(t),9.5,6,1.1);
        }
        void mantle(double t,int trim){
            box(INK,0,15,-1,10,9,6);
            box(SLATE,0,19,-.5,13,3,6.5);
            for(int j=-3;j<=3;j++){
                double depth=3-abs(j)*.92,tip=2.5+sin(t+j)*1.25+abs(j%2)*3;
                rod((j&1)==0?INK:SLATE,j*1.4,17,depth*.6,j*2.3,tip,depth+sin(t+j)*1.4,2.5,2.8);
                rod(j==0?trim:PITCH,j*1.4,16,-3,j*2.25,tip-.7,-3.4+sin(t+j),2.55,1.95);
            }
        }
        void guest(double t){
            mantle(t,FOG);
            box(INK,0,24,0,8,9,7);
            for(int s:new int[]{-1,1}){
                rod(SLATE,s*3,28,0,s*5,19,-1,2.6,7.6);
                rod(POOL,s*5,19,1,s*(10+sin(t)),6,4,2.6,3.5);
                box(WAX,s*(10+sin(t)),5,4,1.6,3,1.6);
                box(LIGHT,s*2.3,24,3.6,.9,1.7,.45);
            }
            for(int j=0;j<9;j++){
                double x=sin(j*2+t)*.6;
                box(j%3==0?WHITE:FOG,x,27-j*2.6,4,.82,2.7,1);
                if(j%2==0)rod(WAX,x-1.7,26-j*2.6,4.7,x+1.7,27-j*2.6,4.7,.46,.5);
            }
            drop(LIGHT,0,16,4.7,2.2);
        }
        void borrower(double t,int lane){
            // The bright hand points along the occupied lane, never towards the answer lane.
            double tilt=lane-1;
            box(INK,0,15,-1,5,15,5);
            box(SLATE,0,22,0,12,2,5);
            box(PITCH,tilt,26,0,5.4,6,5.4);
            box(BONE,tilt,26,3,4,1,1);
            box(LIGHT,tilt,26,3.6,1,1,.35);
            for(int s:new int[]{-1,1}){
                double reach=tilt==s?1:0;
                rod(SLATE,s,10,0,s*4,1,s*3,1.7,1.7);
                rod(INK,5*s,22,0,s*(9+reach*2),14+reach*7,1,2,2);
                double x=s*(8+reach*8),y=9+reach*13+sin(t);
                rod(WAX,s*(9+reach*2),14+reach*7,1,x,y,5,1.2,1.3);
                for(int f=-1;f<=1;f++)
                    rod(reach>0?WHITE:FOG,x,y,5,x+reach*3*s,y+f-reach*2+3*reach,7, .63,.63);
                for(int j=0;j<4;j++)rod(POOL,3*s,18-j*3,-2,s*(9-j),14-j*3+sin(t),-5,.8,.9);
            }
            drop(GOLD,0,18,2,2.5);
        }
        void knock(double t,int cue){
            mantle(t,BRASS);
            box(PITCH,0,21,-1,11,13,5);
            box(VEIN,0,23,2,9,10,2);
            box(INK,0,23,3.2,6.6,9,1.2);
            box(WAX,0,29,0,14,2.2,7);
            box(cue==1?WHITE:GOLD,0,22,4,1,5,1);
            for(int s:new int[]{-1,1}){
                box(ASH,s*5.5,20,1,2.2,16,5);
                box(BRASS,s*5.5,26,4,2.4,.9,1);
                double z=cue==1?5:10;
                double x=cue==1?4:9;
                rod(INK,s*6,17,0,s*11,12,6,3.5,4);
                rod(ASH,s*11,12,6,s*x,19,z,2.9,3);
                box(WAX,s*x,20,z,5,4,3);
                for(int f=0;f<3;f++){
                    box(BONE,s*(x+f*1.55-1.5),23,z,1.2,5-f*.65,1.6);
                    box(BRASS,s*(x+f*1.55-1.5),23,z+.92,1.3,.65,.32);
                }
                if(cue==1)arc(GOLD,0,22,6.8,8,(s<0?PI:0)-.75,1.5,6,.58);
            }
        }
        void mirror(double t,int cue){
            mantle(t,VEIN);
            box(PITCH,0,23,0,9,10,7);
            eye(0,23,3.4,1,RED,true);
            for(int s:new int[]{-1,1}){
                double x=s*(2.5+cue*2.2),y=24-cue*.9+sin(t)*.45;
                rod(ASH,6*s,18,0,10*s,12,4,3.5,3);
                rod(BONE,10*s,12,4,x,y-4,6,1.7,1.8);
                box(BONE,x,y,6,4.9,9,2.1);
                box(WAX,x-s*.8,y-5,6,3.3,2.3,2);
                box(INK,x,y+1,7.2,3,1,.55);
                box(LIGHT,x+s*.3,y+1,7.55,1.1,.85,.3);
                box(VEIN,x-s*.6,y-.75,7.22,.68,2.5,.6);
                for(int j=0;j<3;j++)box(ASH,x+s*(j-1),y-4,7.4,.7,2.8-j*.37,.8);
            }
        }
        void eye(double x,double y,double z,double k,int glow,boolean open){
            box(PITCH,x,y,z,9*k,5*k,2.6*k);
            for(int s:new int[]{-1,1}){
                box(ASH,x+s*4.9*k,y,z,1.25*k,2.6*k,2*k);
                box(BONE,x,y+s*2.3*k,z+1.5*k,5.7*k,.9*k,1.3*k);
                rod(BONE,x+s*4.8*k,y,z+1.6*k,x+s*2.6*k,y+2.4*k,z+1.6*k,.82*k,k);
                rod(WAX,x+s*4.8*k,y,z+1.6*k,x+s*2.6*k,y-2.4*k,z+1.6*k,.82*k,k);
            }
            box(glow,x,y,z+1.5*k,7.5*k,(open?2.7:.65)*k,k);
            if(open){
                box(WHITE,x,y,z+2*k,3.5*k,3.7*k,.7*k);
                box(PITCH,x,y,z+2.5*k,1.45*k,4.35*k,.68*k);
                box(WHITE,x+.75*k,y+1.1*k,z+3*k,.72*k,.72*k,.5*k);
            }
        }
        // The unbroken spine is fixed. Loose leaves fan out in the second act, then form a crown.
        void reader(double t,int act,LimboRole role,double f){
            int edge=role==LimboRole.SEAL?GOLD:role==LimboRole.ECHO?LIGHT:BONE;
            int pen=role==LimboRole.ECHO?FOG:RED;
            double wave=sin(t);
            box(PITCH,0,13,-1,7,20,6);
            box(VEIN,0,13,2,4,18,2);
            box(edge,0,11,3,.85,15,.85);
            for(int s:new int[]{-1,1}){
                rod(BRASS,0,23,0,7*s,29,-1,1,3);
                rod(INK,0,21,0,6*s,26,-1,3.5,4);
                rod(edge,0,21,2,6*s,26,1,1,1);
                rod(SLATE,2*s,6,0,9*s,19,-2,3.4,5);
                for(int j=0;j<4;j++){
                    double bend=wave*.8+sin(j+t)*.5;
                    double fold=(1-f)*(1-.12*j);
                    double x=s*(13+j*1.3+act*1.7+bend)*(1-.73*fold),y=9+j*4.35+act*1.3+bend+6*fold;
                    double z=-5+2*j+.6*cos(t+j)+10*fold;
                    rod(j%2==0?INK:SLATE,s*3,5+j*3,-2,x,y,z,3.35,2);
                    rod(j==1?pen:edge,s*3,6+j*3,-.8,x,y+1.4,z+1,1,1);
                    rod(j%2==0?VEIN:BRASS,x,y,z,x-s*1.4,y-3,z,1.6,1.6);
                    if(act>0)rod(edge,x+s*1.7,y+.6,z,x+s*1.5,y+3.5+wave,z+act,1.2,.9);
                }
                if(act>=2){
                    // Opposite leaves swap places at the loop seam, never snapping back.
                    double radius=5+10*f;
                    arc(BRASS,0,17,-5,radius,t*.5+(s<0?PI:0)-.15,.4+1.92*f,13,.82);
                    for(int j=0;j<3;j++){
                        double a=t*.5+.95*j;
                        drop(j==0?WHITE:GOLD,s*radius*cos(a),17+s*radius*sin(a),-4,1.3);
                    }
                }
            }
            eye(0,17,4,1.58,act>=2?EYE:pen,true);
            drop(edge,0,3.5+wave,3.6,2.35);
            drop(act>=2?EYE:LIGHT,0,27+wave,0,1.8);
        }
        void strike(double t,int cue,boolean reflected){
            // A separate silhouette for the harmless reflection even with the colour muted.
            if(reflected){
                double w=13+.46*sin(t);
                for(int s:new int[]{-1,1}){
                    for(int k:new int[]{-1,1}){
                        rod(POOL,s*w,14,0,0,14+k*14,0,2.25,2.5);
                        rod(LIGHT,s*w,14,1.3,0,14+k*14,1.3,.82,.9);
                    }
                    drop(LIGHT,s*(w+1.8),14,1,1.7);
                    drop(FOG,0,14+s*9.2,0,1.55);
                }
                eye(0,14,1.6,1.28,LIGHT,true);
                return;
            }
            int hue=cue==3?EYE:RED;
            double radius=11-cue*.92,open=cue*.45;
            for(int s:new int[]{-1,1}){
                arc(VEIN,0,14,0,radius,s*.16,s*2.78,11,2.4);
                arc(hue,0,14,1,radius,s*.16,s*2.78,11,.86);
                rod(INK,s*6,14,-1,s*(14-open),14,-1,3,2);
                rod(BONE,0,14+s*6,0,0,14+s*(15-open),0,1.6,1.6);
                for(int j=-1;j<=1;j++){
                    double a=j*.55+.15*sin(t);
                    double r=radius+2;
                    rod(hue,s*r*cos(a),14+r*sin(a),2,s*(r+2.7)*cos(a),14+(r+2.7)*sin(a),3,.95,.95);
                }
            }
            eye(0,14,1.6,1.37,hue,true);
        }
        void train(double t){
            box(INK,0,14,0,19,18,17);
            box(ASH,0,23,0,21,2,18);
            box(POOL,0,18,8.7,17,7,1);
            box(BRASS,0,14,9.2,19,1.25,1);
            box(SLATE,0,8,9,21,2,2);
            for(int i=-1;i<=1;i++){
                box(INK,i*5.7,18,9.4,.9,7,1);
                for(int s:new int[]{-1,1})box(FOG,s*9.6,18,i*5,1,5,3.7);
            }
            for(int s:new int[]{-1,1}){
                for(int j=0;j<2;j++)box(SLATE,6*s,4,j*11-5,3,5,4);
                box(BRASS,6*s,11,9.3,4,4,2);
                box(WHITE,6*s,11,10.6,3,3,1);
                box(GOLD,6*s,11,11.2,3.5+sin(t),.65,.5);
            }
            drop(GOLD,0,21,10,2);
        }
        void emblem(double t,LimboRole role,int cue){
            if(role==LimboRole.PILLAR || role==LimboRole.LANE){
                boolean lane=role==LimboRole.LANE;
                box(PITCH,0,12,0,5,24,5);
                box(SLATE,0,1,0,8,2,8);
                for(int s:new int[]{-1,1}){
                    box(ASH,2.4*s,13,2,.7,21,.9);
                    box(VEIN,0,12+s*9,0,6,1.2,6);
                }
                if(!lane){
                    for(int j=0;j<=cue;j++)box(BONE,0,9+j*1.5,2.6,2.5,.8,.5);
                    drop(RED,0,18+sin(t)*.42,2.8,2.2);
                }
            }else{
                boolean shadow=role==LimboRole.SHADOW;
                int c=role==LimboRole.STAR?GOLD:shadow?RED:LIGHT;
                for(int s:new int[]{-1,1}){
                    rod(BRASS,0,17,-1,6*s,10,0,1,1);
                    rod(ASH,6*s,10,0,0,3,-1,1,1);
                    if(role==LimboRole.STAR)rod(GOLD,0,10,0,9*s,10,0,1,1);
                }
                if(shadow)eye(0,10,1,.7,c,true);
                else if(role==LimboRole.RELIC){
                    box(WAX,0,10,0,5,6,4);
                    box(GOLD,0,7,0,7,1,6);
                    drop(WHITE,sin(t),5,0,1.15);
                }else drop(c,0,10+sin(t),1,3.5);
            }
        }
    }

    /** Only the server chooses the signal. Local motion never changes an answer or a beat. */
    static int variant(LimboRole role,int cue){
        return switch(role){
            case READER,ECHO,SEAL,BORROWER -> min(2,cue);
            case KNOCK -> cue==1?1:0;
            case PILLAR,MIRROR,STRIKE -> cue;
            default -> 0;
        };
    }
    public static List<Part> model(LimboRole role,int cue,int step){
        if(cue<0 || cue>3)throw new IllegalArgumentException("unknown cue");
        var b=new Shape();
        double t=2*PI*floorMod(step,STEPS)/STEPS;
        int v=variant(role,cue);
        switch(role){
            case MOTH -> b.moth(t);
            case HART -> b.hart(t);
            case GUEST -> b.guest(t);
            case KNOCK -> b.knock(t,v);
            case MIRROR -> b.mirror(t,v);
            case BORROWER -> {b.borrower(t,v);LimboMotion.shadow(b,t,v);}
            case TRAIN -> {b.train(t);LimboMotion.rails(b,t);}
            case READER,ECHO,SEAL -> b.reader(t,v,role,1);
            case STRIKE,REFLECTION -> b.strike(t,v,role==LimboRole.REFLECTION);
            case PILLAR,LANE,RELIC,STAR,SHADOW,SIGNS -> b.emblem(t,role,v);
        }
        return List.copyOf(b.pieces);
    }
}
