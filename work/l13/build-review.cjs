'use strict'
// Closed, explicitly selected development worlds only. No writes, entity scans or recovery actions.
// Emit counts and structure names, never paths, players, portal IDs, seeds or world coordinates.
const fs = require('node:fs')
const path = require('node:path')
const {isDeepStrictEqual: equal} = require('node:util')
const {readNbt} = require('./audit-lib.cjs')
const {summarize, parseBuild} = require('./summarize-wda-builds.cjs')
const {compare} = require('./journey-check.cjs')

const requireFact = (v, code) => { if (!v) throw Error(code) }
const box = b => Array.isArray(b) && b.length===6 && b.every(Number.isSafeInteger) &&
  b.slice(0,3).every((v,i)=>v<=b[i+3])
const xyz = b => ['minX','minY','minZ','maxX','maxY','maxZ'].map(k=>b?.[k])
const position = p => [p.Dimension,p.X,p.Y,p.Z]
const lower = p => [p.dimension,p.x,p.y,p.z]
const uuid = words => {
  requireFact(Array.isArray(words) && words.length===4 && words.every(n=>(n|0)===n),'invalid_id')
  return words.map(n=>(n>>>0).toString(16).padStart(8,'0')).join('')
    .replace(/^(.{8})(.{4})(.{4})(.{4})(.{12})$/,'$1-$2-$3-$4-$5')
}
const inside = (b,p) => p.every((v,i)=>Number.isSafeInteger(v) && v>=b[i] && v<=b[i+3])
const overlap = (a,b) => a.slice(0,3).every((v,i)=>v<=b[i+3] && b[i]<=a[i+3])

// Count the flat core once, then each pair of edges and the four corner quadrants.
// This runs in O(rim²), even for a deep island. A prefilled water cell need not be written again.
function dimensions(m) {
  const b=m.BuildingBounds
  requireFact(box(b),'building_bounds')
  const width=b[3]-b[0]+1, depth=b[5]-b[2]+1
  const chunks=(Math.floor(b[3]/16)-Math.floor(b[0]/16)+1)*(Math.floor(b[5]/16)-Math.floor(b[2]/16)+1)
  const {FirstFreeY:y,Padding:pad,FoundationDepth:base,WaterDepth:water,Rim:rim,Surface:surface}=m
  requireFact([width,depth,chunks,y,pad,base,water,rim].every(Number.isSafeInteger) &&
    pad>=4 && base>=4 && rim>0 && rim<=512 && ['GRASS','ROCK','WATER','VOID'].includes(surface) &&
    (surface==='WATER'?water>=2&&water<=64:water===0),'island_settings')
  if(surface==='VOID')return {chunks,solid:0,capacity:0}
  const height=y-Math.min(b[1],y-water)+base
  const x=width+2*pad,z=depth+2*pad
  let capacity=x*z*height
  function column(d){return Math.max(1,Math.ceil(height*(1-d/(rim+1))))}
  for(let i=1;i<=rim;i++){
    capacity+=2*(x+z)*column(i)
    for(let j=1;i*i+j*j<=rim*rim;j++)capacity+=4*column(Math.sqrt(i*i+j*j))
  }
  requireFact(Number.isSafeInteger(capacity),'terrain_count')
  return {chunks,solid:capacity-water*(width+2)*(depth+2),capacity}
}

// Match the migration in DungeonSpecJson and EncounterBudget.Config. Default only a
// missing field. An explicit historical difference is still a failed comparison.
function choice(selection) {
  const cfg=JSON.parse(selection.Snapshot)
  for(const row of Object.values(cfg.encounter_budget??{})) {
    if(Object.hasOwn(row,'retained_cost'))continue
    const regular=Object.entries(row.roles).filter(([k])=>k!=='boss').map(([,v])=>v.cost)
    row.retained_cost=row.roles.melee?.cost ?? (regular.length ? Math.min(...regular) : 1)
  }
  return cfg
}

function door(p) {
  return p.DoorType ?? (p.Kind==='EXPLORATION' ? [null,'CHERRY','OAK','DARK_OAK','WARPED','CRIMSON'][p.Tier] : p.Kind)
}

function verifyBuild(p,m,r) {
  const id=uuid(p.Id), d=p.Destination, reserved=m.PortalRecord
  requireFact(m.Schema===1 && uuid(m.Portal)===id && uuid(reserved.Id)===id &&
    reserved.Phase==='RESERVED' && reserved.Kind===p.Kind && reserved.Tier===p.Tier && door(reserved)===door(p) &&
    equal(reserved.Entrance,p.Entrance),'reservation_identity')
  requireFact(p.Seed===m.Seed && p.Seed===reserved.Seed && r.seed===p.Seed && r.portal===id,'seed_or_owner')
  const start=m.StructureStart
  requireFact(reserved.Structure===p.Structure && start.id===p.Structure && r.structure===p.Structure &&
    Array.isArray(start.Children) && start.Children.length===r.plannedPieceCount,'structure_graph')
  requireFact(p.Selection && reserved.Selection && reserved.Selection.Id===p.Selection.Id &&
    reserved.Selection.Tier===p.Selection.Tier && reserved.Selection.FieldV1===p.Selection.FieldV1 &&
    reserved.Selection.GarrisonEdition===p.Selection.GarrisonEdition &&
    equal(choice(reserved.Selection),choice(p.Selection)) &&
    JSON.parse(p.Selection.Snapshot).target===p.Structure,'pinned_choice')
  // Arrival can move to a vetted interior room after reservation. The allocation may not move.
  requireFact(box(d.Bounds) && d.Dimension==='dimdoors:dungeon_pockets' &&
    d.Dimension===reserved.Destination.Dimension && d.Pocket===reserved.Destination.Pocket &&
    equal(d.Bounds,reserved.Destination.Bounds) && equal(d.Bounds,xyz(r.reservedBounds)) &&
    equal(m.BuildingBounds,xyz(r.buildingBounds)) && inside(d.Bounds,m.BuildingBounds.slice(0,3)) &&
    inside(d.Bounds,m.BuildingBounds.slice(3)),'allocation_bounds')
  const counts=dimensions(m)
  requireFact(summarize([r]).excluded===0 && r.progress.structureChunksTotal===counts.chunks,'chunk_coverage')
  requireFact(r.progress.terrainBlocksWritten>=counts.solid &&
    r.progress.terrainBlocksWritten<=counts.capacity,'terrain_coverage')
  const sites=[d.Arrival,...p.Exits,...p.InternalLinks.flatMap(link=>[link.Source,link.Target])]
  requireFact(p.Exits.length>0 && sites.every(pos=>pos.Dimension===d.Dimension &&
    inside(d.Bounds,position(pos).slice(1))),'endpoint_outside')
  return counts
}

function inspect(p, manifest, builds, snapshots) {
  const row={structure:p.Structure,tier:p.Selection?.Tier,phase:p.Phase,matched:false,
    snapshots:0,loads:0,arrived:false,departed:false,completeLoads:0,observedPair:false,reloadRoutes:false,issues:[],pending:[]}
  if(!['READY','CLOSING','CLOSED'].includes(p.Phase)){
    row.pending.push(p.Phase==='FAILED'?'quarantined':'unfinished')
    return row
  }
  const id=uuid(p.Id),d=p.Destination
  if(!d||!box(d.Bounds)){row.issues.push('missing_destination');return row}
  const ready=builds.filter(b=>b.portal===id && b.state==='READY')
  if(ready.length>1)row.issues.push('multiple_ready_builds')
  if(!ready.length)row.pending.push('no_ready_report')
  if(!manifest)row.pending.push('no_manifest')
  if(ready.length===1&&manifest) {
    try {
      const v=verifyBuild(p,manifest,ready[0])
      row.matched=true
      row.chunks=v.chunks
      row.blocks=ready[0].progress.terrainBlocksWritten
    } catch(e) { row.issues.push(/^[a-z_]+$/.test(e.message)?e.message:'invalid_build') }
  }
  const pick=s=>s.portals?.find(row=>row.id===id)
  const same=snapshots.filter(s=>(s.scope===id || s.scope==='all_instances') &&
    pick(s)?.destination?.nativePocketId===d.Pocket && ['READY','CLOSING','CLOSED'].includes(pick(s).phase))
  if(same.some(s=>s.reportSchema!==2))row.pending.push('legacy_snapshot')
  const captures=same.filter(s=>s.reportSchema===2)
    .sort((a,b)=>Date.parse(a.capturedAtUtc)-Date.parse(b.capturedAtUtc))
  row.snapshots=captures.length
  if(!captures.length)row.pending.push('no_matching_snapshot')
  else try {
    const history=compare(captures,id,true)
    row.loads=history.ledgerLoads
    if(history.issues.length)row.issues.push('journey_mismatch')
    // Compare the last export with the durable allocation, even when earlier captures lack exact seeds.
    row.pending.push(...history.missing)
    const last=pick(captures.at(-1))
    if(last.kind!==p.Kind || last.configuredTier!==p.Tier || (last.doorType!==undefined&&last.doorType!==door(p)) ||
      last.structure!==p.Structure || (last.seedExact!==undefined ? last.seedExact!==p.Seed : Number.isSafeInteger(last.seed)&&String(last.seed)!==p.Seed) || last.effectiveTier!==p.Selection?.Tier ||
      !equal(lower(last.entrance),position(p.Entrance)) || last.destination.dimension!==d.Dimension ||
      !equal(last.destination.bounds,d.Bounds) || !equal(lower(last.destination.arrival),position(d.Arrival)) ||
      !equal(last.exits.map(lower).sort(),p.Exits.map(position).sort()))row.issues.push('snapshot_identity')
    if(last.recordedDefeatedBossIds.some(b=>!p.DefeatedBosses.includes(b)))row.issues.push('lost_defeat')
    if(last.hasConfirmedArrival&&!p.HasArrived)row.issues.push('lost_arrival')
    if(last.phase!==p.Phase)row.pending.push('terminal_phase_not_captured')
    const savedPlayers=new Set(p.Participants.map(v=>uuid(v.Player)))
    if(captures.some(s=>pick(s).participants.some(v=>!savedPlayers.has(v.player))))row.issues.push('missing_visitor')
    row.arrived=!!p.HasArrived && captures.some(s=>pick(s).participants.some(v=>v.presence==='ACTIVE'))
    // A player may have loaded the world for unrelated tests between route visits.
    // Count fully observed sessions independently, keeping every global contradiction
    // and the stricter all-sessions result. Do not combine opposite sides across loads.
    const sessions=new Map()
    for(const s of captures)if(s.ledgerLoadId){
      if(!sessions.has(s.ledgerLoadId))sessions.set(s.ledgerLoadId,[])
      sessions.get(s.ledgerLoadId).push(s)
    }
    for(const frames of sessions.values()){
      const single=compare(frames,id,false)
      if(!single.issues.length && single.missing.every(x=>x==='comparison'))row.completeLoads++
    }
    row.observedPair=row.completeLoads>=2 && !row.issues.length && row.matched
    row.reloadRoutes=row.loads>=2 && !row.pending.length && !row.issues.length && row.matched
  } catch {row.issues.push('invalid_journey')}
  row.departed=row.arrived && p.Participants.length>0 && p.Participants.every(x=>x.State==='EXITED')
  if(!row.arrived)row.pending.push('no_active_snapshot')
  if(!row.departed)row.pending.push('exit_unconfirmed')
  return row
}

function collisions(portals) {
  const seen=new Set(), problems=new Set(), allocated=[]
  for(const p of portals){
    const id=uuid(p.Id)
    if(seen.has(id))problems.add('duplicate_record')
    seen.add(id)
    const d=p.Destination
    if(!d)continue
    requireFact(box(d.Bounds),'invalid_reservation')
    allocated.push(d)
  }
  const byX=allocated.sort((a,b)=>a.Bounds[0]-b.Bounds[0])
  const pockets=new Set()
  for(const [i,d] of byX.entries()){
    const key=d.Dimension+'/'+d.Pocket
    if(pockets.has(key))problems.add('shared_pocket')
    pockets.add(key)
    for(let j=i+1;j<byX.length&&byX[j].Bounds[0]<=d.Bounds[3];j++){
      if(byX[j].Dimension===d.Dimension && overlap(byX[j].Bounds,d.Bounds))problems.add('overlapping_reservations')
    }
  }
  return [...problems]
}

// Cross-check the per-player journal against the save itself. Never infer a successful
// journey from a prepared draw, or equate several historical visitors with concurrent use.
function transit(data) {
  requireFact(data.Schema===7 && Array.isArray(data.Travel) && Array.isArray(data.Portals),'unsupported_travel_ledger')
  const portals=new Map(),issues=new Set(),ids=new Set(),routes=new Set(),landed=new Set()
  const sources=new Set(['minecraft:overworld','minecraft:the_nether','minecraft:the_end'])
  const coord=p=>p && typeof p.Dimension==='string' && [p.X,p.Y,p.Z].every(n=>(n|0)===n)
  const same=(a,b)=>coord(a)&&coord(b)&&equal(position(a),position(b))
  const within=(d,p)=>coord(p)&&d && d.Dimension==='dimdoors:dungeon_pockets' && d.Dimension===p.Dimension &&
    box(d.Bounds) && inside(d.Bounds,[p.X,p.Y,p.Z])
  const totals={participants:0,anchors:0,sharedRecords:0,prepared:0,heldFailedEntries:0,landed:0,foreignRoutes:0}
  for(const p of data.Portals){
    const id=uuid(p.Id),anchors=new Map(),visitors=new Set(),exits=new Set()
    if(portals.has(id))issues.add('duplicate_record')
    if(!coord(p.Entrance)||!sources.has(p.Entrance.Dimension))issues.add('entrance_dimension')
    if(p.Destination&&!within(p.Destination,p.Destination.Arrival))issues.add('arrival_outside_pocket')
    for(const e of p.Exits){
      if(!within(p.Destination,e))issues.add('exit_outside_pocket')
      else {
        const key=JSON.stringify(position(e))
        if(exits.has(key))issues.add('duplicate_exit')
        exits.add(key)
      }
    }
    if(p.Phase==='READY'&&(!p.Destination||!exits.size))issues.add('ready_without_exit')
    const links=new Set()
    for(const link of p.InternalLinks??[]){
      if(!within(p.Destination,link.Source)||!within(p.Destination,link.Target)){
        issues.add('internal_link_outside_pocket');continue
      }
      const from=JSON.stringify(position(link.Source))
      if(links.has(from)||exits.has(from))issues.add('duplicate_endpoint')
      links.add(from)
    }
    for(const a of p.ReturnAnchors){
      const who=uuid(a.Player)
      if(anchors.has(who))issues.add('duplicate_anchor')
      if(!coord(a.Site)||!sources.has(a.Site.Dimension))issues.add('anchor_dimension')
      anchors.set(who,a.Site)
    }
    for(const v of p.Participants){
      const who=uuid(v.Player)
      if(!['ENTERING','ACTIVE','DISCONNECTED','AWAITING_RESPAWN','EXITED'].includes(v.State))issues.add('unknown_presence')
      if(visitors.has(who))issues.add('duplicate_participant')
      if(!anchors.has(who))issues.add('missing_personal_anchor')
      visitors.add(who)
    }
    totals.participants+=visitors.size
    totals.anchors+=anchors.size
    totals.sharedRecords+=Number(visitors.size>1)
    portals.set(id,{p,anchors,exits})
  }
  for(const op of data.Travel){
    const who=uuid(op.Player),portal=uuid(op.Portal),id=uuid(op.Id),key=[who,portal,op.Route].join('/')
    if(ids.has(id))issues.add('duplicate_receipt')
    if(routes.has(key))issues.add('duplicate_route')
    ids.add(id);routes.add(key)
    if(op.State==='LANDED'){
      totals.landed++
      if(landed.has(who))issues.add('multiple_arrivals')
      landed.add(who)
      if(!op.Landing)issues.add('missing_arrival')
    }else if(op.State==='PREPARED')totals.prepared++
    else issues.add('unknown_receipt_state')
    const owner=portals.get(portal)
    if(!owner){issues.add('orphan_receipt');continue}
    if(['LIVING_ENTER','LIVING_EXIT'].includes(op.Route)){
      totals.foreignRoutes++
      if(op.Outcome!=='DESTINATION')issues.add('invalid_diversion')
      continue
    }
    const {p,anchors,exits}=owner
    const entering=op.Route===p.Kind+'_ENTER'
    if(!['EXPLORATION','GOLD','UNSTABLE'].includes(p.Kind)||(!entering&&op.Route!==p.Kind+'_EXIT'))
      issues.add('wrong_portal_route')
    if(!same(anchors.get(who),op.Anchor))issues.add('wrong_personal_anchor')
    if(entering){
      if(!same(op.Source,p.Entrance)||!same(op.Anchor,p.Entrance))issues.add('wrong_door')
      if(p.Phase==='FAILED'&&op.State==='PREPARED'&&!op.Landing)totals.heldFailedEntries++
    }else if(!coord(op.Source)||!exits.has(JSON.stringify(position(op.Source))))issues.add('unregistered_exit')
    const limbo=op.Outcome==='LIMBO'
    if(limbo?p.Kind==='GOLD':op.Outcome!=='DESTINATION')issues.add('invalid_diversion')
    if(op.Landing && (!coord(op.Landing) || !(limbo?op.Landing.Dimension==='dimdoors:limbo':
        entering?within(p.Destination,op.Landing):op.Landing.Dimension===op.Anchor?.Dimension)))issues.add('wrong_arrival')
  }
  return {...totals,issues:[...issues].sort()}
}

function review(dir) {
  const data=path.join(dir,'data'), folder=path.join(dir,'expedition_reports')
  const ledger=readNbt(fs.readFileSync(path.join(data,'expedition_bridge.dat'))).data
  const portals=ledger.Portals, travel=transit(ledger)
  const issues=[...new Set([...collisions(portals),...travel.issues])], builds=[], snapshots=[]
  let unreadable=0
  for(const file of fs.readdirSync(folder,{withFileTypes:true})){
    if(!file.isFile()||!/^(state|wda-build)-[0-9a-f-]+\.json$/i.test(file.name))continue
    try{
      const text=fs.readFileSync(path.join(folder,file.name),'utf8')
      if(file.name.startsWith('wda-build-'))builds.push(parseBuild(text))
      else snapshots.push(JSON.parse(text))
    }catch{unreadable++}
  }
  const rows=[]
  for(const p of portals) {
    const id=uuid(p.Id)
    if(!p.Structure || !p.Selection || JSON.parse(p.Selection.Snapshot).provider==='native')continue
    let manifest=null
    if(p.Destination) {
      requireFact(Number.isSafeInteger(p.Destination.Pocket),'invalid_pocket')
      const folder=path.join(data,'expedition_bridge_generation')
      const current=path.join(folder,id+'-'+p.Destination.Pocket+'.nbt')
      const file=fs.existsSync(current)?current:path.join(folder,id+'.nbt')
      if(fs.existsSync(file)){
        try{manifest=readNbt(fs.readFileSync(file))}catch{unreadable++}
      }
    }
    rows.push(inspect(p,manifest,builds,snapshots))
  }
  const known=new Set(portals.map(p=>uuid(p.Id)))
  const unmatched=builds.filter(b=>!known.has(b.portal)).length
  const count=key=>rows.filter(r=>r[key]).length
  const summary={records:rows.length, matched:count('matched'), arrived:count('arrived'),
    departed:count('departed'), observedPair:count('observedPair'), reloadRoutes:count('reloadRoutes'), held:rows.filter(r=>r.phase==='FAILED').length}
  return {runtimeAcceptancePassed:false,summary,travel,issues,unreadable,unmatched,rows}
}

if(require.main===module) {
  try{
    requireFact(process.argv.length>=3,'closed_world_directory_required')
    const runs=process.argv.slice(2).map(review)
    console.log(JSON.stringify(runs,null,2))
    process.exitCode=runs.some(r=>r.issues.length||r.unreadable||r.rows.some(x=>x.issues.length)) ? 1 :
      runs.some(r=>!r.rows.length||r.unmatched||r.travel.prepared||r.travel.landed||r.rows.some(x=>x.pending.length)) ? 2 : 0
  }catch{console.error('Cannot check selected world. Verify the ledger, manifests and report directory.');process.exitCode=1}
}
module.exports={dimensions,verifyBuild,inspect,collisions,transit,review}
