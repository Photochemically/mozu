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
function consistent(q, timings, chunks) {
  if (!q?.scheduler) return !q?.phases
  if (!['windowed-v1','windowed-v2'].includes(q.scheduler) || !q.phases || typeof q.phases !== 'object') return false
  const rows = Object.entries(q.phases)
  if (!['ISLAND','STRUCTURE','INDEX','FLUID_RELEASE'].every(k=>Object.hasOwn(q.phases,k))) return false
  for(const [stage,p] of rows) {
    if(!queued.has(stage) || !p || !natural(p.ticks) || !p.ticks || !natural(p.steps)
        || p.ticks > p.steps || p.steps > 8*p.ticks || !natural(p.over50Milliseconds)
        || p.over50Milliseconds > p.ticks || !duration(p.workMilliseconds) || !duration(p.maxMilliseconds)
        || p.workMilliseconds < p.maxMilliseconds || !p.yields || typeof p.yields !== 'object'
        || !Object.entries(p.yields).every(([why,n])=>causes.has(why) && natural(n))
        || sum(Object.values(p.yields)) !== p.ticks) return false
    const samples=timings.filter(t=>t?.stage===stage)
    if(samples.length!==1 || samples[0].samples!==p.steps) return false
    if(windows.includes(stage) && (!natural(p.waitTicks) || p.waitTicks>p.ticks || !natural(p.ticketRequests)
        || typeof p.synchronousFallback!=='boolean')) return false
    if(windows.includes(stage)&&q.scheduler==='windowed-v2'&&(
      !natural(p.syncSteps)||!natural(p.resumedSteps)||p.synchronousFallback!==(p.syncSteps>0)
      ||p.syncSteps+p.resumedSteps>p.steps-p.waitTicks||p.syncSteps>p.ticks-p.waitTicks
      ||(p.syncSteps===0?p.resumedSteps!==0:p.waitTicks<40))) return false
  }
  const total = key=>sum(rows.map(([,row])=>row[key]))
  const structure=q.phases.STRUCTURE
  return structure.ticks===structure.steps && structure.steps-structure.waitTicks===chunks
    && q.phases.INDEX.steps-q.phases.INDEX.waitTicks>=chunks
    && q.phases.ISLAND.waitTicks===q.terrainWaitTicks
    && q.phases.ISLAND.synchronousFallback===q.terrainSynchronousFallback
    && total('ticks')===q.ticks && total('steps')===q.steps
    && total('over50Milliseconds')===q.over50Milliseconds
    && Math.max(...rows.map(([,row])=>row.maxMilliseconds))===q.maxMilliseconds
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
        || !/^-?\d+$/.test(String(r.seed)) || !Array.isArray(r.timings) || !consistent(q,r.timings,chunks)) {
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
    const rolling = scheduling === 'windowed-v2'
    const detailed = rolling || scheduling === 'windowed-v1'
    const windowsMetric = get => detailed ? metric(r=>sum(Object.values(r.queueWork.phases).map(get))) : null
    return {structure, seed, pieces, blocks, chunks, scheduling, points, samples: rows.length,
      elapsedMs: metric(r => r.elapsedMilliseconds), ticks: metric(r => r.queueWork?.ticks),
      waitTicks: metric(r => r.queueWork?.terrainWaitTicks),
      extraSteps: metric(r => r.queueWork?.idleTerrainSteps),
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
  console.log('Medians per workload and scheduler. Stage work excludes waiting. No automatic acceptance verdict.')
  console.log({excluded, unreadable})
}

module.exports = {summarize, readDirectory, readDirectories, parseBuild}
