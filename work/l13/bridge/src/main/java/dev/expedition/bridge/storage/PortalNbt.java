package dev.expedition.bridge.storage;

import dev.expedition.bridge.domain.*;
import net.minecraft.nbt.*;
import java.util.*;
import com.google.gson.JsonParser;
import dev.expedition.bridge.content.DungeonSpecJson;

public final class PortalNbt {
    private PortalNbt() {}
    public static CompoundTag write(PortalRecord record) {return write(record,record.door().exclusive());}
    static CompoundTag write(PortalRecord record,boolean typed) {
        CompoundTag tag=new CompoundTag();
        tag.putUUID("Id",record.id()); tag.putString("Kind",record.kind().name()); tag.putInt("Tier",record.tier());
        if(typed)tag.putString("DoorType",record.door().name());
        tag.put("Entrance",site(record.entrance())); tag.putLong("Seed",record.seed());
        tag.putString("Phase",record.phase().name()); tag.putString("Structure",record.structureId()); tag.putString("Failure",record.failure());
        tag.putInt("Attempts",record.generationAttempts());
        if(record.machineOrigin()!=null)tag.put("MachineOrigin",site(record.machineOrigin()));
        if(record.fieldTrace()!=null)tag.put("FieldTraceV1",FieldTraceNbt.write(record.fieldTrace()));
        if(record.residentTrace()!=null)tag.put("ResidentsV1",ResidentTraceNbt.write(record.residentTrace()));
        if(record.selection()!=null) {
            var s=new CompoundTag();s.putInt("Tier",record.selection().tier());s.putString("Id",record.selection().content().id());
            if(record.selection().dense())s.putInt("GarrisonEdition",2);
            if(!record.selection().field().isEmpty())s.putString("FieldV1",record.selection().field());
            s.putString("Snapshot",DungeonSpecJson.write(record.selection().content()).toString());
            if(record.selection().snapshot()!=null)s.putString("Mechanics",record.selection().snapshot().snapshot().toString());
            tag.put("Selection",s);
        }
        if(record.destination()!=null) {
            var d=record.destination(); CompoundTag target=new CompoundTag();
            target.putString("Dimension",d.dimension()); target.putInt("Pocket",d.nativePocketId());
            var b=d.bounds(); target.putIntArray("Bounds",new int[]{b.minX(),b.minY(),b.minZ(),b.maxX(),b.maxY(),b.maxZ()});
            target.put("Arrival",site(d.arrival())); tag.put("Destination",target);
        }
        ListTag visits=new ListTag();
        record.visits().snapshot().forEach((player,presence)->{CompoundTag v=new CompoundTag();v.putUUID("Player",player);v.putString("State",presence.name());visits.add(v);});
        tag.put("Participants",visits);
        ListTag anchors=new ListTag();record.returnAnchors().forEach((player,anchor)->{
            var a=new CompoundTag();a.putUUID("Player",player);a.put("Site",site(anchor));a.putBoolean("InLivingSpace",record.inLivingSpace(player));anchors.add(a);
        });tag.put("ReturnAnchors",anchors);
        ListTag exits=new ListTag();record.exits().forEach(exit->exits.add(site(exit)));tag.put("Exits",exits);
        ListTag links=new ListTag();record.internalLinks().forEach((source,target)->{
            var link=new CompoundTag();link.put("Source",site(source));link.put("Target",site(target));links.add(link);
        });tag.put("InternalLinks",links);
        ListTag protection=new ListTag();record.protectedBlocks().stream().sorted(java.util.Comparator.comparing(PortalRecord.Site::key))
                .forEach(pos->protection.add(site(pos)));tag.put("ProtectedBlocks",protection);
        tag.putBoolean("HasArrived",record.visits().enteredBefore());
        if(!record.specialFamilies().all().isEmpty()) {
            var rows=new ListTag();
            record.specialFamilies().all().forEach((id,f)->{
                var row=new CompoundTag();
                row.putUUID("Family",id);
                row.putString("Root",f.root());
                var members=new ListTag();
                // List order carries the heir identity. Never sort this list by UUID.
                f.savedMembers().forEach(unit->members.add(StringTag.valueOf(unit.toString())));
                row.put("Members",members);
                f.outcomes().forEach((result,n)->row.putInt(result.name(),n));
                rows.add(row);
            });
            tag.put("SpecialFamilies",rows);
        }
        var support=record.reinforcements();
        if(!support.defeated().isEmpty()) {
            var history=new CompoundTag();
            var ids=new ListTag();
            support.defeated().stream().sorted().forEach(id->ids.add(StringTag.valueOf(id.toString())));
            history.put("Defeated",ids);
            history.putInt("Joined",support.joined());
            history.putInt("Spent",support.spent());
            tag.put("Reinforcements",history);
        }
        var trigger=record.pumpkin();
        if(trigger!=null) {
            var t=site(trigger.site());
            t.putInt("Pocket",trigger.pocket());
            t.putString("State",trigger.state().name());
            if(trigger.claim()!=null) {
                t.putString("Branch",trigger.claim().branch().name());
                t.putUUID("Entity",trigger.claim().entity());
                if(trigger.actor()!=null){
                    var operator=new CompoundTag();
                    operator.putUUID("Player",trigger.actor());
                    operator.putUUID("Ticket",trigger.claim().entity());
                    operator.putString("Branch",trigger.claim().branch().name());
                    operator.putString("Step",trigger.beforeAdmission()?"PREPARED":"ADMISSION");
                    t.put("OperatorV1",operator);
                }
            }
            if(trigger.chain()!=null && !trigger.chain().entries().isEmpty()) {
                var stages=new ListTag();
                for(var entry:trigger.chain().entries()) {
                    var e=new CompoundTag();
                    e.putString("Role",entry.role().name());
                    e.putString("Type",trigger.chain().type(entry.role()));
                    e.putUUID("Parent",entry.parent());
                    e.putUUID("Entity",entry.entity());
                    e.putInt("Attempts",entry.attempts());
                    e.putString("Status",entry.status().name());
                    stages.add(e);
                }
                t.put("Stages",stages);
                var reward=trigger.chain().reward();
                if(reward!=null){
                    var r=new CompoundTag();
                    r.putUUID("Head",reward.head());
                    r.putString("Type",reward.type());
                    r.putBoolean("Cancelled",reward.cancelled());
                    var drops=new CompoundTag();
                    reward.items().forEach(drops::putInt);
                    r.put("Items",drops);
                    t.put("RewardV1",r);
                }
                if(trigger.chain().acceptedDeath()!=null)t.putUUID("AcceptedHeadDeath",trigger.chain().acceptedDeath());
            }
            if(trigger.chain()!=null && trigger.chain().minions().attempts()!=0) {
                var history=trigger.chain().minions();
                var minions=new CompoundTag();
                minions.putLong("Attempts",history.attempts());
                minions.putLong("Refused",history.refused());
                var entries=new ListTag();
                for(var entry:history.entries()) {
                    var e=new CompoundTag();
                    e.putUUID("Parent",entry.parent());
                    e.putUUID("Entity",entry.entity());
                    e.putString("Kind",entry.kind().name());
                    e.putString("State",entry.state().name());
                    entries.add(e);
                }
                minions.put("Entries",entries);
                t.put("Minions",minions);
            }
            tag.put("PumpkinTrigger",t);
        }
        if(record.bossDropPermit()!=null)tag.putString("BossDropPermit",record.bossDropPermit());
        ListTag bosses=new ListTag(); record.defeatedBosses().forEach(id->bosses.add(StringTag.valueOf(id)));tag.put("DefeatedBosses",bosses);
        return tag;
    }
    public static PortalRecord read(CompoundTag tag) {return read(tag,false);}
    static PortalRecord read(CompoundTag tag,boolean legacy) {
        for(String key:java.util.List.of("Destination","Selection","MachineOrigin"))
            if(tag.contains(key)&&!tag.contains(key,Tag.TAG_COMPOUND))throw new IllegalArgumentException("Invalid "+key);
        if(tag.contains("DefeatedBosses")&&(!(tag.get("DefeatedBosses") instanceof ListTag cleared)
                ||(!cleared.isEmpty()&&cleared.getElementType()!=Tag.TAG_STRING)))
            throw new IllegalArgumentException("Malformed saved boss completion list");
        PortalRecord.Destination destination=null;
        if(tag.contains("Destination",Tag.TAG_COMPOUND)) {
            var d=tag.getCompound("Destination");int[] b=d.getIntArray("Bounds");
            if(b.length!=6||!d.contains("Pocket",Tag.TAG_INT))throw new IllegalArgumentException("Invalid saved pocket identity or bounds");
            destination=new PortalRecord.Destination(d.getString("Dimension"),d.getInt("Pocket"),new BlockBounds(b[0],b[1],b[2],b[3],b[4],b[5]),readSite(d.getCompound("Arrival")));
        }
        Map<UUID,VisitLedger.Presence> visits=new LinkedHashMap<>();
        for(Tag child:tag.getList("Participants",Tag.TAG_COMPOUND)){
            var v=(CompoundTag)child;
            if(visits.put(v.getUUID("Player"),VisitLedger.Presence.valueOf(v.getString("State")))!=null)
                throw new IllegalArgumentException("Duplicate saved participant");
        }
        Set<String> bosses=new LinkedHashSet<>();for(Tag child:tag.getList("DefeatedBosses",Tag.TAG_STRING))bosses.add(child.getAsString());
        var kind=PortalKind.valueOf(tag.getString("Kind"));
        int tier=tag.getInt("Tier");
        var door=tag.contains("DoorType")?NaturalEntryPlan.Type.valueOf(tag.getString("DoorType")):NaturalEntryPlan.Type.standard(kind,tier);
        if(door.kind!=kind)throw new IllegalArgumentException("Saved door kind mismatch");
        var record=new PortalRecord(tag.getUUID("Id"),door,tier,readSite(tag.getCompound("Entrance")),
                tag.getLong("Seed"),PortalRecord.Phase.valueOf(tag.getString("Phase")),destination,tag.getString("Structure"),new VisitLedger(visits,tag.getBoolean("HasArrived")),bosses,tag.getString("Failure"));
        record.restoreAttempts(tag.getInt("Attempts"));
        if(tag.contains("BossDropPermit"))record.restoreBossDropPermit(tag.getString("BossDropPermit"));
        if(tag.contains("MachineOrigin",Tag.TAG_COMPOUND))record.restoreMachineOrigin(readSite(tag.getCompound("MachineOrigin")));
        if(tag.contains("Selection",Tag.TAG_COMPOUND)) {
            var s=tag.getCompound("Selection");
            if(s.contains("FieldV1")&&(!s.contains("FieldV1",Tag.TAG_STRING)||s.getString("FieldV1").isEmpty()))
                throw new IllegalArgumentException("Invalid field selection marker");
            boolean dense=s.contains("GarrisonEdition");
            if(dense&&(!s.contains("GarrisonEdition",Tag.TAG_INT)||s.getInt("GarrisonEdition")!=2))
                throw new IllegalArgumentException("Unsupported garrison edition");
            record.restoreSelection(new DungeonCatalog.Choice(s.getInt("Tier"),
                    DungeonSpecJson.readSnapshot(s.getString("Id"),JsonParser.parseString(s.getString("Snapshot")).getAsJsonObject()),
                    s.contains("Mechanics",Tag.TAG_STRING) ? MechanicRegistry.read(JsonParser.parseString(s.getString("Mechanics")).getAsJsonObject()) : null,
                    s.getString("FieldV1"),dense));
        }
        if(tag.contains("SpecialFamilies")) {
            if(!(tag.get("SpecialFamilies") instanceof ListTag rows) || rows.getElementType()!=Tag.TAG_COMPOUND)
                throw new IllegalArgumentException("Malformed special families");
            for(Tag entry:rows) {
                var row=(CompoundTag)entry;
                if(!(row.get("Members") instanceof ListTag members)
                        || (!members.isEmpty() && members.getElementType()!=Tag.TAG_STRING))
                    throw new IllegalArgumentException("Malformed special family members");
                var counts=new EnumMap<SpecialFamilyLedger.Result,Integer>(SpecialFamilyLedger.Result.class);
                for(var r:SpecialFamilyLedger.Result.values())if(row.contains(r.name())) {
                    if(!row.contains(r.name(),Tag.TAG_INT))throw new IllegalArgumentException("Invalid family counter");
                    counts.put(r,row.getInt(r.name()));
                }
                record.specialFamilies().restore(row.getUUID("Family"),row.getString("Root"),
                        members.stream().map(x->UUID.fromString(x.getAsString())).toList(),counts);
            }
        }
        if(tag.contains("Reinforcements")) {
            var history=tag.getCompound("Reinforcements");
            var ids=history.getList("Defeated",Tag.TAG_STRING);
            if(ids.isEmpty() || ids.size()>4 || !history.contains("Joined",Tag.TAG_INT) || !history.contains("Spent",Tag.TAG_INT))
                throw new IllegalArgumentException("Incomplete reinforcement history");
            record.reinforcements().restore(ids.stream().map(x->UUID.fromString(x.getAsString())).toList(),
                    history.getInt("Joined"),history.getInt("Spent"),record.reinforcementLimit());
        }
        for(Tag child:tag.getList("ReturnAnchors",Tag.TAG_COMPOUND)) {
            var a=(CompoundTag)child;var player=a.getUUID("Player");
            if(record.returnAnchor(player)!=null)throw new IllegalArgumentException("Duplicate return anchor");
            record.bindReturnAnchor(player,readAnchor(a.getCompound("Site"),
                    legacy && SourceDimensions.OVERWORLD.equals(record.entrance().dimension())));
            if((!legacy||a.contains("InLivingSpace"))&&!a.contains("InLivingSpace",Tag.TAG_BYTE))
                throw new IllegalArgumentException("Invalid living-space absence");
            if(a.getBoolean("InLivingSpace"))record.livingVisit(player,true);
        }
        for(Tag child:tag.getList("Exits",Tag.TAG_COMPOUND))record.registerExit(readSite((CompoundTag)child));
        if(tag.contains("InternalLinks") && (!(tag.get("InternalLinks") instanceof ListTag links)
                || (!links.isEmpty()&&links.getElementType()!=Tag.TAG_COMPOUND)))
            throw new IllegalArgumentException("Invalid saved native links");
        for(Tag child:tag.getList("InternalLinks",Tag.TAG_COMPOUND)) {
            var link=(CompoundTag)child;record.registerInternalLink(readSite(link.getCompound("Source")),readSite(link.getCompound("Target")));
        }
        if(tag.contains("ProtectedBlocks")) {
            if(!(tag.get("ProtectedBlocks") instanceof ListTag protection) || (!protection.isEmpty()&&protection.getElementType()!=Tag.TAG_COMPOUND)
                    || protection.size()>PortalRecord.MAX_PROTECTED_BLOCKS)
                throw new IllegalArgumentException("Invalid saved block protection");
            var positions=new java.util.ArrayList<PortalRecord.Site>();
            for(var child:protection) {
                var pos=(CompoundTag)child;
                for(var axis:java.util.List.of("X","Y","Z"))if(!pos.contains(axis,Tag.TAG_INT))
                    throw new IllegalArgumentException("Missing protected block coordinate");
                positions.add(readSite(pos));
            }
            record.restoreProtectedBlocks(positions);
        }
        if(tag.contains("PumpkinTrigger")) {
            var t=tag.getCompound("PumpkinTrigger");
            if(!t.contains("Pocket",Tag.TAG_INT) || !t.contains("X",Tag.TAG_INT) || !t.contains("Y",Tag.TAG_INT)
                    || !t.contains("Z",Tag.TAG_INT) || t.contains("Branch")!=t.contains("Entity")
                    || (t.contains("Entity") && !t.hasUUID("Entity")))throw new IllegalArgumentException("Invalid pumpkin trigger");
            var claim=t.hasUUID("Entity")?new PumpkinTrigger.Claim(PumpkinTrigger.Branch.valueOf(t.getString("Branch")),
                    t.getUUID("Entity")):null;
            var altar=new PumpkinTrigger(readSite(t),t.getInt("Pocket"),
                    PumpkinTrigger.State.valueOf(t.getString("State")),claim,readStages(t,claim),readMinions(t));
            if(t.contains("OperatorV1")){
                var operator=t.getCompound("OperatorV1");
                var step=operator.getString("Step");
                if(claim==null || !operator.hasUUID("Player") || !operator.hasUUID("Ticket")
                        || !claim.entity().equals(operator.getUUID("Ticket"))
                        || !claim.branch().name().equals(operator.getString("Branch"))
                        || !("PREPARED".equals(step) || "ADMISSION".equals(step)))
                    throw new IllegalArgumentException("Invalid pumpkin operator");
                altar.restoreOperator(operator.getUUID("Player"),"PREPARED".equals(step));
            }
            record.bindPumpkin(altar);
            if(t.contains("RewardV1")){
                var chain=record.pumpkin().chain();
                var r=t.getCompound("RewardV1");
                if(chain==null||!r.hasUUID("Head")||!r.contains("Items",Tag.TAG_COMPOUND)
                        ||!r.contains("Cancelled",Tag.TAG_BYTE)||(r.getByte("Cancelled")&~1)!=0)
                    throw new IllegalArgumentException("Malformed pumpkin receipt");
                var items=new TreeMap<String,Integer>();
                var drops=r.getCompound("Items");
                for(var key:drops.getAllKeys()){
                    if(!drops.contains(key,Tag.TAG_INT))throw new IllegalArgumentException("Invalid drop quantity");
                    items.put(key,drops.getInt(key));
                }
                if(!chain.reserve(new PumpkinChain.Reward(r.getUUID("Head"),r.getString("Type"),r.getBoolean("Cancelled"),items)))
                    throw new IllegalArgumentException("Pumpkin receipt belongs to a different head");
            }
            if(t.contains("AcceptedHeadDeath")) {
                var chain=record.pumpkin().chain();
                if(chain==null || !t.hasUUID("AcceptedHeadDeath") ||
                        !chain.acceptDeath(t.getUUID("AcceptedHeadDeath"),chain.type(PumpkinChain.Role.HEAD)))
                    throw new IllegalArgumentException("Invalid pumpkin head death");
            }
        }
        PumpkinSite.validateRestored(record);
        if(tag.contains("FieldTraceV1"))record.bindFieldTrace(FieldTraceNbt.read(tag.getCompound("FieldTraceV1")));
        if(tag.contains("ResidentsV1"))record.bindResidentTrace(ResidentTraceNbt.read(tag.getCompound("ResidentsV1")));
        return record;
    }
    private static PumpkinMinions.History readMinions(CompoundTag tag) {
        if(!tag.contains("Minions"))return PumpkinMinions.History.EMPTY;
        var t=tag.getCompound("Minions");
        if(!t.contains("Attempts",Tag.TAG_LONG) || t.getLong("Attempts")<=0 || !t.contains("Refused",Tag.TAG_LONG)
                || !(t.get("Entries") instanceof ListTag entries) || entries.size()>PumpkinMinions.MAX_HISTORY
                || (!entries.isEmpty() && entries.getElementType()!=Tag.TAG_COMPOUND))
            throw new IllegalArgumentException("Invalid pumpkin minion history");
        var saved=new ArrayList<PumpkinMinions.Entry>();
        for(int i=0;i<entries.size();i++) {
            var e=entries.getCompound(i);
            if(!e.hasUUID("Parent") || !e.hasUUID("Entity"))throw new IllegalArgumentException("Invalid pumpkin minion UUID");
            saved.add(new PumpkinMinions.Entry(e.getUUID("Parent"),e.getUUID("Entity"),
                    PumpkinMinions.Kind.valueOf(e.getString("Kind")),PumpkinMinions.State.valueOf(e.getString("State"))));
        }
        return new PumpkinMinions.History(saved,t.getLong("Attempts"),t.getLong("Refused"));
    }
    private static List<PumpkinChain.Entry> readStages(CompoundTag t,PumpkinTrigger.Claim claim) {
        if(!t.contains("Stages"))return List.of(); // Pre-chain isolated altars.
        if(claim==null || !(t.get("Stages") instanceof ListTag stages) || stages.isEmpty()
                || stages.size()>PumpkinChain.Role.values().length || stages.getElementType()!=Tag.TAG_COMPOUND)
            throw new IllegalArgumentException("Invalid pumpkin stages");
        var result=new ArrayList<PumpkinChain.Entry>();
        for(int i=0;i<stages.size();i++) {
            var e=stages.getCompound(i);
            var role=PumpkinChain.Role.valueOf(e.getString("Role"));
            if(!e.hasUUID("Parent") || !e.hasUUID("Entity") || !e.contains("Attempts",Tag.TAG_INT)
                    || !role.type(claim.branch()).equals(e.getString("Type")))
                throw new IllegalArgumentException("Invalid pumpkin stage identity");
            result.add(new PumpkinChain.Entry(role,e.getUUID("Parent"),e.getUUID("Entity"),e.getInt("Attempts"),
                    PumpkinChain.Status.valueOf(e.getString("Status"))));
        }
        return result;
    }
    static CompoundTag site(PortalRecord.Site site) {
        var tag=new CompoundTag();tag.putString("Dimension",site.dimension());tag.putInt("X",site.x());tag.putInt("Y",site.y());tag.putInt("Z",site.z());return tag;
    }
    // Only a pre-7 return anchor for a known overworld entrance can omit its dimension.
    // Never infer a missing site, travel source, landing or destination from its coordinates.
    static PortalRecord.Site readAnchor(CompoundTag tag,boolean legacyOverworld) {
        if(!tag.contains("X",Tag.TAG_INT) || !tag.contains("Y",Tag.TAG_INT) || !tag.contains("Z",Tag.TAG_INT))
            throw new IllegalArgumentException("Missing return anchor coordinates");
        if(legacyOverworld && !tag.contains("Dimension"))
            return new PortalRecord.Site(SourceDimensions.OVERWORLD,tag.getInt("X"),tag.getInt("Y"),tag.getInt("Z"));
        return readSite(tag);
    }
    static PortalRecord.Site readSite(CompoundTag tag) {
        if(!tag.contains("X",Tag.TAG_INT)||!tag.contains("Y",Tag.TAG_INT)||!tag.contains("Z",Tag.TAG_INT))
            throw new IllegalArgumentException("Missing saved site coordinates");
        if(!tag.contains("Dimension",Tag.TAG_STRING)||tag.getString("Dimension").isBlank())throw new IllegalArgumentException("Missing saved dimension");
        return new PortalRecord.Site(tag.getString("Dimension"),tag.getInt("X"),tag.getInt("Y"),tag.getInt("Z"));
    }
}
