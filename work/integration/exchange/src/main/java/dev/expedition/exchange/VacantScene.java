package dev.expedition.exchange;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Direction;
import static dev.expedition.exchange.LimboBackdrop.Piece;
import static dev.expedition.exchange.Vacancy.Seat;

/** A chair just above the ash, then the same outline caught in a chorus stem. */
final class VacantScene {
    private static final String INK="blackstone",BONE="bone_block",GILT="ochre_froglight",
        MILK="pearlescent_froglight",DUSK="amethyst_block",PAPER="white_concrete";
    private final List<Piece> pieces=new ArrayList<>();
    private final Direction forward;
    private VacantScene(Direction dir){forward=dir;}
    private void box(String id,float x,float y,float z,float w,float h,float d){
        int dx=forward.getStepX(),dz=forward.getStepZ();
        pieces.add(new Piece(id,dx*z-dz*x,y,dz*z+dx*x,dx==0?w:d,h,dx==0?d:w));
    }
    static List<Piece> chair(Direction dir,Seat seat,boolean turn,boolean marked){
        var c=new VacantScene(dir);
        String light=marked?GILT:MILK;
        for(int side:new int[]{-1,1}){
            float x=.43f*side;
            c.box(INK,x,.09f,2.25f,.1f,.53f,.1f);
            c.box(INK,x,.09f,3,.1f,1.76f,.1f);
            c.box(BONE,x,1.72f,3,.12f,.23f,.13f);
            c.box(DUSK,x,.11f,2.25f,.11f,.09f,.11f);
        }
        c.box(INK,0,.57f,2.63f,1,.12f,.94f);
        c.box(BONE,0,1.55f,3,.9f,.11f,.1f);
        for(int n=-3;n<=3;n++)c.box(n==0?light:INK,n*.115f,1.39f,3,.043f,.27f,.075f);
        switch(seat){
            case PLATFORM -> {
                c.box(INK,0,1.89f,3,.09f,.76f,.09f);
                c.box(INK,0,2.34f,3,.5f,.09f,.48f);
                c.box(turn?DUSK:light,0,1.98f,3,.34f,.36f,.32f);
                c.box(turn?light:PAPER,-.06f,turn?.1f:.7f,turn?1.5f:2.42f,.49f,.045f,.23f);
            }
            case BELL -> {
                c.box(BONE,0,1.04f,2.58f,.44f,.24f,.44f);
                c.box(GILT,0,.91f,2.58f,.62f,.13f,.62f);
                c.box(INK,0,.79f,2.58f,.19f,.12f,.19f);
                for(int s:new int[]{-1,1})for(int i=0;i<2;i++)
                    c.box(turn?DUSK:light,s*(.63f+i*.16f),.81f+i*.1f,2.54f,.05f,.45f-.18f*i,.1f);
            }
            case LETTER -> {
                for(int i=0;i<4;i++){
                    c.box(i%2==0?PAPER:BONE,i*.045f,.7f+i*.073f,2.53f,.47f,.07f,.45f);
                    if(i<3)c.box(INK,0,1.42f-i*.091f,2.26f,.4f-.06f*i,.026f,.04f);
                }
                if(turn)c.box(DUSK,0,1,2.53f,.16f,.08f,.16f);
                else c.box(light,0,1.05f,2.35f,.53f,.49f,.044f);
            }
        }
        return c.pieces;
    }
    static List<Piece> root(int bits,boolean turn){
        var c=new VacantScene(Direction.SOUTH);
        for(int i=0;i<3;i++){
            String color=(bits&(1<<i))!=0?(turn?GILT:MILK):DUSK;
            float y=.21f+i*.39f;
            for(int s:new int[]{-1,1}){
                c.box(color,s*.41f,y,0,.055f,.065f,.87f);
                c.box(color,0,y,s*.41f,.78f,.065f,.055f);
            }
        }
        if(turn)for(int i=-3;i<=3;i++)c.box(i==0?GILT:INK,.17f*i,1.54f,0,.065f,i==0?.48f:.23f,.065f);
        return c.pieces;
    }
}
