package dev.expedition.bridge.diagnostics;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.portal.SpawnGuardCounters;
import java.util.*;

/** Explicit immutable JSON observation, never a repair command or a statement that gameplay passed. */
public final class StateAuditSnapshot {
    private StateAuditSnapshot(){}
    public static JsonObject capture(Collection<PortalRecord> portals,Collection<TravelOperation> operations) {
        var root=new JsonObject();root.addProperty("reportSchema",2);root.addProperty("runtimeAcceptancePassed",false);
        root.addProperty("source","current_server_memory");
        root.add("spawnGuard",SpawnGuardCounters.snapshot());
        var limits=new JsonArray();
        for(var value:List.of("Only explicit apoTower observations include live frame, block and chest counts; no reward refresh verdict",
                "Boss IDs are recorded state, not proof of final-death handling",
                "Only resident links can be inspected. Actual travel and landing safety are not verified","No chunk loading or teleport performed"))limits.add(value);
        root.add("limitations",limits);
        var rows=new JsonArray();var ids=new HashSet<UUID>();
        portals.stream().sorted(Comparator.comparing(p->p.id().toString())).forEach(p->{
            ids.add(p.id());var row=new JsonObject();row.addProperty("id",p.id().toString());row.addProperty("kind",p.kind().name());
            row.addProperty("doorType",p.door().name());row.addProperty("phase",p.phase().name());row.addProperty("configuredTier",p.tier());row.addProperty("effectiveTier",p.effectiveTier());
            row.addProperty("seed",p.seed());row.addProperty("seedExact",Long.toString(p.seed()));row.addProperty("structure",p.structureId());row.addProperty("failure",p.failure());
            row.add("entrance",site(p.entrance()));
            if(p.destination()!=null) {
                var d=p.destination();var destination=new JsonObject();destination.addProperty("dimension",d.dimension());
                destination.addProperty("nativePocketId",d.nativePocketId());destination.add("arrival",site(d.arrival()));
                var b=d.bounds();var bounds=new JsonArray();for(int v:new int[]{b.minX(),b.minY(),b.minZ(),b.maxX(),b.maxY(),b.maxZ()})bounds.add(v);
                destination.add("bounds",bounds);row.add("destination",destination);
            }
            if(p.selection()!=null) {
                var selected=new JsonObject();selected.addProperty("id",p.selection().content().id());
                selected.addProperty("provider",p.selection().content().provider().name());selected.addProperty("target",p.selection().content().target());
                if(p.selection().dense())selected.addProperty("garrisonEdition",2);
                if(!p.selection().field().isEmpty())selected.addProperty("field",p.selection().field());
                row.add("selection",selected);
            }
            var participants=new JsonArray();p.visits().snapshot().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e->{
                var participant=new JsonObject();participant.addProperty("player",e.getKey().toString());participant.addProperty("presence",e.getValue().name());
                participant.addProperty("temporarilyInLivingSpace",p.inLivingSpace(e.getKey()));
                var anchor=p.returnAnchor(e.getKey());if(anchor!=null) {
                    participant.add("sourceAnchor",site(anchor));
                    // Legacy field name retained for existing readers; same value as sourceAnchor.
                    participant.add("overworldAnchor",site(anchor));
                }participants.add(participant);
            });row.add("participants",participants);
            // Include anchors even when participation has not yet been registered (e.g. an interrupted entry).
            var anchors=new JsonObject();p.returnAnchors().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e->anchors.add(e.getKey().toString(),site(e.getValue())));
            row.add("returnAnchors",anchors);
            var visitors=new JsonArray();p.livingVisitors().stream().sorted().forEach(id->visitors.add(id.toString()));row.add("livingVisitors",visitors);
            var exits=new JsonArray();p.exits().stream().sorted(Comparator.comparing(PortalRecord.Site::key)).forEach(s->exits.add(site(s)));row.add("exits",exits);
            var bosses=new JsonArray();p.defeatedBosses().stream().sorted().forEach(bosses::add);row.add("recordedDefeatedBossIds",bosses);
            if(p.bossDropPermit()!=null)row.addProperty("bossDropPermit",p.bossDropPermit());
            if(p.pumpkin()!=null) {
                var trigger=p.pumpkin();
                var altar=new JsonObject();
                altar.add("source",site(trigger.site()));
                altar.addProperty("pocket",trigger.pocket());
                altar.addProperty("state",trigger.state().name());
                if(PumpkinSite.selected(p)){
                    var ecology=new JsonObject();
                    ecology.addProperty("tier",p.effectiveTier());
                    ecology.addProperty("bossEnabled",PumpkinSite.active(p));
                    ecology.addProperty("coreProtected",PumpkinSite.protectedCell(p,trigger.site()));
                    ecology.addProperty("guardPoints",p.encounterConfig()==null?0:p.encounterConfig().battlePoints());
                    ecology.addProperty("bossReserve",PumpkinSite.active(p)?PumpkinSite.BOSS_POINTS:0);
                    int cap=trigger.claim()==null?0:PumpkinSite.limit(trigger.claim().branch());
                    ecology.addProperty("followerLimit",cap);
                    ecology.addProperty("followerSpent",trigger.chain()==null?0:PumpkinSite.spent(trigger.chain().minions()));
                    altar.add("ecologyV1",ecology);
                }
                if(trigger.claim()!=null) {
                    if(trigger.actor()!=null){
                        altar.addProperty("operatorUuid",trigger.actor().toString());
                        altar.addProperty("admissionStep",trigger.beforeAdmission()?"PREPARED":"ADMISSION");
                    }
                    altar.addProperty("branch",trigger.claim().branch().name());
                    altar.addProperty("rootType",trigger.claim().branch().root);
                    altar.addProperty("rootUuid",trigger.claim().entity().toString());
                    altar.addProperty("encounterId",PumpkinFinale.encounter(trigger.claim().branch()));
                    altar.addProperty("defeated",PumpkinFinale.completed(p));
                    var drops=trigger.chain()==null?null:trigger.chain().reward();
                    if(drops!=null){
                        var receipt=new com.google.gson.JsonObject();
                        receipt.addProperty("head",drops.head().toString());
                        receipt.addProperty("type",drops.type());
                        receipt.addProperty("cancelledAtObservation",drops.cancelled());
                        receipt.addProperty("stage",PumpkinFinale.completed(p)?"FINAL":
                                trigger.chain().acceptedDeath()!=null?"DEATH_ACCEPTED":"DROPS_OBSERVED");
                        var items=new com.google.gson.JsonObject();
                        drops.items().forEach(items::addProperty);
                        receipt.add("proposedItems",items);
                        altar.add("rewardV1",receipt);
                    }
                    if(trigger.chain()!=null && trigger.chain().acceptedDeath()!=null)
                        altar.addProperty("acceptedHeadDeathUuid",trigger.chain().acceptedDeath().toString());
                }
                var stages=new JsonArray();
                if(trigger.chain()!=null)for(var entry:trigger.chain().entries()) {
                    var stage=new JsonObject();
                    stage.addProperty("role",entry.role().name());
                    stage.addProperty("type",trigger.chain().type(entry.role()));
                    stage.addProperty("parentUuid",entry.parent().toString());
                    stage.addProperty("entityUuid",entry.entity().toString());
                    stage.addProperty("attempts",entry.attempts());
                    stage.addProperty("status",entry.status().name());
                    stages.add(stage);
                }
                altar.add("stageAdmissions",stages);
                if(trigger.chain()!=null) {
                    var ledger=trigger.chain().minions();
                    var stats=new JsonObject();
                    stats.addProperty("attempts",ledger.attempts());
                    stats.addProperty("refused",ledger.refused());
                    stats.addProperty("blocked",ledger.attempts()-ledger.refused()-ledger.entries().size());
                    stats.addProperty("pending",ledger.entries().size()-ledger.confirmed());
                    stats.addProperty("confirmed",ledger.confirmed());
                    stats.addProperty("occupied",ledger.occupied());
                    stats.addProperty("liveLimit",ledger.liveLimit());
                    stats.addProperty("totalLimit",ledger.totalLimit());
                    var members=new JsonArray();
                    for(var member:ledger.entries()) {
                        var e=new JsonObject();
                        e.addProperty("parentUuid",member.parent().toString());
                        e.addProperty("entityUuid",member.entity().toString());
                        e.addProperty("type",member.kind().type);
                        if(PumpkinSite.selected(p))e.addProperty("cost",PumpkinSite.cost(member.kind()));
                        e.addProperty("state",member.state().name());
                        members.add(e);
                    }
                    stats.add("members",members);
                    altar.add("minions",stats);
                }
                row.add("pumpkinTrigger",altar);
            }
            var cfg=p.encounterConfig();
            if(cfg!=null) {
                var reserve=new JsonObject();
                var history=p.reinforcements();
                reserve.addProperty("battlePoints",cfg.battlePoints());
                reserve.addProperty("sizeBonus",cfg.sizeBonus());
                reserve.addProperty("openingBudget",cfg.budget());
                reserve.addProperty("reservedPoints",cfg.reservePoints());
                reserve.addProperty("waveLimit",p.reinforcementLimit());
                reserve.addProperty("qualifyingDefeats",history.defeated().size());
                reserve.addProperty("wavesClaimed",history.claimed());
                reserve.addProperty("membersJoined",history.joined());
                reserve.addProperty("pointsSpent",history.spent());
                row.add("reinforcements",reserve);
            }
            var families=new JsonArray();
            p.specialFamilies().all().forEach((uuid,f)->{
                var family=new JsonObject();
                family.addProperty("family",uuid.toString());
                family.addProperty("root",f.root());
                family.addProperty("capacity",f.capacity());
                if(f.heir()!=null)family.addProperty("heir",f.heir().toString());
                var units=new JsonArray();
                f.members().forEach(id->units.add(id.toString()));
                family.add(f.split()?"adoptedChildren":"outstandingSummons",units);
                var outcomes=new JsonObject();
                for(var result:SpecialFamilyLedger.Result.values())
                    outcomes.addProperty(result.name(),f.outcomes().getOrDefault(result,0));
                family.add("outcomes",outcomes);
                family.addProperty("credited",p.reinforcements().defeated().contains(uuid));
                families.add(family);
            });
            row.add("specialFamilies",families);
            var window=new JsonObject();
            var counts=p.movement().snapshot();
            for(var signal:PocketMovement.Signal.values())window.addProperty(signal.name(),counts.getOrDefault(signal,0L));
            row.add("specialMobWindow",window);
            row.add("summonQuota",dev.expedition.bridge.portal.InstanceSpawnGuard.summonLedger(p.id()));
            row.addProperty("hasConfirmedArrival",p.visits().enteredBefore());row.addProperty("allParticipantsSafelyExited",p.visits().allSafelyExited());
            var links=new JsonArray();p.internalLinks().entrySet().stream().sorted(Comparator.comparing(e->e.getKey().key())).forEach(e->{
                var link=new JsonObject();link.add("source",site(e.getKey()));link.add("target",site(e.getValue()));links.add(link);
            });row.add("internalLinks",links);
            var protection=new JsonArray();p.protectedBlocks().stream().sorted(Comparator.comparing(PortalRecord.Site::key))
                    .forEach(pos->protection.add(site(pos)));row.add("protectedBlocks",protection);
            row.add("closureBlockers",closureBlockers(p));rows.add(row);
        });root.add("portals",rows);root.addProperty("portalCount",rows.size());
        var transits=new JsonArray();operations.stream().sorted(Comparator.comparing(o->o.id().toString())).forEach(o->{
            var row=new JsonObject();row.addProperty("id",o.id().toString());row.addProperty("player",o.player().toString());
            row.addProperty("portal",o.portal().toString());row.addProperty("portalPresentInSnapshot",ids.contains(o.portal()));
            row.addProperty("route",o.route().name());row.addProperty("outcome",o.outcome().name());row.addProperty("state",o.state().name());
            row.addProperty("releaseAfterTick",o.releaseAfter());row.add("source",site(o.source()));row.add("anchor",site(o.anchor()));
            if(o.landing()!=null)row.add("landing",site(o.landing()));transits.add(row);
        });root.add("travelOperations",transits);return root;
    }
    private static JsonArray closureBlockers(PortalRecord p) {
        var reasons=new JsonArray();
        if(!p.kind().closesAfterVisit()){reasons.add("permanent_exploration_entrance");return reasons;}
        if(p.phase()!=PortalRecord.Phase.READY && !(p.phase()==PortalRecord.Phase.NEW && p.kind()==PortalKind.UNSTABLE))reasons.add("phase_not_eligible_for_begin_close");
        if(!p.visits().enteredBefore())reasons.add("no_confirmed_arrival");
        if(!p.visits().allSafelyExited())reasons.add("participants_not_all_safely_exited");
        if(!p.livingVisitors().isEmpty())reasons.add("temporary_living_space_visit");
        return reasons;
    }
    public static JsonObject site(PortalRecord.Site s) {
        var json=new JsonObject();json.addProperty("dimension",s.dimension());json.addProperty("x",s.x());json.addProperty("y",s.y());json.addProperty("z",s.z());return json;
    }
}
