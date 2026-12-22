package dev.expedition.bridge.diagnostics;

import com.google.gson.*;
import dev.expedition.bridge.content.NativeRiftInstaller;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.PortalRecord.Site;
import dev.expedition.bridge.portal.ManagedExitTarget;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.dimdev.dimdoors.block.entity.RiftBlockEntity;
import java.util.*;
import java.util.function.Function;

/** Inspect only registered endpoints in one requested room. Do not resolve
 * virtual targets, touch player-built doors, load chunks or create entities. */
final class RouteInspection {
    private RouteInspection(){}
    enum State { UNLOADED, NO_RESIDENT_RIFT, MISSING_BLOCK, UNAVAILABLE, MATCHED, WRONG_TARGET, OUT_OF_BOUNDS }
    record Evidence(State unknown,UUID exit,Site local) {
        static Evidence missing(State state){return new Evidence(state,null,null);}
    }

    static JsonArray capture(ServerLevel level,PortalRecord room){
        return inspect(room,site->read(level,site));
    }
    private static Evidence read(ServerLevel level,Site site){
        if(level==null||!level.dimension().location().toString().equals(site.dimension()))return Evidence.missing(State.UNLOADED);
        var pos=new BlockPos(site.x(),site.y(),site.z());
        if(level.isOutsideBuildHeight(pos))return Evidence.missing(State.OUT_OF_BOUNDS);
        var chunk=level.getChunkSource().getChunkNow(site.x()>>4,site.z()>>4);
        if(chunk==null)return Evidence.missing(State.UNLOADED);
        if(!chunk.getBlockState(pos).hasBlockEntity())return Evidence.missing(State.MISSING_BLOCK);
        if(!(chunk.getBlockEntities().get(pos) instanceof RiftBlockEntity rift)||rift.isRemoved())
            return Evidence.missing(State.NO_RESIDENT_RIFT);
        if(rift.getDestination() instanceof ManagedExitTarget exit)return new Evidence(null,exit.portalId(),null);
        return new Evidence(null,null,NativeRiftInstaller.localTarget(rift,site));
    }

    static JsonArray inspect(PortalRecord room,Function<Site,Evidence> reader){
        var result=new JsonArray();
        var links=room.internalLinks();
        var sources=new ArrayList<>(room.exits());
        sources.addAll(links.keySet());
        sources.sort(Comparator.comparing(Site::key));
        for(var site:sources){
            var row=new JsonObject();
            row.add("source",StateAuditSnapshot.site(site));
            Site target=links.get(site);
            row.addProperty("kind",target==null?"EXIT":"INTERNAL");
            State state;
            if(room.destination()==null||!NativeRiftPlan.inside(room.destination(),site))state=State.OUT_OF_BOUNDS;
            else try{
                var seen=reader.apply(site);
                if(seen.exit()!=null)row.addProperty("actualPortal",seen.exit().toString());
                if(seen.local()!=null)row.add("actualLocal",StateAuditSnapshot.site(seen.local()));
                if(seen.unknown()!=null)state=seen.unknown();
                else if(target==null)state=room.id().equals(seen.exit())?State.MATCHED:State.WRONG_TARGET;
                else state=target.equals(seen.local())?State.MATCHED:State.WRONG_TARGET;
            }catch(RuntimeException unavailable){state=State.UNAVAILABLE;}
            row.addProperty("state",state.name());
            result.add(row);
        }
        return result;
    }
}
