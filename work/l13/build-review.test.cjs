'use strict'
const test=require('node:test')
const assert=require('node:assert/strict')
const {dimensions,verifyBuild,inspect,collisions}=require('./build-review.cjs')
const {parseBuild}=require('./summarize-wda-builds.cjs')
const synthetic=require('./bridge/build/reports/l13-fixture/synthetic.json')
const upper=p=>({Dimension:p.dimension,X:p.x,Y:p.y,Z:p.z})
function capture(n){
  const s=structuredClone(synthetic)
  s.gameTime=n
  s.ledgerLoadId='load-'+n
  s.capturedAtUtc=new Date(n*1000).toISOString()
  s.entranceChecks=[{portal:s.scope,state:'INTACT',retirement:'WAIT'}]
  return s
}
function setup(){
  const a=capture(1),b=capture(2)
  const q=a.portals[0],d=q.destination
  const snapshot={target:q.structure,provider:'wda',encounter_budget:{2:{budget:16,roles:{melee:{cost:2},ranged:{cost:1}}}}}
  const p={Id:[0,1,0,1],Tier:2,Phase:'READY',Structure:q.structure,Seed:q.seedExact,
    Kind:q.kind,Entrance:upper(q.entrance),Destination:{Bounds:d.bounds,Pocket:d.nativePocketId,
      Dimension:d.dimension,Arrival:upper(d.arrival)},Exits:q.exits.map(upper),InternalLinks:[],
    HasArrived:1,Participants:[{Player:[0,2,0,2],State:'EXITED'}],DefeatedBosses:q.recordedDefeatedBossIds,
    Selection:{Id:'test:room',Tier:2,Snapshot:JSON.stringify(snapshot)}}
  const m={Schema:1,Portal:p.Id,Seed:p.Seed,PortalRecord:structuredClone(p),BuildingBounds:[0,1,0,15,18,15],
    StructureStart:{id:q.structure,Children:[{}]},Surface:'VOID',Padding:4,Rim:1,FoundationDepth:4,
    WaterDepth:0,FirstFreeY:3}
  m.PortalRecord.Phase='RESERVED'
  m.PortalRecord.Destination.Arrival.X=1
  const r={reportSchema:1,runId:'run',structure:q.structure,portal:q.id,seed:q.seedExact,
    buildingBounds:{minX:0,minY:1,minZ:0,maxX:15,maxY:18,maxZ:15},
    reservedBounds:{minX:0,minY:0,minZ:0,maxX:32,maxY:32,maxZ:32},
    state:'READY',portalPhaseAtFinish:'READY',plannedPieceCount:1,elapsedMilliseconds:50,timings:[],
    progress:{structureChunksPlaced:1,structureChunksTotal:1,structureChunksIndexed:1,
      terrainBlocksWritten:0,deferredFluidTicksRemaining:0}}
  return {p,m,r,a,b,snapshot}
}

test('same portal and two real serializer captures verify the routes, not complete gameplay',()=>{
  const {p,m,r,a,b}=setup()
  const row=inspect(p,m,[r],[b,a])
  assert.deepEqual(row.issues,[])
  assert.deepEqual(row.pending,[])
  assert.ok(row.matched&&row.arrived&&row.departed&&row.reloadRoutes)
  assert.equal(inspect(p,m,[r],[a]).reloadRoutes,false)
  assert.ok(!JSON.stringify(row).includes(a.scope))
  assert.ok(!JSON.stringify(row).includes(p.Seed))
})
test('all-instance captures can confirm a door but cannot replace individual route evidence',()=>{
  const {p,m,r,a,b}=setup()
  a.scope='all_instances'
  a.portals.unshift({...a.portals[0],id:'other'})
  a.portalCount=2
  a.routeChecks=[]
  const row=inspect(p,m,[r],[a,b])
  assert.deepEqual(row.issues,[])
  assert.deepEqual(row.pending,['previous_targets'])
  assert.equal(row.reloadRoutes,false)
})
test('replay historical island sizes, negative boundary chunks and partially filled water',()=>{
  const island={Surface:'ROCK',FirstFreeY:168,Padding:8,Rim:6,FoundationDepth:16,WaterDepth:0,
    BuildingBounds:[142,32,158,358,100,368]}
  assert.deepEqual(dimensions(island),{chunks:225,solid:8467148,capacity:8467148})
  Object.assign(island,{Surface:'GRASS',FirstFreeY:32,BuildingBounds:[-2,32,-2,168,194,143]})
  assert.equal(dimensions(island).capacity,520902)
  Object.assign(island,{Surface:'WATER',WaterDepth:4,BuildingBounds:[-17,32,-16,-1,60,0]})
  const {chunks,solid,capacity}=dimensions(island)
  assert.equal(chunks,4)
  assert.equal(capacity-solid,19*19*4)
  assert.throws(()=>dimensions({...island,Rim:1000000}))
})
test('multiple finished builds, changed seeds, reservations and partial chunk counts never match',()=>{
  for(const mutate of [
    (p,m,r)=>r.seed=(BigInt(p.Seed)-1n).toString(),
    (p,m)=>m.PortalRecord.Destination.Pocket++,
    (p,m)=>m.StructureStart.Children.push({}),
    (p,m,r)=>r.progress.structureChunksIndexed--,
    (p,m,r)=>r.progress.terrainBlocksWritten++,
    p=>p.Exits[0].X=33
  ]){
    const {p,m,r}=setup()
    mutate(p,m,r)
    assert.throws(()=>verifyBuild(p,m,r))
  }
  const {p,m,r}=setup()
  const row=inspect(p,m,[r,{...r,runId:'another'}],[])
  assert.deepEqual(row.issues,['multiple_ready_builds'])
  assert.equal(row.matched,false)
})
test('older defaults are resolved once, never overriding an explicit cost',()=>{
  const {p,m,r,snapshot}=setup()
  snapshot.encounter_budget[2].retained_cost=2
  p.Selection.Snapshot=JSON.stringify(snapshot)
  assert.doesNotThrow(()=>verifyBuild(p,m,r))
  snapshot.encounter_budget[2].retained_cost=1
  p.Selection.Snapshot=JSON.stringify(snapshot)
  assert.throws(()=>verifyBuild(p,m,r),/pinned_choice/)
  assert.equal(parseBuild('{"seed":-9223372036854775808}').seed,'-9223372036854775808')
})
test('unavailable, old and quarantined evidence stays pending',()=>{
  const {p,m,r,a,b}=setup()
  delete a.portals[0].seedExact
  b.reportSchema=1
  const row=inspect(p,null,[r],[a,b])
  assert.deepEqual(row.issues,[])
  for(const flag of ['no_manifest','legacy_snapshot','exact_seed','reload'])assert.ok(row.pending.includes(flag))
  assert.equal(row.matched,false)
  assert.deepEqual(inspect({...p,Phase:'FAILED'},m,[r],[a]).pending,['quarantined'])
})
test('reservation conflicts include quarantined pockets, but not adjacent bounds',()=>{
  const {p}=setup(),b=structuredClone(p)
  b.Id[0]++
  b.Phase='FAILED'
  assert.deepEqual(new Set(collisions([p,b])),new Set(['shared_pocket','overlapping_reservations']))
  b.Destination.Pocket++
  b.Destination.Bounds=[32,1,3,63,31,6]
  assert.deepEqual(collisions([b,p]),['overlapping_reservations'])
  b.Destination.Bounds[0]++
  assert.deepEqual(collisions([p,b]),[])
})

test('intermediate farm visits preserve complete pairs and never hide an actual mismatch',()=>{
  const {p,m,r,a}=setup(), unrelated=capture(2), final=capture(3)
  unrelated.entranceChecks[0].state='UNLOADED'
  unrelated.routeChecks=[]
  const frames=[a,unrelated,final]
  const row=inspect(p,m,[r],frames)
  assert.equal(row.completeLoads,2)
  assert.equal(row.observedPair,true)
  assert.equal(row.reloadRoutes,false)
  assert.ok(row.pending.includes('previous_targets'))
  unrelated.portals[0].entrance.x++
  assert.equal(inspect(p,m,[r],frames).observedPair,false)
})

test('cross-load patchwork and one repeated session cannot certify a pair',()=>{
  const {p,m,r,a,b}=setup()
  a.entranceChecks=[]
  b.routeChecks=[]
  const row=inspect(p,m,[r],[a,b])
  assert.equal(row.completeLoads,0)
  assert.equal(row.observedPair,false)
  const first=capture(1), second=capture(2)
  second.ledgerLoadId=first.ledgerLoadId
  assert.equal(inspect(p,m,[r],[first,second]).observedPair,false)
})

test('a completed journey must still match the saved player and door identity',()=>{
  const {p,m,r,a,b}=setup()
  p.Participants=[]
  assert.ok(inspect(p,m,[r],[a,b]).issues.includes('missing_visitor'))
  p.DoorType='EMBER'
  assert.throws(()=>verifyBuild(p,m,r),/reservation_identity/)
})
