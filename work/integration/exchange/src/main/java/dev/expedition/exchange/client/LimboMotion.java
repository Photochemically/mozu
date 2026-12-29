package dev.expedition.exchange.client;

import dev.expedition.exchange.LimboEffect;
import dev.expedition.exchange.LimboRole;
import java.util.List;
import static dev.expedition.exchange.client.LimboShapes.*;
import static java.lang.Math.*;

/** Stateless, tick-indexed presentation. The server supplies only public cues, never future answers. */
final class LimboMotion {
    private LimboMotion(){}
    private static double ease(double t){
        t=min(1,max(0,t));
        return t*t*(3-2*t);
    }
    static int arrival(LimboRole role){
        return switch(role){
            case MOTH,HART,GUEST -> 12;
            case KNOCK,MIRROR -> 9;
            case READER,ECHO,SEAL -> 20;
            default -> 0;
        };
    }
    private static Part move(Part p,double x,double y,double z,double size,double angle,int color){
        double c=cos(angle)*size,s=sin(angle)*size;
        return new Part(color,x,y,z,
            c*p.ax()-s*p.ay(),s*p.ax()+c*p.ay(),size*p.az(),
            c*p.bx()-s*p.by(),s*p.bx()+c*p.by(),size*p.bz(),
            c*p.cx()-s*p.cy(),s*p.cx()+c*p.cy(),size*p.cz());
    }
    private static Part wing(Part p,double u){
        double s=signum(p.x()),pivot=s,angle=s*u*.9;
        double c=cos(angle),d=sin(angle);
        return new Part(p.color(),pivot+(p.x()-pivot)*c-p.z()*d,p.y()-u*4,(p.x()-pivot)*d+p.z()*c,
            p.ax()*c-p.az()*d,p.ay(),p.ax()*d+p.az()*c,
            p.bx()*c-p.bz()*d,p.by(),p.bx()*d+p.bz()*c,
            p.cx()*c-p.cz()*d,p.cy(),p.cx()*d+p.cz()*c);
    }
    static List<Part> enter(LimboRole role,int cue,int age){
        int ticks=arrival(role);
        int step=idle(role,age);
        if(ticks==0 || age>=ticks)return model(role,cue,step);
        var b=new Shape();
        double f=ease(age/(double)ticks),u=1-f;
        if(role.reader()){
            b.reader(2*PI*step/STEPS,variant(role,cue),role,f);
        }else{
            // A lit centre from the first frame. Struts fan out, antlers settle, seams draw together.
            var parts=model(role,cue,step);
            for(var p:parts){
                double side=signum(p.x()),x=p.x(),y=p.y(),z=p.z(),angle=0,size=1;
                if(role==LimboRole.MOTH){
                    b.pieces.add(wing(p,u));continue;
                }else if(role==LimboRole.HART){
                    double lag=ease(1.55*f-y/78);
                    y+=(1-lag)*(2+y*.16);
                    z-=u*(5+max(0,y-20)*.3);
                    size=.55+.45*lag;
                }else if(role==LimboRole.GUEST){
                    x+=side*u*(3+max(0,26-y)*.25);
                    y-=u*5;z-=u*abs(x)*.55;angle=-side*u*.34;
                }else{
                    // Never tap the door or separate the face during entry.
                    z-=u*7;y-=2.5*u;size=1-u*.24;
                }
                b.pieces.add(move(p,x,y,z,size,angle,p.color()));
            }
            for(int s:new int[]{-1,1}){
                double h=role==LimboRole.MOTH?5:15;
                if(role==LimboRole.GUEST){
                    for(int i=0;i<5;i++)b.rod(BONE,s*(6*u+.4),4+5*i,5,s*(3*u+.25),6+5*i,5,.14+.7*u,.5);
                }else{
                    for(int j=0;j<4;j++){
                        double a=.8*j+f*1.65,r=(role==LimboRole.HART?21:16)*(1-.35*f);
                        b.drop(role==LimboRole.KNOCK?WAX:LIGHT,s*(4+r*sin(a)),h+r*cos(a),-4+f*5,.08+u*1.24);
                    }
                }
            }
        }
        return List.copyOf(b.pieces);
    }
    static int idle(LimboRole role,int ticks){
        return (int)(ticks*(role==LimboRole.MOTH?2L:0.75))&(STEPS-1);
    }
    private static void exit(Shape b,LimboEffect fx,int cue,int age,double f){
        boolean collect=(cue&2)!=0;
        var role=fx.source();
        double mid=role==LimboRole.MOTH?5:15;
        int signal=(cue&1)==0?0:role==LimboRole.MIRROR?3:1;
        int n=0;
        for(var p:model(role,signal,idle(role,age))){
            double lag=ease((1.26*f-.26*(n%7)/6.0)),u=1-lag;
            double a=n*2.399963+f*1.7;
            n++;
            if(u<.055)continue;
            double orbit=sin(PI*lag);
            double x=collect?p.x()*u+cos(a)*4*orbit:p.x()+sin(a)*7*lag;
            double y=collect?mid+(p.y()-mid)*u+orbit*3:p.y()+lag*(6+n%9);
            double z=collect?p.z()*u+sin(a)*4*orbit+lag*4:p.z()-lag*(3+n%8);
            b.pieces.add(move(p,x,y,z,u,lag*sin(a),lag>.68?(collect?GOLD:ASH):p.color()));
        }
        if(collect){
            double pulse=sin(f*PI);
            b.drop(GOLD,0,mid,5,.35+3*pulse);
            for(int s:new int[]{-1,1})
                b.arc(LIGHT,0,mid,4,2+12*(1-f),f*PI+(s<0?PI:0),2.35,8,.15+.66*pulse);
        }else for(int i=0;i<7;i++){
            double a=i*2.4,r=3+f*9;
            b.box(i%2==0?ASH:FOG,r*cos(a),mid+f*12+r*sin(a),-2+i*.5,.65,.18+(1-f)*2,.55);
        }
    }

    // The player sees these low, disconnected marks in world space. They neither draw a path nor fill a floor.
    private static void tide(Shape b,int stage,double t){
        boolean open=stage==2,waning=stage==3;
        double wave=(1+sin(t))*.5;
        int count=open?8:6;
        for(int i=0;i<count;i++){
            double a=i*2*PI/count+(open?.12:-.1)*cos(t);
            double r=(open?42:waning?34:44)-(stage==1?12:6)*wave;
            double x=sin(a),z=cos(a),h=4+1.2*sin(t*2+i);
            if(waning){
                // Rising clusters, not a receipt. Only CRYSTAL uses a solid core in front of the player.
                double top=h+5+3*cos(t+i);
                for(int s:new int[]{-1,1}){
                    double dx=s*2.2*z,dz=-s*2.2*x;
                    b.rod(LIGHT,x*r,top+3,z*r,x*r+dx,top,z*r+dz,1,.92);
                    b.rod(FOG,x*r+dx,top,z*r+dz,x*r,top-3,z*r,.94,.84);
                }
                b.rod(POOL,x*r,1,z*r,x*r,top-2.5,z*r,.7,.72);
            }else if(open){
                // Broken raised tines outside the player's feet, with an inward-facing tip.
                for(int s:new int[]{-1,1}){
                    double dx=s*4*z,dz=-s*4*x;
                    b.rod(VEIN,x*r+dx,h,z*r+dz,x*r,h+8,z*r,2.3,1.95);
                    b.rod(RED,x*(r-1)+dx,h,z*(r-1)+dz,x*r,h+10,z*r,1.3,1.4);
                }
                b.rod(EYE,x*r,h+10,z*r,x*(r-4),h+11,z*(r-4),1.25,1.25);
            }else if(stage==1){
                for(int s:new int[]{-1,1})for(int j=0;j<2;j++){
                    double lift=h+4*j;
                    b.rod(j==0?BRASS:GOLD,x*r+s*5*z,lift,z*r-s*5*x,
                        x*(r-4),lift+3,z*(r-4),1.4,1.25);
                }
                b.box(WHITE,x*(r-5),h+10,z*(r-5),1.3,1.3,1.3);
            }else{
                for(int j=-3;j<3;j++){
                    double u=a+j*.097,v=a+(j+1)*.097;
                    b.rod(j==0?LIGHT:FOG,r*sin(u),h+cos(t+j),r*cos(u),
                        r*sin(v),h+cos(t+j+1),r*cos(v),1.34,1.25);
                }
                b.drop(FOG,x*r,h+4+wave,z*r,1.56);
            }
        }
    }
    static void rails(Shape b,double t){
        for(int s:new int[]{-1,1}){
            b.rod(ASH,s*6,-5,-14,s*6,-5,22,.8,.95);
            for(int j=0;j<4;j++){
                double z=12+j*3;
                b.box(j==0?WHITE:GOLD,s*6,11-j*1.5,z,.98+.26*sin(t-j),.65,1.8);
            }
        }
        for(int i=0;i<6;i++){
            b.box(SLATE,0,-5.5,i*6-12,17,.85,1.6);
            for(int s:new int[]{-1,1}){
                double glint=(1+cos(t*2-i*PI/3))*.5;
                b.box(i%2==0?BRASS:GOLD,s*6,-4.35,i*6-11,1,.75,.5+glint*4.8);
            }
        }
    }
    static void shadow(Shape b,double t,int cue){
        double side=cue-1,tip=side*(12.5+2.1*sin(t-.72));
        b.rod(INK,0,-6,0,side*2,-6,11,5,1.5);
        b.box(POOL,side*2,-6,14,4,1,4);
        b.rod(SLATE,side,-6,8,tip,-6,18,2,1.25);
        for(int j=-1;j<=1;j++)
            b.rod(FOG,tip,-6,18,tip+side*2+j*1.8,-6,23-abs(j),.68,.65);
    }
    private static void omen(Shape b,int cue,double f){
        double span=sin(f*PI),x=(f-.5)*35;
        if(cue==0){
            for(int i=-1;i<=1;i++){
                double z=i*3;
                b.box(BRASS,0,1,z,1+span*40,.5,.48);
            }
            for(int j=0;j<5;j++){
                double centre=x-j*5;
                b.box(j==0?GOLD:FOG,centre,7,-1,.4+3*span,1+4*span,1.5);
                b.box(SLATE,centre,2,0,2,1.4,1.8);
            }
        }else{
            for(int s:new int[]{-1,1}){
                double k=span*(7+3*sin(f*PI*2));
                b.rod(POOL,s*4,1,-6,s*(3+k),2,7,2+span,1.35);
                for(int j=-1;j<=1;j++)b.rod(FOG,s*(3+k),2,7,s*(3+k+j*2),2,9+span*5-abs(j),1,.72);
            }
        }
    }
    private static void battle(Shape b,LimboEffect fx,int cue,double f){
        double pulse=sin(PI*f),r=5+8*f;
        for(int s:new int[]{-1,1}){
            switch(fx){
                case BLOCK,COVER -> {
                    // An assisted block adds a luminous clasp joining both halves.
                    boolean aided=fx==LimboEffect.COVER;
                    int c=aided?GOLD:LIGHT;
                    double x=aided?s*(8-4*f):0;
                    b.rod(c,x,21,0,x+s*8,18,0,1.5,1);
                    b.rod(c,x+s*8,18,0,x+s*7,10,1,1.5,1);
                    b.rod(c,x+s*7,10,1,x,4,2,1.5,1);
                    b.rod(FOG,x+s*3,17,0,x+s*3,10,1,1,1);
                    if(aided){
                        b.drop(WHITE,x,14,3,1+pulse);
                        b.rod(BRASS,x,21,0,0,18,1,1.2,1.2);
                        b.rod(GOLD,x,4,2,0,8,2,1.2,1.2);
                        b.rod(LIGHT,x,14,2,0,14,3,1,1);
                    }
                }
                case PARRY,CUT -> {
                    boolean cut=fx==LimboEffect.CUT;
                    double start=-13+f*10;
                    b.rod(cut?GOLD:LIGHT,s*start,12+start*.64,1-9*f,s*(start+14),21+start*.64,-3-9*f,2.5-f,1);
                    for(int j=0;j<(cut?6:3);j++)
                        b.drop(cut?GOLD:FOG,s*(4+j*2+4*f),14+(j-2)*(1.5+f),-8*f,.7+pulse);
                    if(cue==1)b.rod(BONE,0,5,2,s*9,10,2,1,1);
                }
                case HIT -> {
                    for(int i=0;i<4;i++){
                        double a=s*(.32+i*.82);
                        b.rod(i%2==0?RED:VEIN,r*cos(a),14+r*sin(a),0,
                            (r+5)*cos(a+.18),14+(r+5)*sin(a+.18)-f*4,-2,2-f,1.25);
                    }
                }
                case EVADE -> {
                    for(int j=0;j<3;j++){
                        double x=s*(4+j*2+f*10);
                        b.rod(j==0?LIGHT:POOL,x,10-j,1,x+s*4,13-j,1,1,1);
                        b.rod(j==0?LIGHT:POOL,x,16-j,1,x+s*4,13-j,1,1,1);
                    }
                }
                case STAMP -> {
                    b.arc(GOLD,0,13,0,7+pulse*2,s*.16,s*2.83,10,.95);
                    b.rod(BONE,0,19,0,s*4,13,1,1,1);
                    b.rod(BONE,s*4,13,1,0,7,0,1,1);
                }
                default -> throw new IllegalArgumentException("not an impact");
            }
        }
    }
    private static void close(Shape b,int cue,double f){
        boolean lost=cue==3;
        int c=switch(cue){case 1->GOLD;case 2->FOG;case 3->RED;default->LIGHT;};
        // Each leaf pivots on the spine around a vertical hinge. The cover remains outside the pages.
        for(int s:new int[]{-1,1}){
            for(int j=0;j<5;j++){
                double angle=(1-f)*PI*.43+.065*j;
                double x=sin(angle),z=s*cos(angle);
                double drift=lost?f*(5+j*2):0;
                int paper=j==4?(lost?VEIN:POOL):j%2==0?BONE:WAX;
                double rad=j==4?6:5.65;
                b.pieces.add(new Part(paper,s*(.65+j*.44+rad*x+drift),12-drift*.72,rad*z*s,
                    rad*x,0,rad*z,0,j==4?9:8,0,-z*.19,0,x*.19));
                if(j==4){
                    double a=s*(.65+j*.44+drift+2*rad*x),h=12-drift*.72;
                    b.box(c,a,h,2*rad*z*s,1,18.5,1);
                    for(int k:new int[]{-1,1})
                        b.rod(c,s*(.65+j*.44+drift),h+9*k,0,a,h+9*k,2*rad*z*s,.85,.85);
                }
            }
            if(cue==2)b.drop(WHITE,s*8,15,3,1.65);
            if(lost)b.rod(VEIN,s*(2+f*12),23,1,s*(5+f*12),5,2,1,1);
        }
        if(!lost){
            b.box(INK,0,12,0,2,19,3);
            b.drop(c,0,12,13,1.4+2.5*f);
            if(cue==1)b.arc(GOLD,0,12,13,6,0,2*PI,16,.85);
        }
    }
    static List<Part> effect(LimboEffect fx,int cue,int age){
        if(age<0 || cue<0 || cue>3)throw new IllegalArgumentException("invalid frame");
        if(fx.looping)age%=fx.ticks;
        if(age>=fx.ticks)return List.of();
        var b=new Shape();
        double f=age/(double)fx.ticks;
        switch(fx){
            case MOTH_OUT,HART_OUT,GUEST_OUT,KNOCK_OUT,MIRROR_OUT -> exit(b,fx,cue,age,ease(f));
            case TIDE -> tide(b,cue,2*PI*f);
            case HUSH,CINDER,SHORE,RIM,LANDMARK,PORTENT,CANOPY,CARILLON,LEAVES,SIGNAL,THREAD,FOLIO ->
                LimboScenery.draw(b,fx,cue,f);
            case OMEN -> omen(b,cue,f);
            case CRYSTAL -> {
                for(int i=0;i<Math.min(2,Math.max(1,cue));i++){
                    double x=cue>1?4*(i==0?1:-1):0;
                    b.drop(LIGHT,x,4+9*ease(f),0,1+sin(PI*f)*2);
                    b.box(FOG,x,4+5*f,0,.6,2+7*f,.6);
                }
            }
            case CLOSE -> close(b,cue,ease(f));
            default -> battle(b,fx,cue,f);
        }
        return List.copyOf(b.pieces);
    }
}
