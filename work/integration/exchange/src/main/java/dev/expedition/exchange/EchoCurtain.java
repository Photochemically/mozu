package dev.expedition.exchange;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Direction;
import static dev.expedition.exchange.LimboBackdrop.Piece;

/** Chalk marks and an unoccupied doorway, sent only to the person hearing the call. */
final class EchoCurtain {
    private static final String INK="blackstone",PAPER="pearlescent_froglight",
        ASH="light_gray_concrete",VIOLET="amethyst_block",GOLD="ochre_froglight";
    private final Direction forward;
    private final List<Piece> parts=new ArrayList<>();
    private EchoCurtain(Direction direction){forward=direction;}
    private void box(String block,float across,float height,float depth,float width,float tall,float length){
        int dx=forward.getStepX(),dz=forward.getStepZ();
        parts.add(new Piece(block,dx*depth-dz*across,height,dz*depth+dx*across,
            dx==0?width:length,tall,dx==0?length:width));
    }
    private void arch(float at,String light,int filled){
        for(int sign:new int[]{-1,1}){
            box(INK,.89f*sign,0,at,.17f,2.54f,.23f);
            box(light,.775f*sign,.07f,at,.048f,2.34f,.07f);
            box(ASH,.89f*sign,.02f,at,.29f,.2f,.32f);
        }
        box(INK,0,2.38f,at,1.68f,.16f,.23f);
        box(light,0,.04f,at,1.64f,.03f,.1f);
        for(int n=0;n<7;n++)box(n<filled?light:ASH,(n-3)*.2f,2.27f,at,.072f,n==6?.32f:.18f,.265f);
    }
    private void print(int n,float depth,String color){
        float x=(n%2==0?1:-1)*.17f;
        box(color,x,.046f,depth,.17f,.038f,.25f);
        box(color,x,.046f,depth-.23f,.13f,.038f,.11f);
    }
    static List<Piece> island(Direction dir,int crossed,int beat){
        var c=new EchoCurtain(dir);
        c.arch(EchoSite.LENGTH,crossed==2?GOLD:VIOLET,crossed==2?7:crossed*3);
        for(int n=1;n<=6;n++)c.print(n,.6f*n,n<=crossed*3?GOLD:n<=beat?PAPER:INK);
        for(float z:new float[]{2,4})for(float s:new float[]{-1,1})
            c.box(z<=crossed*2?GOLD:PAPER,s*.61f,.024f,z,.08f,.046f,1);
        return c.parts;
    }
    static List<Piece> shore(int page,int held){
        var c=new EchoCurtain(Direction.SOUTH);
        c.arch(0,page>=3?GOLD:PAPER,page>=3?7:Math.max(0,2*page));
        for(int i=0;i<8;i++){
            var a=i*Math.PI/4;
            c.box(i<held?GOLD:VIOLET,(float)Math.cos(a)*1.28f,.027f,(float)Math.sin(a)*1.28f,.16f,.05f,.16f);
        }
        if(page>=0 && page<3){
            float h=page==0?2:page==1?.5f:1.4f;
            for(float s:new float[]{-1,1})c.box(GOLD,s*.15f,h,0,.16f,.065f,.09f);
        }
        return c.parts;
    }
    static List<Piece> home(Direction dir,int count){
        var c=new EchoCurtain(dir);
        for(int n=0;n<Math.min(count,7);n++){
            float y=.6f+.32f*n;
            c.box(n==6?GOLD:PAPER,(n-3)*.22f,y,1.25f,.13f,.25f,.08f);
            c.box(INK,(n-3)*.22f,y+.09f,1.25f,.15f,.035f,.11f);
        }
        return c.parts;
    }
}
