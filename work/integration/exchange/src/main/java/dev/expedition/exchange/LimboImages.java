package dev.expedition.exchange;

import com.mojang.logging.LogUtils;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;

/** A viewer-local vanilla display, never inserted in the level or its entity tracker. */
final class LimboImages {
    static final int MOTH=0,HART=1,GUEST=2,READER=3,ECHO=4,SEAL=5,RELIC=6,KNOCK=7,MIRROR=8,PILLAR=9,STRIKE=10,SIGNS=11;
    static final int FIRST=0xe200;
    private static final Map<UUID,Projection[]> live=new HashMap<>();
    private static final Map<Integer,List<SynchedEntityData.DataValue<?>>> frames=new HashMap<>();
    private static final java.util.Set<UUID> failed=new java.util.HashSet<>();
    private static final class Projection extends Display.TextDisplay {
        final ServerPlayer viewer;
        int last=-1;
        Projection(ServerPlayer p){
            super(EntityType.TEXT_DISPLAY,p.serverLevel());
            viewer=p;
        }
        List<SynchedEntityData.DataValue<?>> frame(int key){
            var tag=metadata(key);
            readAdditionalSaveData(tag);
            var data=getEntityData().getNonDefaultValues();
            if(data==null || data.isEmpty())throw new IllegalStateException("no display data");
            return List.copyOf(data);
        }
        void remove(){
            if(viewer.connection!=null && viewer.connection.isAcceptingMessages())
                viewer.connection.send(new ClientboundRemoveEntitiesPacket(getId()));
        }
    }
    static CompoundTag metadata(int key){
        var tag=new CompoundTag();
        tag.putString("text",Component.Serializer.toJson(icon(key/4,key%4)));
        tag.putString("billboard","center");
        // TextDisplay decodes alignment independently of the billboard orientation.
        tag.putString("alignment",Display.TextDisplay.Align.CENTER.getSerializedName());
        tag.putInt("background",0);
        tag.putInt("line_width",100);
        var light=new CompoundTag();
        light.putInt("block",15);light.putInt("sky",15);tag.put("brightness",light);
        float scale=switch(key/4){case PILLAR -> 16f;case KNOCK,MIRROR -> 9f;case MOTH,HART,GUEST -> 7f;default -> 12f;};
        var matrix=new ListTag();
        for(int i=0;i<16;i++)matrix.add(FloatTag.valueOf(i==15?1f:i%5==0?scale:0f));
        tag.put("transformation",matrix);
        return tag;
    }
    static Component icon(int row,int frame){
        return Component.literal(String.valueOf((char)(FIRST+4*row+frame)))
            .withStyle(s->s.withFont(ResourceLocation.parse("expedition_exchange:limbo")).withColor(0xffffff));
    }
    static void hide(UUID id){
        var existing=live.remove(id);
        if(existing!=null)for(var actor:existing)if(actor!=null)try { actor.remove(); }
        catch(RuntimeException ex){LogUtils.getLogger().warn("Unable to dismiss Limbo projection",ex);}
    }
    static void forget(UUID id){
        hide(id);failed.remove(id);
    }
    static void clear(){
        for(var id:List.copyOf(live.keySet()))hide(id);
        frames.clear();failed.clear();
    }
    static void show(ServerPlayer p,int row,int tick,float yaw,double distance,double height){
        double angle=Math.toRadians(yaw);
        place(p,0,row,tick,p.getX()-distance*Math.sin(angle),p.getY()+height+0.09*Math.sin(tick*0.7),
            p.getZ()+distance*Math.cos(angle));
    }
    static void place(ServerPlayer p,int layer,int row,int tick,double x,double y,double z){
        var id=p.getUUID();
        if(failed.contains(id))return;
        try {
            var actors=live.computeIfAbsent(id,k->new Projection[5]);
            var actor=actors[layer];
            if(actor!=null && (actor.viewer!=p || actor.level()!=p.level())){
                hide(id);actors=new Projection[5];live.put(id,actors);actor=null;
            }
            boolean start=actor==null;
            if(start){ actor=new Projection(p);actors[layer]=actor; }
            int key=4*row+(tick&3);
            if(!start && actor.last==key && actor.getX()==x && actor.getY()==y && actor.getZ()==z)return;
            var values=frames.computeIfAbsent(key,actor::frame);
            actor.setPos(x,y,z);
            if(start)p.connection.send(actor.getAddEntityPacket());
            else p.connection.send(new ClientboundTeleportEntityPacket(actor));
            if(key!=actor.last)p.connection.send(new ClientboundSetEntityDataPacket(actor.getId(),values));
            actor.last=key;
        } catch(RuntimeException failure){
            failed.add(id);
            LogUtils.getLogger().warn("Limbo projection disabled for this viewer, keeping text cues",failure);
            hide(id);
        }
    }
    private LimboImages(){}
}
