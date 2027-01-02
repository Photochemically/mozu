package dev.expedition.exchange;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import static dev.expedition.exchange.LimboBackdrop.Piece;

/** Only vanilla block display packets to the intended viewer. The scene never owns a real block or light. */
final class LightScene {
    static final String GLOW="ochre_froglight",DARK="black_concrete",FIRE="red_concrete",RIM="polished_blackstone";
    private record View(ServerPlayer owner,int key,int[] ids){}
    private static final class Image extends Display.BlockDisplay {
        Image(ServerPlayer p,BlockPos centre,Piece piece){
            super(EntityType.BLOCK_DISPLAY,p.serverLevel());
            readAdditionalSaveData(piece.metadata(0));
            setPos(centre.getX()+.5+piece.x(),centre.getY()+piece.y(),centre.getZ()+.5+piece.z());
        }
    }
    private final Map<UUID,View> views=new HashMap<>();
    private static void remove(View v){
        if(v!=null && v.ids.length!=0 && v.owner.connection!=null && v.owner.connection.isAcceptingMessages())
            v.owner.connection.send(new ClientboundRemoveEntitiesPacket(v.ids));
    }
    void hide(UUID id){remove(views.remove(id));}
    void clear(){views.values().forEach(LightScene::remove);views.clear();}
    void prune(java.util.Set<UUID> shown){
        for(var id:List.copyOf(views.keySet()))if(!shown.contains(id))hide(id);
    }
    boolean changed(ServerPlayer p,int key){
        var v=views.get(p.getUUID());
        return v==null || v.owner!=p || v.key!=key;
    }
    void show(ServerPlayer p,BlockPos centre,int key,List<Piece> pieces){
        if(!changed(p,key))return;
        hide(p.getUUID());
        var ids=new int[pieces.size()];
        int n=0;
        try{
            for(var piece:pieces){
                var display=new Image(p,centre,piece);
                var data=display.getEntityData().getNonDefaultValues();
                if(data==null || data.isEmpty())throw new IllegalStateException("No lamp display data");
                p.connection.send(display.getAddEntityPacket());
                ids[n++]=display.getId();
                p.connection.send(new ClientboundSetEntityDataPacket(display.getId(),data));
            }
            views.put(p.getUUID(),new View(p,key,ids));
        }catch(RuntimeException err){
            remove(new View(p,key,java.util.Arrays.copyOf(ids,n)));
            throw err;
        }
    }
    // At tick 40 the two outer panes have gone dark. A cleared district reverses the sequence.
    static int window(int tick,boolean lit){
        int step=Math.min(2,Math.floorMod(tick,160)/20);
        return lit?2-step:step;
    }
    static List<Piece> panes(int dark,boolean lit){
        var pieces=new ArrayList<Piece>();
        for(int i=0;i<3;i++){
            float x=i==0?-2:i==1?2:0;
            float z=i==2?-2.1f:-2.92f;
            pieces.add(new Piece(RIM,x,.64f,z,1.32f,1.86f,.11f));
            pieces.add(new Piece(i<dark?DARK:GLOW,x,.76f,z,1.1f,1.6f,.13f));
            pieces.add(new Piece(RIM,x,.73f,z,.085f,1.68f,.15f));
            pieces.add(new Piece(RIM,x,1.76f,z,1.12f,.095f,.15f));
        }
        for(int n=0;n<12;n++){
            double a=n*Math.PI/6;
            pieces.add(new Piece(lit?GLOW:DARK,(float)Math.cos(a)*1.68f,.028f,(float)Math.sin(a)*1.68f,.32f,.025f,.32f));
        }
        return pieces;
    }
    static LightFight.Point step(int axis,int i){
        return new LightFight.Point(axis==1?i:0,axis==2?i:0);
    }
    static List<Piece> street(int dark,int axis){
        var parts=panes(dark,true);
        if(axis!=0)for(int i=2;i<=5;i++){
            var p=step(axis,i);
            float size=i==5?.95f:.27f;
            parts.add(new Piece(i==5?"pearlescent_froglight":"gold_block",
                (float)p.x(),.04f,(float)p.z(),size,.03f,size));
        }
        return parts;
    }
    private static void band(List<Piece> parts,boolean x,float row,boolean cross){
        float width=2*(float)LightFight.WIDTH;
        float y=cross?.039f:.028f;
        parts.add(new Piece(DARK,x?0:row,y,x?row:0,x?7:width,.009f,x?width:7));
        for(float sign:new float[]{-1,1}){
            float pos=row+sign*width/2;
            parts.add(new Piece(FIRE,x?0:pos,y+.011f,x?pos:0,x?7:.08f,.03f,x?.08f:7));
        }
    }
    static List<Piece> warning(LightFight.Sweep lane){
        var parts=new ArrayList<Piece>();
        band(parts,lane.alongX(),lane.row(),false);
        if(lane.cross())band(parts,!lane.alongX(),0,true);
        var safe=lane.refuge();
        float side=(float)(2*LightFight.LAMP);
        parts.add(new Piece(GLOW,(float)safe.x(),.086f,(float)safe.z(),side,.035f,side));
        return parts;
    }
    static List<Piece> border(){
        var pieces=new ArrayList<Piece>();
        for(float s:new float[]{-1,1}){
            pieces.add(new Piece("gold_block",3.5f*s,.01f,0,.05f,.025f,7));
            pieces.add(new Piece("gold_block",0,.01f,3.5f*s,7,.025f,.05f));
        }
        return pieces;
    }
}
