'use strict'
const test = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const os = require('node:os')
const path = require('node:path')
const {summarize, readDirectory} = require('./summarize-wda-builds.cjs')
const base = {reportSchema: 1, runId: 'a', structure: 'test:camp', seed: 123, plannedPieceCount: 45,
  portalPhaseAtFinish: 'READY', state: 'READY', elapsedMilliseconds: 40, queueWork: {ticks: 3},
  progress: {structureChunksPlaced: 90, structureChunksIndexed: 90, structureChunksTotal: 90,
    terrainBlocksWritten: 675332, deferredFluidTicksRemaining: 0}, timings: []}

test('compare equivalent completed jobs only and distinguish absence from zero', () => {
  const {summaries, excluded} = summarize([base, base, {...base, runId:'b', elapsedMilliseconds:60},
    {...base, runId:'c', queueWork:{idleTerrainSteps:0}}, {...base, runId:'d', seed:124},
    {...base, runId:'e', progress:{...base.progress, terrainBlocksWritten:8}},
    {...base, runId:'f', state:'FAILED'}, {...base, runId:'g', progress:{...base.progress, structureChunksIndexed:89}},
    {...base, runId:'h', portalPhaseAtFinish:'GENERATING'}, null])
  assert.equal(excluded,5)
  assert.equal(summaries.length,4)
  assert.equal(summaries[0].elapsedMs,50)
  assert.equal(summaries[0].extraSteps,null)
  assert.equal(summaries[0].fallbackRuns,null)
  assert.equal(summaries[1].extraSteps,0)
  assert.equal(summaries[1].scheduling,'adaptive')
})

test('preserve adjacent long seeds, ignore unrelated reports and count incomplete JSON', t => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(),'wda-summary-'))
  const files = ['wda-build-a.json','wda-build-b.json','wda-build-c.json','state.json']
  t.after(() => {
    for (const file of files) fs.rmSync(path.join(dir,file),{force:true})
    fs.rmdirSync(dir)
  })
  files.forEach((f,i) => fs.writeFileSync(path.join(dir,f),i>=2 ? '{' :
    JSON.stringify({...base,runId:f}).replace('"seed":123','"seed":922337203685477580'+i)))
  const {summaries, unreadable}=readDirectory(dir)
  assert.equal(unreadable,1)
  assert.equal(summaries.length,2)
  assert.notEqual(summaries[0].seed,summaries[1].seed)
})

function measured() {
  const phases={}
  for(const [stage,ticks,steps,waitTicks] of [['ISLAND',5,16,2],['WATER',2,2,1],['STRUCTURE',93,93,3],['INDEX',13,91,1],['FLUID_RELEASE',1,1,0]])
    phases[stage]={ticks,steps,waitTicks,ticketRequests:4,synchronousFallback:false,workMilliseconds:ticks,
      over50Milliseconds:0,maxMilliseconds:1,yields:{STEP_BOUNDARY:ticks-1,BACKPRESSURE:1}}
  return {...base,timings:Object.entries(phases).map(([stage,p])=>({stage,samples:p.steps})),
    queueWork:{ticks:114,steps:203,over50Milliseconds:0,maxMilliseconds:1,
      terrainSynchronousFallback:false,terrainWaitTicks:2,phases,scheduler:'windowed-v1'}}
}
test('separate old workloads and report all pass waits, backpressure and fallbacks',()=>{
  const r=measured()
  r.queueWork.phases.INDEX.synchronousFallback=true
  const {summaries,excluded}=summarize([r,{...base,runId:'b',queueWork:{idleTerrainSteps:4}},
    {...r,runId:'c',encounterBudget:{budget:60}}])
  assert.equal(excluded,0)
  assert.equal(summaries.length,3)
  const [v,old]=summaries
  assert.equal(v.allWindowWaitTicks,7)
  assert.equal(v.forgeStops,5)
  assert.equal(v.queueMs,114)
  assert.equal(v.anyFallbackRuns,1)
  assert.equal(v.fallbackRuns,0)
  assert.equal(old.allWindowWaitTicks,null)
})
test('reject impossible stage sums, repeated placement, truncated windows and unknown schedulers',()=>{
  for(const change of [
    q=>q.steps++,q=>q.over50Milliseconds++,q=>q.phases.INDEX.waitTicks++,
    q=>q.phases.STRUCTURE.waitTicks--,q=>q.phases.ISLAND.yields.BACKPRESSURE--,
    q=>delete q.phases.WATER.ticketRequests,q=>q.phases.WATER=null,
    q=>q.scheduler='unknown',q=>q.phases.STRUCTURE.maxMilliseconds=NaN
  ]) {
    const r=measured()
    change(r.queueWork)
    assert.equal(summarize([r]).excluded,1)
  }
})

test('v3 separates worker wait, planning and scratch work without accepting contradictory totals',()=>{
  const sample=()=>{
    const r=measured()
    r.queueWork.scheduler='windowed-v3'
    for(const p of Object.values(r.queueWork.phases))Object.assign(p,{syncSteps:0,resumedSteps:0})
    r.timings.push({stage:'PLANNING',samples:1,measuredMilliseconds:9},{stage:'TEMPLATE_WAIT',samples:1,measuredMilliseconds:16})
    r.timings.find(t=>t.stage==='STRUCTURE').measuredMilliseconds=85
    r.kayra={indexBatches:302,indexMilliseconds:4,indexPeakMilliseconds:1,legacyListenerRepairs:1}
    r.planningWork={preflightMs:3,graphMs:4,inspectMs:2}
    r.placementWork={chunks:90,firstMs:1,totalMs:80,peakMs:2,peakOrdinal:36}
    return r
  }
  const r=sample()
  const {summaries,excluded}=summarize([r,{...measured(),runId:'old'}])
  assert.equal(excluded,0);assert.equal(summaries.length,2)
  assert.equal(summaries[0].templateWaitMs,16);assert.equal(summaries[0].graphMs,4)
  assert.equal(summaries[0].firstChunkMs,1);assert.equal(summaries[0].paletteMs,4)
  assert.equal(summaries[1].templateWaitMs,null)
  assert.deepEqual(summaries[0].peakOrdinals,{36:1})
  const bird=sample()
  delete bird.kayra
  bird.aviary={}
  assert.equal(summarize([bird]).excluded,0)
  bird.timings.pop()
  assert.equal(summarize([bird]).excluded,1)
  for(const change of [r=>r.timings.pop(),r=>r.planningWork.graphMs=6,r=>r.placementWork.totalMs=86,
    r=>r.placementWork.peakOrdinal=0,r=>r.placementWork.peakOrdinal=1,r=>r.placementWork.totalMs=2,r=>r.placementWork.firstMs=5,r=>r.kayra.indexBatches=301,
    r=>r.kayra.legacyListenerRepairs=2,r=>delete r.placementWork]){
    const bad=sample();change(bad);assert.equal(summarize([bad]).excluded,1)
  }
})

test('v4 counts continuations separately from waits and never merges them with v3',()=>{
  function sample(){
    const r=measured(), q=r.queueWork, stage=q.phases.STRUCTURE
    q.scheduler='windowed-v4'
    for(const p of Object.values(q.phases))Object.assign(p,{syncSteps:0,resumedSteps:0})
    r.timings.push({stage:'PLANNING',samples:1,measuredMilliseconds:9},{stage:'TEMPLATE_WAIT',samples:1,measuredMilliseconds:16})
    Object.assign(r.timings.find(t=>t.stage==='STRUCTURE'),{measuredMilliseconds:85,samples:95})
    stage.steps+=2; stage.ticks+=2; stage.yields.STEP_BOUNDARY+=2;q.ticks+=2;q.steps+=2
    r.planningWork={preflightMs:3,graphMs:4,inspectMs:2}
    r.placementWork={chunks:90,firstMs:1,totalMs:80,peakMs:2,peakOrdinal:36}
    r.placementPauses=2;r.peakPlacementSliceMs=1
    r.kayra={indexBatches:302,indexMilliseconds:4,indexPeakMilliseconds:1,legacyListenerRepairs:1,
      dryPrefixes:3,dryBlocks:8192}
    return r
  }
  const v5=sample()
  v5.runId='later'
  v5.queueWork.scheduler='windowed-v5'
  for(const row of Object.values(v5.queueWork.phases))
    Object.assign(row,{measuredStarts:row.ticks,beforeBatchMs:0,peakBeforeBatchMs:0,lateEnds:0,recoveredSteps:0})
  Object.assign(v5.queueWork.phases.ISLAND,{beforeBatchMs:133,peakBeforeBatchMs:53,lateEnds:1,recoveredSteps:3})
  const {summaries,excluded}=summarize([sample(),v5])
  assert.equal(summaries.length,2)
  const newer=summaries.find(t=>t.scheduling==='windowed-v5')
  assert.equal(newer.lateEnds,1);assert.equal(newer.recoveredSteps,3);assert.equal(newer.islandBeforeMs,133)
  for(const delta of [{measuredStarts:6},{beforeBatchMs:266},{peakBeforeBatchMs:134},{lateEnds:6},{recoveredSteps:12}]){
    const bad=structuredClone(v5)
    Object.assign(bad.queueWork.phases.ISLAND,delta)
    assert.equal(summarize([bad]).excluded,1)
  }
  v5.queueWork.phases.INDEX.recoveredSteps=1
  assert.equal(summarize([v5]).excluded,1)
  assert.equal(excluded,0);assert.equal(summaries[0].placementPauses,2)
  assert.equal(summaries[0].dryBlocks,8192);assert.equal(summaries[0].peakPlacementSliceMs,1)
  for(const change of [r=>delete r.placementPauses,r=>r.placementPauses=1,r=>r.peakPlacementSliceMs=0.5,
    r=>r.peakPlacementSliceMs=3,r=>r.kayra.dryBlocks=9217,r=>r.kayra.dryBlocks=3000,r=>r.queueWork.scheduler='windowed-v3']){
    const bad=sample();change(bad);assert.equal(summarize([bad]).excluded,1)
  }
})

test('rolling window recovery is separate from v1 and requires cold admission before resuming',()=>{
  const updated=()=>{
    const r=measured(),q=r.queueWork
    r.runId='v2'
    q.scheduler='windowed-v2'
    for(const p of Object.values(q.phases))Object.assign(p,{syncSteps:0,resumedSteps:0})
    Object.assign(q.phases.ISLAND,{ticks:46,steps:62,waitTicks:40,workMilliseconds:44,
      synchronousFallback:true,syncSteps:1,resumedSteps:21,yields:{STEP_BOUNDARY:46}})
    r.timings[0].samples=62
    Object.assign(q,{ticks:155,steps:249,terrainWaitTicks:40,terrainSynchronousFallback:true})
    return r
  }
  const {summaries,excluded}=summarize([measured(),updated()])
  assert.equal(excluded,0)
  assert.equal(summaries.length,2)
  assert.equal(summaries[0].resumedSteps,null)
  assert.equal(summaries[1].syncSteps,1)
  assert.equal(summaries[1].resumedSteps,21)
  for(const delta of [{resumedSteps:22},{syncSteps:0},{syncSteps:7,resumedSteps:0},{resumedSteps:-1}]){
    const r=updated()
    Object.assign(r.queueWork.phases.ISLAND,delta)
    assert.equal(summarize([r]).excluded,1)
  }
})
