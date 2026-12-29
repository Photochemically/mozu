package dev.expedition.exchange;

import com.mojang.logging.LogUtils;
import dev.expedition.exchange.LimboLights.Slot;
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
    // The first 12 role IDs also index the printed atlas. Further roles reuse book glyphs.
    static final int MOTH=0,HART=1,GUEST=2,READER=3,ECHO=4,SEAL=5,RELIC=6,KNOCK=7,MIRROR=8,PILLAR=9,STRIKE=10,SIGNS=11,
        BORROWER=12,TRAIN=13,STAR=14,SHADOW=15,REFLECTION=16,LANE=17;
    static final int FIRST=0xe200;
    private record SetIds(ServerPlayer viewer,int[] ids){}
    private static final LimboLights<Projection> lights=new LimboLights<>(LimboImages::dismiss);
    private static final Map<UUID,SetIds> sets=new HashMap<>();
    private static final Map<UUID,Projection[]> live=new HashMap<>();
    private static final Map<Integer,List<SynchedEntityData.DataValue<?>>> frames=new HashMap<>();
    private static final java.util.Set<UUID> muted=new java.util.HashSet<>();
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
        int row=key/4;
        var effect=row>=LimboRole.COUNT?LimboEffect.fromRow(row):null;
        var form=effect==null?LimboRole.of(row):effect.source();
        tag.putString("text",Component.Serializer.toJson(effect==null?form.projection(key%4):effect.projection(key%4)));
        tag.putString("billboard","fixed");
        tag.putString("alignment",Display.TextDisplay.Align.CENTER.getSerializedName());
        tag.putInt("background",0);
        tag.putInt("line_width",100);
        var light=new CompoundTag();
        light.putInt("block",15);light.putInt("sky",15);tag.put("brightness",light);
        float scale=form.displayScale(effect!=null);
        var matrix=new ListTag();
        for(int i=0;i<16;i++)matrix.add(FloatTag.valueOf(i==15?1f:i%5==0?scale:0f));
        tag.put("transformation",matrix);
        return tag;
    }
    static Component icon(int row,int frame){
        return Component.literal(String.valueOf((char)(FIRST+4*row+frame)))
            .withStyle(s->s.withFont(ResourceLocation.parse("expedition_exchange:limbo")).withColor(0xffffff));
    }
    private static final class Scenery extends Display.BlockDisplay {
        Scenery(ServerPlayer p,LimboBackdrop.Piece part,LimboSurvey.Input anchor){
            super(EntityType.BLOCK_DISPLAY,p.serverLevel());
            readAdditionalSaveData(part.metadata(anchor.yaw()));
            setPos(anchor.x()+part.worldX(anchor.yaw()),anchor.y()+part.y(),anchor.z()+part.worldZ(anchor.yaw()));
        }
    }
    /** Send once on entry, discard the temporary entities and only retain their IDs. */
    static void stage(ServerPlayer p,LimboRiddle show){
        var id=p.getUUID();
        if(failed.contains(id) || sets.containsKey(id))return;
        var parts=LimboBackdrop.build(show.stop.site());
        int[] ids=new int[parts.size()];
        int sent=0;
        try{
            for(var part:parts){
                var actor=new Scenery(p,part,show.origin);
                var values=actor.getEntityData().getNonDefaultValues();
                if(values==null || values.isEmpty())throw new IllegalStateException("missing backdrop metadata");
                ids[sent++]=actor.getId();
                p.connection.send(actor.getAddEntityPacket());
                p.connection.send(new ClientboundSetEntityDataPacket(actor.getId(),values));
            }
            sets.put(id,new SetIds(p,ids));
        }catch(RuntimeException failure){
            if(sent>0)sets.put(id,new SetIds(p,java.util.Arrays.copyOf(ids,sent)));
            hide(id);
            failed.add(id);
            LogUtils.getLogger().warn("Limbo scenery disabled for this viewer, keeping text cues",failure);
        }
    }
    private static void dismiss(Projection actor){
        try{actor.remove();}
        catch(RuntimeException ex){LogUtils.getLogger().warn("Unable to dismiss Limbo effect",ex);}
    }
    static void sample(){lights.sample();}
    static void landscape(ServerPlayer p,LimboHorizon.View view){
        double x=p.getX(),y=p.getY(),z=p.getZ();
        emit(p,Slot.AIR,view.air(),view.cue(),x,y,z,0);
        if(view.water()<0)lights.drop(p.getUUID(),Slot.WATER);
        else emit(p,Slot.WATER,LimboEffect.TIDE,view.water(),x,y,z,0);
        var edge=view.edge();
        if(edge==null)lights.drop(p.getUUID(),Slot.EDGE);
        else emit(p,Slot.EDGE,LimboEffect.RIM,edge.cue(),edge.x(),y,edge.z(),edge.yaw());
    }
    static void lintel(ServerPlayer p,LimboRiddle show){
        var fx=LimboHorizon.arch(show.stop.site());
        double x=show.x(1),z=show.z(1);
        emit(p,Slot.AIR,fx,show.progress(),x,show.origin.y()+3.45,z,
            LimboRole.facing(show.origin.x()-x,show.origin.z()-z));
    }
    static void front(ServerPlayer p,LimboEffect effect,int cue,double distance,double height){
        double a=Math.toRadians(p.getYRot());
        flash(p,effect,cue,p.getX()-distance*Math.sin(a),p.getY()+height,p.getZ()+distance*Math.cos(a));
    }
    static void flash(ServerPlayer p,LimboEffect effect,int cue,double x,double y,double z){
        emit(p,Slot.REPLY,effect,cue,x,y,z,LimboRole.facing(p.getX()-x,p.getZ()-z));
    }
    static void depart(ServerPlayer p,boolean collected){
        var id=p.getUUID();
        var actors=live.get(id);
        hide(id);
        if(actors==null)return;
        for(int i=0;i<2;i++){
            var old=actors[i];
            if(old==null || old.last<0 || old.viewer!=p || old.level()!=p.level())continue;
            var effect=LimboEffect.exit(LimboRole.of(old.last/4));
            if(effect==null)continue;
            // Keep the last hand/mask pose. The high bit distinguishes collection from expiry.
            int cue=(collected?2:0)|((old.last&3)>0?1:0);
            emit(p,i==0?Slot.FIRST:Slot.SECOND,effect,cue,old.getX(),old.getY(),old.getZ(),old.getYRot());
        }
    }
    private static void emit(ServerPlayer p,Slot slot,LimboEffect effect,int cue,double x,double y,double z,float yaw){
        var id=p.getUUID();
        if(failed.contains(id) || muted.contains(id) || !p.level().dimension().equals(LimboField.DIM) || !p.isAlive())return;
        try{
            if(effect.looping){
                var old=lights.renew(id,slot,effect,cue);
                if(old!=null && old.viewer==p && old.level()==p.level()){
                    // A perpendicular turn or crossing the whole corner must not leave a mark on the wrong axis.
                    if(old.getYRot()!=yaw || old.distanceToSqr(x,y,z)>.25){
                        old.setYRot(yaw);old.setPos(x,y,z);
                        p.connection.send(new ClientboundTeleportEntityPacket(old));
                    }
                    return;
                }
            }
            var actor=new Projection(p);
            int key=effect.key(cue);
            var values=frames.computeIfAbsent(key,actor::frame);
            actor.setYRot(yaw);actor.setPos(x,y,z);
            lights.light(id,slot,actor,effect,cue);
            p.connection.send(actor.getAddEntityPacket());
            p.connection.send(new ClientboundSetEntityDataPacket(actor.getId(),values));
        }catch(RuntimeException ex){
            lights.hide(id);muted.add(id);
            LogUtils.getLogger().warn("Unable to play Limbo effect, retaining the original cue",ex);
        }
    }
    static void hide(UUID id){
        lights.hide(id);
        var stage=sets.remove(id);
        var existing=live.remove(id);
        if(stage!=null)try{
            var connection=stage.viewer().connection;
            if(connection!=null && connection.isAcceptingMessages())connection.send(new ClientboundRemoveEntitiesPacket(stage.ids()));
        }catch(RuntimeException ex){LogUtils.getLogger().warn("Unable to dismiss Limbo set",ex);}
        if(existing!=null)for(var actor:existing)if(actor!=null)try { actor.remove(); }
        catch(RuntimeException ex){LogUtils.getLogger().warn("Unable to dismiss Limbo projection",ex);}
    }
    static void forget(UUID id){
        hide(id);failed.remove(id);muted.remove(id);
    }
    static void clear(){
        for(var id:List.copyOf(live.keySet()))hide(id);
        for(var id:List.copyOf(sets.keySet()))hide(id);
        lights.clear();frames.clear();failed.clear();muted.clear();
    }
    static void show(ServerPlayer p,int row,int tick,float yaw,double distance,double height){
        showCue(p,row,tick,yaw,distance,height,0);
    }
    static void showCue(ServerPlayer p,int row,int tick,float yaw,double distance,double height,int cue){
        double angle=Math.toRadians(yaw);
        place(p,0,row,cue,p.getX()-distance*Math.sin(angle),p.getY()+height+0.09*Math.sin(tick*0.7),
            p.getZ()+distance*Math.cos(angle));
    }
    static void place(ServerPlayer p,int layer,int row,int cue,double x,double y,double z){
        var id=p.getUUID();
        if(failed.contains(id))return;
        try {
            var actors=live.computeIfAbsent(id,k->new Projection[5]);
            var actor=actors[layer];
            if(actor!=null && (actor.viewer!=p || actor.level()!=p.level())){
                hide(id);actors=new Projection[5];live.put(id,actors);actor=null;
            }
            int key=4*row+(cue&3);
            // Restart the local transition clock only on page 3 or 5, never on a strike or a pose check.
            if(actor!=null && LimboRole.newAct(actor.last,key)){
                actor.remove();actors[layer]=null;actor=null;
            }
            boolean start=actor==null;
            if(start){ actor=new Projection(p);actors[layer]=actor; }
            if(!start && actor.last==key && actor.getX()==x && actor.getY()==y && actor.getZ()==z)return;
            var values=frames.computeIfAbsent(key,actor::frame);
            // Face the observer on placement, independent of camera pitch and free look.
            // Reorient only on a new form or when the anchor itself moves.
            if(start || key/4!=actor.last/4 || actor.getX()!=x || actor.getZ()!=z)
                actor.setYRot(LimboRole.facing(p.getX()-x,p.getZ()-z));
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
