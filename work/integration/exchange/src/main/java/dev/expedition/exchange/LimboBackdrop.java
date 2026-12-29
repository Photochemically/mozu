package dev.expedition.exchange;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import static dev.expedition.exchange.LimboArchive.Site;

/** An open diorama beyond the three lanes. No floor or navigable path is implied by the scenery. */
final class LimboBackdrop {
    private static final String RIB="polished_deepslate",VOID="tinted_glass",GOLD="ochre_froglight",
        LIGHT="pearlescent_froglight",INK="blackstone",PAGE="bookshelf",FOG="light_gray_stained_glass";
    record Piece(String block,float x,float y,float z,float w,float h,float d){
        // Minecraft yaw turns +Z towards -X. Keep the block's lower centre on its local anchor.
        CompoundTag metadata(float yaw){
            var tag=new CompoundTag();
            var state=new CompoundTag();
            state.putString("Name","minecraft:"+block);
            tag.put("block_state",state);
            var light=new CompoundTag();
            light.putInt("block",13);light.putInt("sky",13);tag.put("brightness",light);
            float c=(float)Math.cos(Math.toRadians(yaw)),s=(float)Math.sin(Math.toRadians(yaw));
            var matrix=new ListTag();
            for(float e:new float[]{
                c*w,0,-s*d,(-c*w+s*d)/2,
                0,h,0,0,
                s*w,0,c*d,(-s*w-c*d)/2,
                0,0,0,1
            })matrix.add(FloatTag.valueOf(e));
            tag.put("transformation",matrix);
            return tag;
        }
        double worldX(float yaw){double a=Math.toRadians(yaw);return x*Math.cos(a)-z*Math.sin(a);}
        double worldZ(float yaw){double a=Math.toRadians(yaw);return x*Math.sin(a)+z*Math.cos(a);}
    }
    static List<Piece> build(Site site){
        var parts=new ArrayList<Piece>();
        switch(site){
            case PLATFORM,TRAIN -> {
                boolean last=site==Site.TRAIN;
                for(int side:new int[]{-1,1}){
                    parts.add(new Piece(RIB,side*6,-1,6,0.28f,5.3f,0.28f));
                    parts.add(new Piece(last?VOID:RIB,0,4.1f,7+side*0.8f,13,0.22f,1.6f));
                    parts.add(new Piece(INK,0,0.18f,7+side*0.5f,15,0.1f,0.12f));
                }
                for(int i=-1;i<=1;i++){
                    parts.add(new Piece(last?LIGHT:GOLD,4*i,3.8f,6,1.8f,0.12f,0.5f));
                    parts.add(new Piece(last?INK:FOG,4*i,1.1f,8,3.8f,2.15f,0.15f));
                    if(last)parts.add(new Piece(FOG,4*i,1.9f,7.87f,2.7f,0.85f,0.12f));
                }
            }
            case BELFRY -> {
                for(int i=-3;i<=3;i+=2){
                    parts.add(new Piece(RIB,i*2,0,7,0.6f,6,0.6f));
                    parts.add(new Piece(GOLD,i*2,4.9f,7,1.1f,0.15f,1.1f));
                }
                for(int i=-1;i<=1;i++){
                    parts.add(new Piece(VOID,4*i,5.4f,7,3.6f,0.4f,1.2f));
                    parts.add(new Piece(INK,4*i,3.9f,7,0.15f,1.5f,0.15f));
                    parts.add(new Piece("raw_gold_block",4*i,3.7f,7,1.4f,0.8f,1.4f));
                }
            }
            case STACKS -> {
                for(int i=-3;i<=3;i+=2){
                    parts.add(new Piece(PAGE,2*i,-1,6,1.3f,5.2f,1.2f));
                    parts.add(new Piece(RIB,2*i,4.2f,6,1.7f,0.28f,1.7f));
                }
                for(int i=-1;i<=1;i++){
                    parts.add(new Piece(INK,4*i,-1,7,3.5f,5,0.2f));
                    parts.add(new Piece(GOLD,4*i,3.9f,7,3.6f,0.08f,0.5f));
                }
            }
            case BORROWER -> {
                for(int i=-1;i<=1;i++){
                    parts.add(new Piece(VOID,4*i,-0.5f,6,3.8f,5,0.25f));
                    parts.add(new Piece(FOG,4*i,4.5f,6,3.8f,0.2f,0.4f));
                    for(int j:new int[]{-1,1})parts.add(new Piece(LIGHT,4*i+1.8f*j,-0.5f,6,0.08f,5,0.4f));
                }
            }
        }
        return List.copyOf(parts);
    }
    private LimboBackdrop(){}
}
