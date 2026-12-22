package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import java.util.*;

/** Values for a single explicit snapshot. No references to live item stacks, entities or inventories. */
final class ApoTowerObservation {
    private ApoTowerObservation() {}

    record Mount(BlockPos anchor,Direction facing) {}
    record Layout(List<Mount> mounts,BlockPos chest,List<BlockPos> traps) {}
    record Seen(UUID uuid,Direction facing,String type,String item,String gem,String rarity) {}
    interface Reader {
        // null means the relevant data are unavailable. Empty is an observed value.
        List<Seen> frames(BlockPos anchor);
        String block(BlockPos pos);
        CompoundTag chest(BlockPos pos);
    }

    static ApoTowerPilot pilot(PortalRecord portal) {
        if(portal==null || portal.kind()==PortalKind.GOLD || portal.selection()==null)return null;
        var spec=portal.selection().content();
        var pilot=ApoTowerPilot.forTarget(spec.target());
        if(pilot!=null && dev.expedition.bridge.domain.ExternalSiteBatch.candidate(spec)
                && spec.tiers().contains(portal.effectiveTier()))return pilot;
        return pilot!=null && portal.kind()==PortalKind.EXPLORATION && portal.effectiveTier()==4 && pilot.spec().equals(spec)?pilot:null;
    }

    // Use the east edge of the indexed building, not the smaller physical template.
    static BlockPos indexProbe(PortalRecord.Destination d) {
        var a=d.arrival();
        var pos=new BlockPos(Math.subtractExact(a.x(),3),a.y(),a.z());
        if(!inside(d.bounds(),pos))throw new IllegalArgumentException("Tower index probe outside pocket");
        return pos;
    }

    static boolean matches(PortalRecord.Destination d,BlockBounds building,BlockBounds piece) {
        var at=indexProbe(d);
        return d.bounds().contains(building) && building.contains(piece)
                && at.getX()==building.maxX() && at.getZ()==building.minZ()+(building.depth()-1)/2
                && at.getY()==(long)piece.minY()+1;
    }

    static Layout layout(ApoTowerPilot pilot,CompoundTag template,WdaTemplatePiece piece) {
        var origin=piece.origin();
        var rotation=piece.rotation();
        var size=template.getList("size",Tag.TAG_INT);
        if(size.size()!=3 || !pilot.target.equals(piece.id()) || piece.terrainMatching())
            throw new IllegalArgumentException("Unexpected tower piece");
        piece.requireFrame(origin,rotation,size.getInt(0),size.getInt(1),size.getInt(2));
        var mounts=new ArrayList<Mount>();
        var distinct=new HashSet<BlockPos>();
        var entries=template.getList("entities",Tag.TAG_COMPOUND);
        if(entries.size()!=4)throw new IllegalArgumentException("Expected four tower anchors");
        for(Tag entry:entries) {
            var e=(CompoundTag)entry;
            var nbt=e.getCompound("nbt");
            var pos=e.getList("blockPos",Tag.TAG_INT);
            int dir=nbt.getByte("Facing");
            if(pos.size()!=3 || dir<2 || dir>5 || !"minecraft:item_frame".equals(nbt.getString("id")))
                throw new IllegalArgumentException("Invalid tower anchor");
            var anchor=at(piece,new BlockPos(pos.getInt(0),pos.getInt(1),pos.getInt(2)));
            var facing=rotation.rotate(Direction.from3DDataValue(dir));
            if(!distinct.add(anchor) || !inside(piece.bounds(),anchor.relative(facing.getOpposite())))
                throw new IllegalArgumentException("Overlapping or escaped tower anchor");
            mounts.add(new Mount(anchor,facing));
        }
        var box=at(piece,ApoTowerLayout.chest(pilot));
        if(!inside(piece.bounds(),box.above()) || !inside(piece.bounds(),box.below()))
            throw new IllegalArgumentException("Tower chest outside template");
        List<BlockPos> traps=trapped(pilot)?ApoTowerLayout.TRAPS.stream().map(p->at(piece,p)).toList():List.of();
        return new Layout(List.copyOf(mounts),box,traps);
    }

    private static boolean trapped(ApoTowerPilot pilot) {
        return pilot==ApoTowerPilot.SAND || pilot==ApoTowerPilot.MAIN;
    }

    private static boolean inside(BlockBounds b,BlockPos p) {
        return b.contains(p.getX(),p.getY(),p.getZ());
    }

    private static BlockPos at(WdaTemplatePiece piece,BlockPos local) {
        var pos=local.rotate(piece.rotation()).offset(piece.origin());
        if(!inside(piece.bounds(),pos))throw new IllegalArgumentException("Observation outside tower");
        return pos;
    }

    static Seen seen(UUID uuid,Direction facing,String type,String item,CompoundTag tag) {
        String gem="",rarity="";
        if("apotheosis:gem".equals(item) && tag!=null) {
            gem=id(tag.getString("gem"));
            rarity=id(tag.getCompound("affix_data").getString("rarity"));
        }
        return new Seen(uuid,facing,type,item,gem,rarity);
    }

    private static String id(String s) {
        return s.length()<=128 && !s.isBlank() && ResourceLocation.tryParse(s)!=null?s:"";
    }

    private static JsonObject site(BlockPos p) {
        var out=new JsonObject();
        out.addProperty("x",p.getX());out.addProperty("y",p.getY());out.addProperty("z",p.getZ());
        return out;
    }

    private static String frame(JsonObject row,Mount mount,List<Seen> frames) {
        if(frames==null)return "UNAVAILABLE";
        row.addProperty("entitiesAtAnchor",frames.size());
        if(frames.isEmpty())return "MISSING";
        if(frames.size()!=1)return "MULTIPLE";
        var f=frames.get(0);
        row.addProperty("entity",f.uuid().toString());
        row.addProperty("type",f.type());
        row.addProperty("facing",f.facing().getName());
        if(!f.item().isEmpty())row.addProperty("item",f.item());
        if(!f.gem().isEmpty())row.addProperty("gem",f.gem());
        if(!f.rarity().isEmpty())row.addProperty("rarity",f.rarity());
        if(!"minecraft:item_frame".equals(f.type()) || f.facing()!=mount.facing())return "MISMATCH";
        if(f.item().isEmpty())return "EMPTY";
        if(!"apotheosis:gem".equals(f.item()))return "OTHER_ITEM";
        return f.gem().isEmpty() || f.rarity().isEmpty()?"INCOMPLETE_GEM":"GEM";
    }

    private static String chest(JsonObject row,BlockPos pos,boolean trap,Reader reader) {
        String block=reader.block(pos);
        if(block==null)return "UNAVAILABLE";
        row.addProperty("block",block);
        row.addProperty("above",reader.block(pos.above()));
        row.addProperty("below",reader.block(pos.below()));
        if(!(trap?"minecraft:trapped_chest":"minecraft:chest").equals(block))return "BLOCK_CHANGED";
        var nbt=reader.chest(pos);
        if(nbt==null)return "UNAVAILABLE";
        if(nbt.contains("LootTable"))
            return ApoTowerLayout.LOOT.equals(nbt.getString("LootTable"))?"TABLE_PENDING":"OTHER_TABLE";
        // Do not serialize any stack data into the report or infer that a player opened this chest.
        var items=nbt.getList("Items",Tag.TAG_COMPOUND);
        row.addProperty("occupiedSlots",items.size());
        int count=0;
        for(Tag item:items)count+=((CompoundTag)item).getByte("Count")&255;
        row.addProperty("itemCount",count);
        return "NO_TABLE";
    }

    static JsonObject inspect(ApoTowerPilot pilot,Layout layout,Reader reader) {
        var out=new JsonObject();
        var rows=new JsonArray();
        int observed=0,gems=0;
        for(var mount:layout.mounts()) {
            var row=site(mount.anchor());
            row.addProperty("slot",rows.size()+1);
            row.addProperty("expectedFacing",mount.facing().getName());
            var status=frame(row,mount,reader.frames(mount.anchor()));
            if(!"UNAVAILABLE".equals(status))observed++;
            if("GEM".equals(status))gems++;
            row.addProperty("status",status);
            rows.add(row);
        }
        out.add("frames",rows);
        out.addProperty("observedAnchors",observed);
        out.addProperty("observedGems",gems);
        var box=site(layout.chest());
        var status=chest(box,layout.chest(),trapped(pilot),reader);
        box.addProperty("status",status);
        out.add("chest",box);
        boolean partial=observed<4 || "UNAVAILABLE".equals(status);
        var traps=new JsonArray();
        for(var pos:layout.traps()) {
            var row=site(pos);
            var block=reader.block(pos);
            partial|=block==null;
            row.addProperty("block",block==null?"UNAVAILABLE":block);
            traps.add(row);
        }
        out.add("trapSites",traps);
        out.addProperty("coverage",partial?"PARTIAL":"OBSERVED");
        return out;
    }
}
