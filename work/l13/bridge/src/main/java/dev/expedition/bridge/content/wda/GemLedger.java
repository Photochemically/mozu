package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BuildingBudget.*;
import dev.expedition.bridge.domain.GemBudget.Decision;
import dev.expedition.bridge.domain.TechSupplies.Site;
import net.minecraft.nbt.*;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

/** One shared ledger per pocket dimension. A site is consumed before vanilla starts placing stacks. */
final class GemLedger extends SavedData {
    static final String NAME="expedition_gem_budget";
    static final String MARK="expedition_bridge:gem_source_v1";
    private int growthOrder,growthCredit;
    private final Map<UUID,Account> accounts=new HashMap<>();

    record Position(int x,int y,int z) {
        Position(Site s){this(s.x(),s.y(),s.z());}
    }

    enum Access { UNKNOWN, PLAYER, NO_PLAYER }
    private static final class Entry {
        FoundryBudget.Quota foundry;
        Access access=Access.UNKNOWN;
        Position peer;
        final String table;
        final long seed;
        boolean used;
        int cost;
        TechSupplies.Award bonus;
        boolean payable; // Only between this fill's signed receipt and the post-fill supply hook.
        int blockedLow,nuggets;
        boolean finalized,bonusPaid;
        Usage goods=Usage.ZERO;
        Entry(String table,long seed){this.table=table;this.seed=seed;}
    }

    static final class Account {
        final UUID id;
        final int pocket,tier;
        final boolean extended;
        int cap;
        private int bonusPoints;
        final String target;
        final GemBudget.Rules rules;
        private final Map<Position,Entry> entries=new LinkedHashMap<>();
        private int spent,mask,futureWeight,opened;
        private SiteEndowment initial;
        void endow(SiteEndowment value) {
            if(sealed||!extended||initial!=null||materials!=null||!ExternalLoot.supports(target))
                throw new IllegalStateException("Unexpected initial stock");
            initial=Objects.requireNonNull(value);
        }
        private long gateSeed;
        private Usage limits,paid=Usage.ZERO;
        private MaterialReceipt materials;
        private FieldStock field;
        private int crates;
        void beginField(PortalRecord portal){
            if(sealed || field!=null || !rules.settlement() || !TechClaim.matches(portal,target,PortalRecord.Phase.GENERATING)
                    || !portal.id().equals(id) || portal.seed()!=gateSeed || portal.effectiveTier()!=tier
                    || portal.destination().nativePocketId()!=pocket || portal.selection().field().isEmpty())
                throw new IllegalArgumentException("Invalid field owner");
            field=new FieldStock(target,tier,portal.selection().hasHouse()
                    ?FieldTemplates.house(portal.selection().field(),gateSeed).id():"",gateSeed);
        }
        boolean fieldReady(){return field!=null&&!field.empty();}
        private int reserved36(){return bonusPoints*BuildingBudget.UNIT+(field==null?0:field.house36());}
        boolean permits(String grave){
            if(sealed||field==null)return false;
            int gates=materials==null?gates(Set.of()):mask;
            return field.permits(grave,materials==null?Usage.ZERO:materials.debit(),bonusPoints*BuildingBudget.UNIT,
                    BuildingBudget.limits(units(),tier,gates));
        }
        void memorial(String grave){
            if(!permits(grave))throw new IllegalStateException("Cannot fund field memorial");
            field.record(grave);
        }
        private boolean sealed;
        private GrowthFloor floor;
        void enableFloor() {
            if(sealed||!rules.settlement()||tier<3||tier>5||floor!=null)
                throw new IllegalStateException("Invalid growth opt-in");
            floor=GrowthFloor.ARMED;
        }
        private boolean detailed(){return extended||floor!=null;}
        private Entry floorSite() {
            if(floor.site()<0||floor.site()>=entries.size())throw new IllegalArgumentException("Invalid growth site");
            return new ArrayList<>(entries.values()).get(floor.site());
        }
        private void validateFloor() {
            if(floor==null||floor.state()==GrowthFloor.State.ARMED)return;
            var e=floorSite();
            if(!e.used||!e.finalized||e.nuggets!=0
                    ||(floor.charged()&&(e.goods.units()<GrowthFloor.COST||e.goods.growth()<1))
                    ||(floor.state()==GrowthFloor.State.EXISTING&&paid.growth()<1))
                throw new IllegalArgumentException("Missing growth debit or final receipt");
        }

        Account(PortalRecord p,GemBudget.Rules rules) {
            this(p.id(),p.destination().nativePocketId(),p.effectiveTier(),p.structureId(),rules);
            gateSeed=p.seed();
        }
        private Account(UUID id,int pocket,int tier,String target,GemBudget.Rules rules) {
            this.id=id;this.pocket=pocket;this.tier=tier;this.target=target;this.rules=rules;
            extended=rules.settlement() && TierCatalog.supports(target);
            if(extended)TierCatalog.units(target,tier,1);
            else cap=rules.cap(target,tier);
        }

        private boolean matches(PortalRecord portal,Site site,PortalRecord.Phase phase) {
            return TechClaim.matches(portal,target,phase) && portal.id().equals(id)
                    && portal.destination().nativePocketId()==pocket && portal.effectiveTier()==tier
                    && (field==null||field.matches(portal))
                    && portal.destination().bounds().contains(site.x(),site.y(),site.z());
        }

        private boolean eligible(String table) {
            if(EngineerLoot.ROOT.equals(table))return field!=null && crates<field.crates();
            return extended?TierCatalog.eligible(target,table):GemBudget.eligible(target,table);
        }
        // Supply pilots overlap only fixed-size targets. Never stamp an unfunded award.
        boolean fund(TechSupplies.Award bonus) {
            var site=bonus.site();
            Entry e=entries.get(new Position(site));
            if(!extended || sealed || materials!=null || e==null || e.bonus!=null || !e.table.equals(site.table())
                    || !TechSupplies.eligible(target,e.table))return false;
            int points=TierCatalog.bonus(bonus,tier);
            if(reserved36()+points*BuildingBudget.UNIT>units())return false;
            e.bonus=bonus;
            bonusPoints+=points;
            return true;
        }
        boolean stamp(PortalRecord portal,Site site,long seed,CompoundTag data) {
            boolean career=EngineerLoot.ROOT.equals(site.table());
            if(sealed || (materials!=null&&!career) || data.contains(MARK) || !matches(portal,site,PortalRecord.Phase.GENERATING)
                    || !eligible(site.table())
                    || entries.putIfAbsent(new Position(site),new Entry(site.table(),seed))!=null)return false;
            if(career)crates++;
            var mark=new CompoundTag();
            mark.putUUID("Portal",id);mark.putInt("Pocket",pocket);
            mark.putInt("X",site.x());mark.putInt("Y",site.y());mark.putInt("Z",site.z());
            data.put(MARK,mark);
            return true;
        }
        void expectPeer(Site site,Position neighbour) {
            var from=new Position(site);var row=entries.get(from);
            if(sealed || materials!=null || row==null || !row.table.equals(site.table()) || row.peer!=null
                    || !adjacent(from,neighbour))throw new IllegalArgumentException("Invalid signed chest peer");
            row.peer=neighbour;
        }
        int count(){return entries.size();}
        private boolean empty(){
            return count()==0&&materials==null&&!fieldReady()&&(initial==null||initial.foundry()==null);
        }
        private static UUID ticket(Position p){
            return new UUID(((long)p.x<<32)|(p.z&0xffffffffL),p.y);
        }
        private void foundryShares(){
            var receipt=initial.foundry();
            if(!rootCounts().equals(receipt.tables()))throw new IllegalArgumentException("Foundry chest tables changed");
            var boxes=new ArrayList<FoundryBudget.Chest>();
            entries.forEach((p,e)->boxes.add(new FoundryBudget.Chest(ticket(p),e.table,e.seed)));
            var shares=FoundryBudget.shares(boxes,FoundrySite.keep(tier,receipt.original()));
            entries.forEach((p,e)->e.foundry=FoundrySite.allowance(tier,shares.get(ticket(p))));
        }
        private Map<String,Integer> rootCounts(){
            var actual=new TreeMap<String,Integer>();
            entries.values().forEach(e->actual.merge(e.table,1,Integer::sum));
            return actual;
        }
        int bonusPoints(){return bonusPoints;}
        int totalUnits(){return limits==null?0:limits.units();}
        int remainingUnits(){return limits==null?0:limits.units()-paid.units()-(spent+bonusPoints)*BuildingBudget.UNIT;}
        int remaining(){return limits==null?cap-spent:Math.min(cap-spent,remainingUnits()/BuildingBudget.UNIT);}
        private int units(){return extended?TierCatalog.units(target,tier,Math.max(1,count()-crates)):GemBudget.units(target,tier);}
        private int gates(Set<Group> physical) {
            return BuildingBudget.gates(entries.values().stream().map(e->e.table)
                    .filter(table->!EngineerLoot.ROOT.equals(table)).sorted().toList(),tier,gateSeed,physical);
        }
        MaterialReceipt prepare(PortalRecord portal,StructureMaterials.Rules policy,
                                Collection<StructureMaterials.Source> blocks,List<MaterialReceipt.Evidence> observations) {
            return prepare(portal,policy,blocks,observations,Map.of());
        }
        private boolean free(long pos) {
            var p=net.minecraft.core.BlockPos.of(pos);
            return !entries.containsKey(new Position(p.getX(),p.getY(),p.getZ()));
        }
        MaterialReceipt prepare(PortalRecord portal,StructureMaterials.Rules policy,
                                Collection<StructureMaterials.Source> blocks,List<MaterialReceipt.Evidence> observations,
                                Map<HarvestBudget.Kind,long[]> input) {
            if(sealed || materials!=null || !rules.settlement() || !TechClaim.matches(portal,target,PortalRecord.Phase.GENERATING)
                    || !id.equals(portal.id()) || gateSeed!=portal.seed()
                    || portal.effectiveTier()!=tier || portal.destination().nativePocketId()!=pocket)
                throw new IllegalStateException("Invalid structure owner");
            var bounds=portal.destination().bounds();
            for(var block:blocks) {
                var pos=block.pos();
                if(!bounds.contains(pos.x(),pos.y(),pos.z()) || entries.containsKey(new Position(pos.x(),pos.y(),pos.z())))
                    throw new IllegalArgumentException("Invalid structure source");
            }
            for(var observation:observations) {
                var pos=observation.pos();
                if(!bounds.contains(pos.x(),pos.y(),pos.z()))
                    throw new IllegalArgumentException("Escaped structure observation");
            }
            var groups=policy.settle()?DisplayRewards.groups(observations):EnumSet.noneOf(Group.class);
            if(policy.settle() && blocks.stream().anyMatch(s->s.kind().apex()))groups.add(Group.APEX);
            mask=gates(groups);
            int reserved=reserved36();
            materials=MaterialReceipt.allocate(policy,blocks,observations,tier,BuildingBudget.limits(units(),tier,mask),
                    reserved,observations.stream().anyMatch(e->e.entity()!=null),input,id->{
                        var p=net.minecraft.core.BlockPos.of(id);
                        return bounds.contains(p.getX(),p.getY(),p.getZ()) && free(id);
                    });
            materials.validateTarget(target);
            return materials;
        }
        private void seal(boolean restoring) {
            if(rules.settlement()) {
                if(!restoring && materials==null)mask=gates(Set.of());
                int units=units();
                var ship=SkySite.find(target);
                if(extended)cap=(units-(KayraSite.target(target)?KayraSite.allowance36(tier):ship==null?0:ship.allowance36(tier)))*rules.percent()/3600;
                if(ExternalLoot.supports(target)) {
                    if(initial==null||materials!=null||!extended||bonusPoints!=0)
                        throw new IllegalArgumentException("Missing external stock or conflicting settlement");
                    initial.validate(target,tier,count(),cap);
                    if(initial.foundry()!=null)foundryShares();
                    if(KayraSite.target(target)||ship!=null||AviarySite.target(target)){
                        var boxes=new ArrayList<FoundryBudget.Chest>();
                        entries.forEach((p,e)->boxes.add(new FoundryBudget.Chest(ticket(p),e.table,e.seed)));
                        var shares=KayraSite.target(target)?KayraSite.shares(tier,boxes):ship!=null?ship.shares(tier,boxes):AviarySite.shares(tier,boxes);
                        entries.forEach((p,e)->e.foundry=shares.get(ticket(p)));
                    }
                    if(initial.mining()!=null&&!rootCounts().equals(initial.mining().tables()))
                        throw new IllegalArgumentException("Mine originals differ from registered tables");
                    if(DarkSite.target(target)&&!rootCounts().equals(DarkSite.ROOTS))
                        throw new IllegalArgumentException("Tower table mix changed");
                    var fleet=FleetSite.find(target);
                    if(fleet!=null){
                        if(!rootCounts().equals(fleet.roots))throw new IllegalArgumentException("Fleet table mix changed");
                    }
                    spent=Math.addExact(spent,initial.gems());
                    paid=new Usage(initial.stock36(),0,0,0,0,0,0,0,0);
                }
                if(spent>cap)throw new IllegalArgumentException("Gem cap exceeded");
                limits=BuildingBudget.limits(units,tier,mask);
                if(materials!=null) {
                    paid=materials.debit();
                    if(!paid.fits(limits) || remainingUnits()<0)throw new IllegalArgumentException("Invalid structure debit");
                }
                if(field!=null){
                    field.validate(crates,paid,bonusPoints*BuildingBudget.UNIT,limits);
                    paid=paid.plus(field.debit());
                }
                if(floor!=null&&floor.charged())limits=GrowthFloor.allowOne(limits);
                for(var e:entries.values()) {
                    if(!e.goods.fits(limits))throw new IllegalArgumentException("Invalid site usage");
                    if(!e.used)futureWeight+=BuildingBudget.weight(e.table);
                    else opened++;
                    paid=paid.plus(e.goods);
                    if(!paid.fits(limits) || remainingUnits()<0)throw new IllegalArgumentException("Overspent building");
                }
            }
            validateFloor();
            sealed=true;
        }
    }

    boolean register(Account a) {
        if(a.sealed || a.empty() || accounts.containsKey(a.id))return false;
        a.seal(false);
        accounts.put(a.id,a);
        setDirty();
        return true;
    }

    static UUID marker(CompoundTag data,Site site,PortalRecord portal) {
        return sourceOwner(data.getCompound(MARK),site,portal);
    }
    private static UUID sourceOwner(CompoundTag m,Site site,PortalRecord portal) {
        if(portal==null || portal.destination()==null || !m.hasUUID("Portal"))return null;
        for(String key:List.of("X","Y","Z","Pocket"))if(!m.contains(key,Tag.TAG_INT))return null;
        if(m.getInt("X")!=site.x() || m.getInt("Y")!=site.y() || m.getInt("Z")!=site.z()
                || m.getInt("Pocket")!=portal.destination().nativePocketId())return null;
        return m.getUUID("Portal");
    }

    final class Receipt {
        final Decision decision;
        final Account account;
        private final Entry entry;
        private boolean closed,reserved;
        private final int ordinal;
        Receipt(Account a,Entry e,Decision decision) {
            this.account=a;this.entry=e;this.decision=decision;this.ordinal=a.opened;
        }
        void accessed(boolean withPlayer) {
            if(decision==Decision.REPLAY || closed || entry.access!=Access.UNKNOWN)return;
            entry.access=withPlayer?Access.PLAYER:Access.NO_PLAYER;
            setDirty();
        }
        boolean reject(){return decision==Decision.OVER_BUDGET || decision==Decision.OVER_TIER || decision==Decision.REPLAY;}
        // Only reachable after matching owner, pocket, coordinates, table and seed.
        // Discard the new roll, never touch the inventory or another container.
        boolean suppressReplay(List<?> generated) {
            if(!account.rules.settlement()||decision!=Decision.REPLAY)return false;
            generated.clear();
            return true;
        }
        boolean awaitingGrowth() {
            return closed&&reserved&&entry.finalized&&entry.nuggets==0&&account.floor==GrowthFloor.ARMED;
        }
        void growth(int empty,int size,java.util.function.BooleanSupplier place) {
            if(!awaitingGrowth()||empty<0||empty>=size)return;
            var a=account;
            // A pending native reservation is not a delivered growth drop.
            if(a.entries.values().stream().anyMatch(e->e.used&&!e.finalized&&e.goods.growth()>0))return;
            boolean existing=a.paid.growth()>0;
            if(!existing&&(empty<1+(entry.bonus==null?0:1)
                    ||!GrowthFloor.affordable(a.tier,a.limits,a.paid,a.spent+a.bonusPoints,
                        entry.table,a.futureWeight,a.target)))return;
            var ticket=GrowthFloor.next(a.tier,Math.incrementExact(growthOrder),growthCredit,
                    new ArrayList<>(a.entries.values()).indexOf(entry),existing);
            growthOrder=ticket.order();
            growthCredit=ticket.after();
            a.floor=ticket;
            setDirty();
            if(!ticket.charged())return;
            var charge=new Usage(GrowthFloor.COST,1,0,0,0,0,0,0,0);
            a.limits=GrowthFloor.allowOne(a.limits);
            a.paid=a.paid.plus(charge);
            entry.goods=entry.goods.plus(charge);
            // Debit before any inventory callback. Ambiguous writes stay HELD,
            // including a save inside the callback. Never issue them twice.
            if(place.getAsBoolean()) {
                a.floor=ticket.placed();
                setDirty();
            }
        }
        boolean settlesGoods(){return account.rules.settlement();}
        FoundryBudget.Quota quota(){return entry.foundry;}
        boolean career(){return EngineerLoot.ROOT.equals(entry.table);}
        Plan hold(List<Line> lines) {return hold(lines,0);}
        Plan hold(List<Line> lines,int restricted) {
            if(closed || reserved || !settlesGoods())throw new IllegalStateException("Invalid goods reservation");
            reserved=true;
            if(decision==Decision.REPLAY)return BuildingBudget.plan(lines,account.limits,account.limits,0,1,0);
            var plan=BuildingBudget.plan(lines,account.limits,account.paid,account.spent+account.bonusPoints,
                    BuildingBudget.weight(entry.table),account.futureWeight,account.extended?account.target:null,ordinal);
            entry.goods=plan.held();
            entry.nuggets=plan.nuggets();
            entry.blockedLow=restricted;
            account.paid=account.paid.plus(entry.goods);
            setDirty();
            return plan;
        }
        int finish(boolean delivered){return finish(delivered,Usage.ZERO);}
        int finish(boolean delivered,Usage actual) {
            if(closed || decision==Decision.REPLAY)return 0;
            var refund=entry.goods.minus(actual);
            if(!actual.fits(entry.goods) || !refund.fits(entry.goods))
                throw new IllegalArgumentException("Invalid goods delivery");
            closed=true;
            entry.finalized=true;
            setDirty();
            entry.payable=entry.bonus!=null;
            if(!refund.equals(Usage.ZERO)) {
                account.paid=account.paid.minus(refund);
                entry.goods=actual;
                setDirty();
            }
            if(decision==Decision.HOLD && !delivered) {
                account.spent-=entry.cost;
                entry.cost=0;
                setDirty();
            }
            return entry.cost;
        }
    }

    boolean lid(PortalRecord portal,Site site,CompoundTag data,CompoundTag unopened) {
        boolean used=unopened==null;
        if(data.contains(MARK)==used || data.contains(TreasureLid.OPENED)!=used)return false;
        var owner=sourceOwner(data.getCompound(used?TreasureLid.OPENED:MARK),site,portal);
        var a=accounts.get(owner);
        if(a==null || !a.matches(portal,site,PortalRecord.Phase.READY))return false;
        if(!TreasureLid.eligible(site.table()) || !a.eligible(site.table()))return false;
        var e=a.entries.get(new Position(site));
        return e!=null && e.peer==null && e.used==used && e.table.equals(site.table())
                && (used || e.table.equals(unopened.getString("LootTable")) && e.seed==unopened.getLong("LootTableSeed"));
    }

    boolean pending(PortalRecord portal,Site site,long seed,UUID marker) {
        Account a=accounts.get(marker);
        if(a==null || !a.matches(portal,site,PortalRecord.Phase.READY))return false;
        Entry e=a.entries.get(new Position(site));
        return e!=null && !e.used && e.table.equals(site.table()) && e.seed==seed;
    }

    boolean conflictsWithRecovery(UUID portal,int pocket){
        return accounts.containsKey(portal)||accounts.values().stream().anyMatch(a->a.pocket==pocket);
    }
    int available(UUID owner){var a=accounts.get(owner);return a==null?0:a.remaining();}

    Receipt open(PortalRecord portal,Site site,long seed,UUID marker,int price) {
        Account a=accounts.get(marker);
        if(a==null || !a.matches(portal,site,PortalRecord.Phase.READY))return null;
        Entry e=a.entries.get(new Position(site));
        if(e==null || !e.table.equals(site.table()) || e.seed!=seed)return null;
        if(e.used)return new Receipt(a,e,Decision.REPLAY);
        Decision decision=GemBudget.decide(a.tier,a.remaining(),price);
        e.used=true;
        if(a.rules.settlement()){
            a.futureWeight-=BuildingBudget.weight(e.table);
            a.opened++;
        }
        if(decision==Decision.HOLD) {
            e.cost=price;
            a.spent+=price;
        }
        setDirty();
        return new Receipt(a,e,decision);
    }

    // Only the same signed fill may spend this reservation. Never reopen a bonus after a reload.
    boolean deliver(PortalRecord portal,TechSupplies.Award award,java.util.function.BooleanSupplier place) {
        Account a=accounts.get(portal.id());
        if(a==null || !a.extended || !a.matches(portal,award.site(),PortalRecord.Phase.READY))return false;
        var e=a.entries.get(new Position(award.site()));
        if(e==null || !e.used || !e.payable || !award.equals(e.bonus))return false;
        e.payable=false;
        if(place.getAsBoolean()) {
            e.bonusPaid=true;
            setDirty();
            return true;
        }
        a.bonusPoints-=TierCatalog.bonus(e.bonus,a.tier);
        e.bonus=null;
        setDirty();
        return false;
    }

    private static boolean adjacent(Position p,Position q) {
        return p.y==q.y && Math.abs((long)p.x-q.x)+Math.abs((long)p.z-q.z)==1;
    }
    private static JsonObject at(Position p) {
        var row=new JsonObject();row.addProperty("x",p.x);row.addProperty("y",p.y);row.addProperty("z",p.z);
        return row;
    }
    private static String status(Entry e) {
        return e.used?e.access.name().toLowerCase(Locale.ROOT):"pending";
    }
    private static JsonObject accessReport(Account a) {
        var out=new JsonObject();var pairs=new JsonArray();var candidates=new JsonArray();
        int player=0,automatic=0,unknown=0,together=0,single=0,unpaired=0,count=0;
        for(var link:a.entries.entrySet()) {
            var p=link.getKey();var row=link.getValue();
            if(row.used)switch(row.access) {
                case PLAYER -> player++;
                case NO_PLAYER -> automatic++;
                case UNKNOWN -> unknown++;
            }
            else if(candidates.size()<8) {
                var sample=at(p);sample.addProperty("table",row.table);candidates.add(sample);
            }
            if(row.peer==null)continue;
            var other=a.entries.get(row.peer);
            if(other==null || !p.equals(other.peer)){unpaired++;continue;}
            if(p.x>row.peer.x || p.z>row.peer.z)continue;
            count++;
            if(row.used && other.used)together++;
            if(row.used!=other.used)single++;
            if(pairs.size()>=64)continue;
            var left=at(p);var right=at(row.peer);
            left.addProperty("table",row.table);left.addProperty("access",status(row));
            right.addProperty("table",other.table);right.addProperty("access",status(other));
            left.add("peer",right);pairs.add(left);
        }
        out.addProperty("player",player);out.addProperty("noPlayer",automatic);out.addProperty("unknown",unknown);
        out.addProperty("signedPairs",count);out.addProperty("bothUsed",together);out.addProperty("oneUsed",single);
        out.addProperty("unpairedHalves",unpaired);out.addProperty("pairsTruncated",pairs.size()<count);
        out.add("pairs",pairs);out.add("pendingExamples",candidates);
        return out;
    }

    // Read the signed account only. No chunk access, inventory reads, player identifiers or future rolls.
    JsonObject snapshot(PortalRecord portal) {
        var out=new JsonObject();
        var a=accounts.get(portal.id());
        if(a==null) {out.addProperty("status","unregistered");return out;}
        if(!TechClaim.matches(portal,a.target,PortalRecord.Phase.READY)
                || portal.destination().nativePocketId()!=a.pocket || a.tier!=portal.effectiveTier()
                || a.field!=null&&!a.field.matches(portal)) {
            out.addProperty("status","mismatch");return out;
        }
        out.addProperty("status","registered");
        out.addProperty("mode",a.extended?"tiers":a.rules.settlement()?"settlement":"gems");
        out.addProperty("tier",a.tier);out.addProperty("target",a.target);
        if(a.floor!=null) {
            var report=a.floor.report();
            if(a.floor.site()>=0)report.add("site",at(new ArrayList<>(a.entries.keySet()).get(a.floor.site())));
            out.add("growthFloor",report);
        }
        out.addProperty("signedSites",a.count());out.add("access",accessReport(a));
        if(a.initial!=null)out.add("initial",a.initial.snapshot());
        var ship=SkySite.find(a.target);
        boolean keep=KayraSite.target(a.target);
        if(keep||ship!=null||AviarySite.target(a.target)){
            var bird=new JsonObject();
            if(keep){
                bird.addProperty("allowance36",KayraSite.allowance36(a.tier));
                bird.addProperty("potions",KayraSite.potions(a.tier));
                for(var block:List.of("bookshelf","coal_block","gold_block","magma_block","raw_iron_block"))
                    bird.addProperty(block,KayraSite.keep(block,a.tier));
            }else if(ship==null)bird.addProperty("shelves",AviarySite.shelves(a.tier));
            else{
                bird.addProperty("ship",ship.name);bird.addProperty("allowance36",ship.allowance36(a.tier));
                for(var block:List.of("gold_block","coal_block","bone_block"))
                    bird.addProperty(block,ship.keep(block,a.tier));
            }
            bird.addProperty("diamonds",a.entries.values().stream().mapToInt(e->e.foundry.diamonds()).sum());
            bird.addProperty("fragments",a.entries.values().stream().mapToInt(e->e.foundry.fragments()).sum());
            var tables=new JsonObject();
            a.rootCounts().forEach(tables::addProperty);
            bird.add("tables",tables);
            out.add(keep?"kayra":ship==null?"aviary":"airship",bird);
        }
        if(a.initial!=null&&a.initial.mining()!=null)out.add("mining",a.initial.mining().snapshot(a.tier));
        if(a.initial!=null&&a.initial.foundry()!=null){
            var forge=a.initial.foundry().snapshot(a.tier);
            forge.addProperty("chestFragments",a.entries.values().stream().mapToInt(e->e.foundry.fragments()).sum());
            forge.addProperty("chestDiamonds",a.entries.values().stream().mapToInt(e->e.foundry.diamonds()).sum());
            out.add("foundry",forge);
        }
        if(DarkSite.target(a.target)||FleetSite.find(a.target)!=null) {
            var mix=new JsonObject();
            a.rootCounts().forEach(mix::addProperty);
            out.add("signedTables",mix);
            out.addProperty("salvageIncluded36",DarkSite.target(a.target)?207:FleetSite.find(a.target).salvage36());
        }
        if(a.field!=null){
            int opened=0,charged=0;
            var sites=new JsonArray();
            for(var pair:a.entries.entrySet()){
                var e=pair.getValue();
                if(!EngineerLoot.ROOT.equals(e.table))continue;
                var site=at(pair.getKey());
                site.addProperty("used",e.used);
                sites.add(site);
                if(e.used){
                    opened++;
                    charged+=e.goods.units()+e.cost*BuildingBudget.UNIT;
                }
            }
            out.add("careerSites",sites);
            out.add("field",a.field.snapshot(opened,charged));
        }
        out.addProperty("gemCap",a.cap);out.addProperty("gemDebits",a.spent);
        if(a.rules.settlement()) {
            int structure=a.materials==null?0:a.materials.debit().units();
            out.addProperty("cap36",a.totalUnits());out.addProperty("goods36",a.paid.units()-structure);
            if(a.materials!=null) {
                out.addProperty("structure36",structure);
                out.add("structureMaterials",a.materials.snapshot());
            }
            out.addProperty("supply36",a.bonusPoints*BuildingBudget.UNIT);
            out.addProperty("remaining36",a.remainingUnits());
            out.addProperty("growth",a.paid.growth());out.addProperty("apex",a.paid.apex());
            out.addProperty("artifact",a.paid.artifact());out.addProperty("gear",a.paid.gear());
            out.addProperty("looseDiamonds",a.paid.loose());out.addProperty("recoverableTotal",a.paid.potential());
        }
        int used=0,pending=0,blocked=0,nuggets=0,supplyPaid=0;
        var rows=new JsonArray();
        for(var pair:a.entries.entrySet()) {
            var e=pair.getValue();
            if(!e.used)continue;
            used++;
            blocked+=e.blockedLow;
            if(e.finalized && e.nuggets>0)nuggets+=e.goods.units()/24;
            if(e.bonusPaid)supplyPaid+=TierCatalog.bonus(e.bonus,a.tier);
            if(a.detailed() && (!e.finalized || (e.bonus!=null && !e.bonusPaid)))pending++;
            if(rows.size()>=256)continue;
            var pos=pair.getKey();
            var row=new JsonObject();
            row.addProperty("x",pos.x);row.addProperty("y",pos.y);row.addProperty("z",pos.z);
            row.addProperty("table",e.table);row.addProperty("gemPoints",e.cost);
            row.addProperty("access",status(e));
            if(e.foundry!=null){
                row.addProperty("fragmentQuota",e.foundry.fragments());
                row.addProperty("diamondQuota",e.foundry.diamonds());
            }
            if(a.rules.settlement())row.addProperty("goods36",e.goods.units());
            if(a.detailed()) {
                row.addProperty("finalized",e.finalized);row.addProperty("blockedLow",e.blockedLow);
                row.addProperty("offeredGoldNuggets",e.nuggets);
                row.addProperty("supplyPaid",e.bonusPaid);
                if(e.bonus!=null)row.addProperty("supply36",TierCatalog.bonus(e.bonus,a.tier)*BuildingBudget.UNIT);
            }
            rows.add(row);
        }
        out.addProperty("usedSites",used);out.addProperty("truncated",rows.size()<used);out.add("used",rows);
        if(a.detailed()) {
            out.addProperty("pendingSites",pending);out.addProperty("blockedLow",blocked);
            out.addProperty("deliveredGoldNuggets",nuggets);
            out.addProperty("supplyPaid36",supplyPaid*BuildingBudget.UNIT);
        }
        return out;
    }

    @Override public CompoundTag save(CompoundTag root) {
        boolean shared=accounts.values().stream().anyMatch(a->a.rules.settlement());
        boolean extended=accounts.values().stream().anyMatch(a->a.extended);
        int mode=accounts.values().stream().filter(a->a.materials!=null).mapToInt(a->a.materials.mode()).max().orElse(0);
        int armed=(int)accounts.values().stream().filter(a->a.floor!=null).count();
        int fields=(int)accounts.values().stream().filter(a->a.field!=null).count();
        root.putInt("Version",fields>0?9:armed>0?8:mode>0?mode+1:extended?3:shared?2:1);
        if(fields>0)root.putInt("FieldCount",fields);
        if(armed>0 || fields>0) {
            root.putInt("GrowthCount",armed);
            root.putInt("GrowthOrder",growthOrder);
            root.putInt("GrowthCredit",growthCredit);
        }
        ListTag groups=new ListTag();
        for(var a:accounts.values()) {
            var n=new CompoundTag();
            n.putUUID("Portal",a.id);n.putInt("Pocket",a.pocket);n.putInt("Tier",a.tier);
            n.putString("Target",a.target);n.putInt("Share",a.rules.percent());
            if(shared)n.putInt("Mode",a.materials!=null?a.materials.mode():a.extended?2:a.rules.settlement()?1:0);
            if(a.extended || a.materials!=null)n.putInt("Total36",a.limits.units());
            if(a.floor!=null)n.put("Growth",a.floor.save());
            if(a.initial!=null)n.put("InitialV1",a.initial.save());
            if(a.field!=null)n.put("FieldV1",a.field.save());
            if(a.materials!=null)n.put("Materials",a.materials.save());
            if(a.rules.settlement())n.putInt("Gates",a.mask);
            var sites=new ListTag();
            a.entries.forEach((p,e)->{
                var s=new CompoundTag();
                s.putInt("X",p.x());s.putInt("Y",p.y());s.putInt("Z",p.z());
                s.putString("Table",e.table);s.putLong("Seed",e.seed);
                s.putBoolean("Used",e.used);s.putInt("Paid",e.cost);
                if(e.access!=Access.UNKNOWN)s.putString("Access",e.access.name());
                if(e.peer!=null)s.putIntArray("Peer",new int[]{e.peer.x,e.peer.y,e.peer.z});
                if(a.rules.settlement())s.putIntArray("Goods",e.goods.fields());
                if(a.detailed() && e.used) {
                    s.putInt("BlockedLow",e.blockedLow);
                    s.putInt("Nuggets",e.nuggets);
                    s.putBoolean("Final",e.finalized);
                    s.putBoolean("BonusPaid",e.bonusPaid);
                }
                if(e.bonus!=null) {
                    s.putString("Bonus",e.bonus.item());
                    s.putInt("BonusCount",e.bonus.count());
                }
                sites.add(s);
            });
            n.put("Sites",sites);groups.add(n);
        }
        root.put("Accounts",groups);
        return root;
    }

    static GemLedger load(CompoundTag root) {
        var ledger=new GemLedger();
        int version=integer(root,"Version");
        var sequence=new TreeMap<Integer,GrowthFloor>();
        int armed=0;
        int fields=0;
        if(version<1 || version>9 || (version==9)!=root.contains("FieldCount")
                || version<8&&(root.contains("GrowthOrder")||root.contains("GrowthCredit")||root.contains("GrowthCount")))
            throw new IllegalArgumentException("Unsupported gem ledger");
        for(Tag tag:list(root,"Accounts")) {
            var n=(CompoundTag)tag;
            int mode=version==1?0:integer(n,"Mode");
            if(mode<0 || mode>6 || mode>=version || (mode>0)!=n.contains("Gates") || (version==1 && n.contains("Mode"))
                    || (mode>=2)!=n.contains("Total36") || (mode>=3)!=n.contains("Materials"))
                throw new IllegalArgumentException("Invalid ledger mode");
            var a=new Account(n.getUUID("Portal"),integer(n,"Pocket"),integer(n,"Tier"),
                    n.getString("Target"),new GemBudget.Rules(integer(n,"Share"),mode>0));
            if(mode<3 && a.extended!=(mode==2))throw new IllegalArgumentException("Wrong catalog");
            if(n.contains("InitialV1"))a.endow(SiteEndowment.load(n.getCompound("InitialV1")));
            if(n.contains("FieldV1")){
                if(version!=9||mode==0||ExternalLoot.supports(a.target))throw new IllegalArgumentException("Unexpected field profile");
                a.field=FieldStock.load(a.target,a.tier,n.getCompound("FieldV1"));
                fields++;
            }
            if(mode>0)a.mask=integer(n,"Gates");
            if(n.contains("Growth")) {
                if(version<8||!a.rules.settlement())throw new IllegalArgumentException("Unexpected growth profile");
                a.floor=GrowthFloor.load(n.getCompound("Growth"),a.tier);
                armed++;
                if(a.floor.order()>0&&sequence.putIfAbsent(a.floor.order(),a.floor)!=null)
                    throw new IllegalArgumentException("Duplicate growth serial");
            }
            for(Tag raw:list(n,"Sites")) {
                var s=(CompoundTag)raw;
                var pos=new Position(integer(s,"X"),integer(s,"Y"),integer(s,"Z"));
                Entry e=new Entry(s.getString("Table"),s.getLong("Seed"));
                e.cost=integer(s,"Paid");e.used=flag(s,"Used");
                if(s.contains("Access")) {
                    e.access=Access.valueOf(s.getString("Access"));
                    if(!e.used || e.access==Access.UNKNOWN)throw new IllegalArgumentException("Invalid fill context");
                }
                if(s.contains("Peer")) {
                    int[] v=s.getIntArray("Peer");
                    if(v.length!=3)throw new IllegalArgumentException("Bad peer coordinates");
                    e.peer=new Position(v[0],v[1],v[2]);
                    if(!adjacent(pos,e.peer))
                        throw new IllegalArgumentException("Bad signed chest peer");
                }
                if(mode>0)e.goods=Usage.from(s.getIntArray("Goods"));
                if((mode==0 && s.contains("Goods")) || ((!e.used || e.goods.units()==0) && !e.goods.equals(Usage.ZERO)))
                    throw new IllegalArgumentException("Unexpected goods debit");
                if(!s.contains("Seed",Tag.TAG_LONG) || !s.contains("Used",Tag.TAG_BYTE)
                        || !a.eligible(e.table) || a.entries.putIfAbsent(pos,e)!=null
                        || (e.cost!=0 && (!e.used || GemBudget.decide(a.tier,Integer.MAX_VALUE,e.cost)!=Decision.HOLD)))
                    throw new IllegalArgumentException("Invalid gem source");
                if(EngineerLoot.ROOT.equals(e.table)){
                    if(e.peer!=null)throw new IllegalArgumentException("Paired career crate");
                    a.crates++;
                }
                if(s.contains("Bonus") || s.contains("BonusCount")) {
                    var site=new Site(pos.x,pos.y,pos.z,e.table);
                    if(!s.contains("Bonus",Tag.TAG_STRING) || !a.fund(new TechSupplies.Award(site,
                            s.getString("Bonus"),integer(s,"BonusCount"))))
                        throw new IllegalArgumentException("Invalid supply reservation");
                }
                if(a.detailed() && e.used) {
                    e.blockedLow=integer(s,"BlockedLow");
                    e.nuggets=integer(s,"Nuggets");
                    e.finalized=flag(s,"Final");
                    e.bonusPaid=flag(s,"BonusPaid");
                    if(!a.extended&&(e.nuggets!=0||e.blockedLow!=0)||e.blockedLow<0 || (a.tier>2 && e.blockedLow!=0) || (e.bonusPaid && (!e.finalized || e.bonus==null))
                            || e.nuggets<0 || e.nuggets>3 || (e.nuggets>0 && (!BuildingBudget.metal(a.target)
                            || e.goods.units()>e.nuggets*24 || e.goods.units()%24!=0)))
                        throw new IllegalArgumentException("Invalid supply audit");
                } else if(s.contains("BlockedLow") || s.contains("Nuggets") || s.contains("Final") || s.contains("BonusPaid"))
                    throw new IllegalArgumentException("Unexpected supply audit");
                a.spent=Math.addExact(a.spent,e.cost);
            }
            if(mode>=3) {
                a.materials=MaterialReceipt.load(n.getCompound("Materials"),a.tier,
                        BuildingBudget.limits(a.units(),a.tier,a.mask),a.reserved36());
                a.materials.validateTarget(a.target);
                if(a.materials.harvest()!=null)a.materials.harvest().validate(a::free);
                if(a.materials.mode()!=mode)throw new IllegalArgumentException("Wrong display mode");
            }
            if(a.empty() || ledger.accounts.putIfAbsent(a.id,a)!=null)
                throw new IllegalArgumentException("Repeated or empty gem account");
            a.seal(true);
            if(a.spent>a.cap || (mode>=2 && integer(n,"Total36")!=a.limits.units()))
                throw new IllegalArgumentException("Invalid account budget");
        }
        if(version==9 && (fields==0||fields!=integer(root,"FieldCount")))throw new IllegalArgumentException("Missing field receipt");
        if(version>=8) {
            for(var ticket:sequence.values()) {
                if(ticket.order()!=++ledger.growthOrder||ticket.before()!=ledger.growthCredit)
                    throw new IllegalArgumentException("Broken growth sequence");
                ledger.growthCredit=ticket.after();
            }
            if((armed==0&&version==8)||armed!=integer(root,"GrowthCount")||ledger.growthOrder!=integer(root,"GrowthOrder")
                    ||ledger.growthCredit!=integer(root,"GrowthCredit"))
                throw new IllegalArgumentException("Incomplete growth ledger");
        }
        ledger.setDirty(false);
        return ledger;
    }

    private static ListTag list(CompoundTag n,String k) {
        if(n.get(k) instanceof ListTag l && (l.isEmpty() || l.getElementType()==Tag.TAG_COMPOUND))return l;
        throw new IllegalArgumentException("Invalid list "+k);
    }
    private static boolean flag(CompoundTag n,String key) {
        if(!n.contains(key,Tag.TAG_BYTE) || (n.getByte(key)!=0 && n.getByte(key)!=1))
            throw new IllegalArgumentException("Invalid flag "+key);
        return n.getBoolean(key);
    }
    private static int integer(CompoundTag n,String k) {
        if(!n.contains(k,Tag.TAG_INT))throw new IllegalArgumentException("Missing gem field "+k);
        return n.getInt(k);
    }
}
