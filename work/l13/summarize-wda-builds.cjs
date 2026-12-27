'use strict'
// Read-only WDA timing summary. Never exports paths, portal IDs, coordinates or player data.
const fs = require('node:fs')
const path = require('node:path')

function median(values) {
  const sorted = values.filter(Number.isFinite).sort((a, b) => a - b)
  const n = sorted.length
  return n ? Number(((sorted[Math.floor((n - 1) / 2)] + sorted[Math.floor(n / 2)]) / 2).toFixed(2)) : null
}

const natural = x => Number.isSafeInteger(x) && x >= 0
const duration = x => Number.isFinite(x) && x >= 0
const windows = ['ISLAND','WATER','STRUCTURE','INDEX']
const causes = new Set(['STEP_BOUNDARY','NO_START','COUNT','SLOW_STEP','SERVER_TIME','BATCH_TIME','BACKPRESSURE'])
const queued = new Set([...windows,'BOARDING','INTERIOR_SITES','DIVE_SITES','PERIMETER_ROUTE','PLAGUE_CONTENT','FLUID_RELEASE'])
const sum = a => a.reduce((n,v) => n+v,0)
const fallback = r => Object.values(r.queueWork.phases).some(p => p.synchronousFallback)
const slicedQueue = s => s==='windowed-v4'||s==='windowed-v5'
function consistent(q, timings, chunks, pauses) {
  if (!q?.scheduler) return !q?.phases
  if (!['windowed-v1','windowed-v2','windowed-v3','windowed-v4','windowed-v5'].includes(q.scheduler) || !q.phases || typeof q.phases !== 'object') return false
  const rows = Object.entries(q.phases)
  if (!['ISLAND','STRUCTURE','INDEX','FLUID_RELEASE'].every(k=>Object.hasOwn(q.phases,k))) return false
  for(const [stage,p] of rows) {
    if(!queued.has(stage) || !p || !natural(p.ticks) || !p.ticks || !natural(p.steps)
        || p.ticks > p.steps || p.steps > 8*p.ticks || !natural(p.over50Milliseconds)
        || p.over50Milliseconds > p.ticks || !duration(p.workMilliseconds) || !duration(p.maxMilliseconds)
        || p.workMilliseconds < p.maxMilliseconds || !p.yields || typeof p.yields !== 'object'
        || !Object.entries(p.yields).every(([why,n])=>causes.has(why) && natural(n))
        || sum(Object.values(p.yields)) !== p.ticks) return false
    if(q.scheduler==='windowed-v5'){
      const {measuredStarts:n,beforeBatchMs:before,peakBeforeBatchMs:peak,lateEnds,recoveredSteps:extra}=p
      if(!natural(n)||n>p.ticks||!duration(before)||!duration(peak)||peak>before||before>peak*n+1e-6
          ||!natural(lateEnds)||lateEnds>n||!natural(extra)||extra>p.steps-p.ticks||extra>7*n
          ||(stage!=='ISLAND'&&extra!==0))return false
    }
    const samples=timings.filter(t=>t?.stage===stage)
    if(samples.length!==1 || samples[0].samples!==p.steps) return false
    if(windows.includes(stage) && (!natural(p.waitTicks) || p.waitTicks>p.ticks || !natural(p.ticketRequests)
        || typeof p.synchronousFallback!=='boolean')) return false
    if(windows.includes(stage)&&q.scheduler!=='windowed-v1'&&(
      !natural(p.syncSteps)||!natural(p.resumedSteps)||p.synchronousFallback!==(p.syncSteps>0)
      ||p.syncSteps+p.resumedSteps>p.steps-p.waitTicks||p.syncSteps>p.ticks-p.waitTicks
      ||(p.syncSteps===0?p.resumedSteps!==0:p.waitTicks<40))) return false
  }
  const total = key=>sum(rows.map(([,row])=>row[key]))
  const structure=q.phases.STRUCTURE
  if(slicedQueue(q.scheduler)&&!natural(pauses))return false
  return structure.ticks===structure.steps && structure.steps-structure.waitTicks===chunks+(slicedQueue(q.scheduler)?pauses:0)
    && q.phases.INDEX.steps-q.phases.INDEX.waitTicks>=chunks
    && q.phases.ISLAND.waitTicks===q.terrainWaitTicks
    && q.phases.ISLAND.synchronousFallback===q.terrainSynchronousFallback
    && total('ticks')===q.ticks && total('steps')===q.steps
    && total('over50Milliseconds')===q.over50Milliseconds
    && Math.max(...rows.map(([,row])=>row.maxMilliseconds))===q.maxMilliseconds
}

function profile(r,chunks){
  const sliced=slicedQueue(r.queueWork?.scheduler)
  if(!sliced&&r.queueWork?.scheduler!=='windowed-v3')return true
  const p=r.planningWork,c=r.placementWork
  const one=stage=>r.timings.filter(t=>t?.stage===stage)
  const plan=one('PLANNING'),place=one('STRUCTURE'),wait=one('TEMPLATE_WAIT')
  if(!p||!c||plan.length!==1||place.length!==1||plan[0].samples!==1||wait.length>1||
      wait.some(t=>t.samples!==1||!duration(t.measuredMilliseconds)))return false
  if(![p.preflightMs,p.graphMs,p.inspectMs,c.firstMs,c.totalMs,c.peakMs,
       plan[0].measuredMilliseconds,place[0].measuredMilliseconds].every(duration))return false
  if(sliced){
    const peak=r.peakPlacementSliceMs
    if(!duration(peak)||peak>c.peakMs+1e-6||peak*(1+r.placementPauses)+1e-6<c.peakMs||
      peak*(chunks+r.placementPauses)+1e-6<c.totalMs)return false
    if(r.kayra){
      const {dryPrefixes:n,dryBlocks:blocks}=r.kayra
      if(!natural(n)||!natural(blocks)||blocks<1024*n||blocks>3072*n||blocks>=1236233)return false
    }
  }
  if(r.aviary&&!wait.length)return false
  if(r.kayra){
    const k=r.kayra
    if(!wait.length||!natural(k.indexBatches)||k.indexBatches<Math.ceil(1236233/4096)||
      !duration(k.indexMilliseconds)||!duration(k.indexPeakMilliseconds)||k.indexPeakMilliseconds>k.indexMilliseconds||
      ![0,1].includes(k.legacyListenerRepairs))return false
  }
  return c.chunks===chunks && natural(c.peakOrdinal)&&c.peakOrdinal>=1&&c.peakOrdinal<=chunks&&
    c.firstMs<=c.peakMs&&c.peakMs<=c.totalMs&&
    (c.peakOrdinal===1?c.firstMs===c.peakMs:c.firstMs+c.peakMs<=c.totalMs+1e-6)&&
    c.totalMs<=c.peakMs*chunks+1e-6&&c.totalMs<=place[0].measuredMilliseconds+1e-6&&
    p.preflightMs+p.graphMs+p.inspectMs<=plan[0].measuredMilliseconds+1e-6
}

function summarize(reports) {
  const groups = new Map()
  let excluded = 0
  const seen = new Set()
  for (const r of reports) {
    const p = r?.progress
    const q = r?.queueWork
    const chunks = p?.structureChunksTotal
    if (r?.reportSchema !== 1 || r.state !== 'READY' || r.portalPhaseAtFinish !== 'READY'
        || !Number.isFinite(r.elapsedMilliseconds) || r.elapsedMilliseconds <= 0
        || !Number.isSafeInteger(chunks) || chunks < 1 || chunks !== p.structureChunksIndexed
        || chunks !== p.structureChunksPlaced || p.deferredFluidTicksRemaining !== 0
        || !Number.isSafeInteger(p.terrainBlocksWritten) || p.terrainBlocksWritten < 0
        || !Number.isSafeInteger(r.plannedPieceCount) || r.plannedPieceCount < 1
        || typeof r.structure !== 'string' || !r.runId || seen.has(r.runId)
        || !/^-?\d+$/.test(String(r.seed)) || !Array.isArray(r.timings) || !consistent(q,r.timings,chunks,r.placementPauses) || !profile(r,chunks)) {
      excluded++
      continue
    }
    seen.add(r.runId)
    const scheduling = !q ? 'legacy' : q.scheduler ?? (q.idleTerrainSteps == null ? 'paced' : 'adaptive')
    const points = natural(r.encounterBudget?.budget) ? r.encounterBudget.budget : null
    const signature = [r.structure, String(r.seed), r.plannedPieceCount, p.terrainBlocksWritten, chunks, scheduling, points]
    const key = JSON.stringify(signature)
    if (!groups.has(key)) groups.set(key, {signature, rows: []})
    groups.get(key).rows.push(r)
  }
  const summaries = Array.from(groups.values(), ({signature, rows}) => {
    const [structure, seed, pieces, blocks, chunks, scheduling, points] = signature
    const metric = get => median(rows.map(get))
    const stage = name => metric(r => r.timings.find(t => t?.stage === name)?.measuredMilliseconds)
    const profiled = scheduling === 'windowed-v3' || slicedQueue(scheduling)
    const rolling = scheduling === 'windowed-v2' || profiled
    const detailed = rolling || scheduling === 'windowed-v1'
    const windowsMetric = get => detailed ? metric(r=>sum(Object.values(r.queueWork.phases).map(get))) : null
    return {structure, seed, pieces, blocks, chunks, scheduling, points, samples: rows.length,
      elapsedMs: metric(r => r.elapsedMilliseconds), ticks: metric(r => r.queueWork?.ticks),
      waitTicks: metric(r => r.queueWork?.terrainWaitTicks),
      extraSteps: metric(r => r.queueWork?.idleTerrainSteps),
      templateWaitMs: stage('TEMPLATE_WAIT'), graphMs: metric(r=>r.planningWork?.graphMs),
      inspectMs: metric(r=>r.planningWork?.inspectMs), preflightMs: metric(r=>r.planningWork?.preflightMs),
      firstChunkMs: metric(r=>r.placementWork?.firstMs), peakChunkMs: metric(r=>r.placementWork?.peakMs),
      // An ordinal is a location, so count the hottest positions instead of averaging them.
      placementPauses: metric(r=>r.placementPauses), peakPlacementSliceMs: metric(r=>r.peakPlacementSliceMs),
      dryBlocks: metric(r=>r.kayra?.dryBlocks), dryPrefixes: metric(r=>r.kayra?.dryPrefixes),
      peakOrdinals: profiled?rows.reduce((counts,r)=>{
        const n=r.placementWork.peakOrdinal
        counts[n]=(counts[n]??0)+1
        return counts
      },{}):null,
      nativeChunkWorkMs: metric(r=>r.placementWork?.totalMs),
      paletteMs: metric(r=>r.kayra?.indexMilliseconds), peakPaletteMs: metric(r=>r.kayra?.indexPeakMilliseconds),
      islandTicks: metric(r=>r.queueWork?.phases?.ISLAND?.ticks),
      islandBeforeMs: metric(r=>r.queueWork?.phases?.ISLAND?.beforeBatchMs),
      islandMeasured: metric(r=>r.queueWork?.phases?.ISLAND?.measuredStarts),
      recoveredSteps: metric(r=>r.queueWork?.phases?.ISLAND?.recoveredSteps),
      lateEnds: scheduling==='windowed-v5'?windowsMetric(row=>row.lateEnds):null,
      islandServerStops: metric(r=>r.queueWork?.phases?.ISLAND?.yields?.SERVER_TIME??(detailed?0:null)),
      planningMs: stage('PLANNING'), islandMs: stage('ISLAND'), finalMs: stage('FINALIZATION'),
      waterMs: stage('WATER'), placementMs: stage('STRUCTURE'), indexMs: stage('INDEX'),
      over50Ticks: metric(r=>r.queueWork?.over50Milliseconds),
      allWindowWaitTicks: windowsMetric(row=>row.waitTicks??0),
      syncSteps: rolling ? windowsMetric(row=>row.syncSteps??0) : null,
      resumedSteps: rolling ? windowsMetric(row=>row.resumedSteps??0) : null,
      forgeStops: windowsMetric(row=>row.yields.BACKPRESSURE??0),
      queueMs: windowsMetric(row=>row.workMilliseconds),
      anyFallbackRuns: detailed ? rows.filter(fallback).length : null,
      maxQueueMs: metric(r => r.queueWork?.maxMilliseconds),
      fallbackRuns: rows.every(r => typeof r.queueWork?.terrainSynchronousFallback === 'boolean')
        ? rows.filter(r => r.queueWork.terrainSynchronousFallback).length : null}
  })
  return {summaries, excluded}
}

function parseBuild(json) { return JSON.parse(json.replace(/("seed"\s*:\s*)(-?\d+)(?=\s*[,}])/, '$1"$2"')) }

function readDirectories(dirs) {
  const reports = []
  let unreadable = 0
  for (const dir of dirs) for (const entry of fs.readdirSync(dir, {withFileTypes: true})) {
    if (!entry.isFile() || !/^wda-build-.*\.json$/i.test(entry.name)) continue
    try {
      // Minecraft seeds are signed longs, including those beyond JS integer precision.
      const json = fs.readFileSync(path.join(dir, entry.name), 'utf8')
      reports.push(parseBuild(json))
    } catch { unreadable++ }
  }
  return {...summarize(reports), unreadable}
}

const readDirectory = dir => readDirectories([dir])

if (require.main === module) {
  if (!process.argv[2]) throw new Error('Usage: node summarize-wda-builds.cjs <expedition_reports directory>')
  const {summaries, excluded, unreadable} = readDirectories(process.argv.slice(2))
  console.table(summaries)
  console.log('Medians per workload and scheduler. TEMPLATE_WAIT includes elapsed wait. Chunk work excludes waiting. No automatic acceptance verdict.')
  console.log({excluded, unreadable})
}

module.exports = {summarize, readDirectory, readDirectories, parseBuild}
