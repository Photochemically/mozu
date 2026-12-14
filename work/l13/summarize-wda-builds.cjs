'use strict'
// Read-only WDA timing summary. Never exports paths, portal IDs, coordinates or player data.
const fs = require('node:fs')
const path = require('node:path')

function median(values) {
  const sorted = values.filter(Number.isFinite).sort((a, b) => a - b)
  const n = sorted.length
  return n ? Number(((sorted[Math.floor((n - 1) / 2)] + sorted[Math.floor(n / 2)]) / 2).toFixed(2)) : null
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
        || !/^-?\d+$/.test(String(r.seed)) || !Array.isArray(r.timings)) {
      excluded++
      continue
    }
    seen.add(r.runId)
    const scheduling = !q ? 'legacy' : q.idleTerrainSteps == null ? 'paced' : 'adaptive'
    const signature = [r.structure, String(r.seed), r.plannedPieceCount, p.terrainBlocksWritten, chunks, scheduling]
    const key = JSON.stringify(signature)
    if (!groups.has(key)) groups.set(key, {signature, rows: []})
    groups.get(key).rows.push(r)
  }
  const summaries = Array.from(groups.values(), ({signature, rows}) => {
    const [structure, seed, pieces, blocks, chunks, scheduling] = signature
    const metric = get => median(rows.map(get))
    const stage = name => metric(r => r.timings.find(t => t?.stage === name)?.measuredMilliseconds)
    return {structure, seed, pieces, blocks, chunks, scheduling, samples: rows.length,
      elapsedMs: metric(r => r.elapsedMilliseconds), ticks: metric(r => r.queueWork?.ticks),
      waitTicks: metric(r => r.queueWork?.terrainWaitTicks),
      extraSteps: metric(r => r.queueWork?.idleTerrainSteps),
      planningMs: stage('PLANNING'), islandMs: stage('ISLAND'), finalMs: stage('FINALIZATION'),
      maxQueueMs: metric(r => r.queueWork?.maxMilliseconds),
      fallbackRuns: rows.every(r => typeof r.queueWork?.terrainSynchronousFallback === 'boolean')
        ? rows.filter(r => r.queueWork.terrainSynchronousFallback).length : null}
  })
  return {summaries, excluded}
}

function readDirectory(dir) {
  const reports = []
  let unreadable = 0
  for (const entry of fs.readdirSync(dir, {withFileTypes: true})) {
    if (!entry.isFile() || !/^wda-build-.*\.json$/i.test(entry.name)) continue
    try {
      // Minecraft seeds are signed longs, including those beyond JS integer precision.
      const json = fs.readFileSync(path.join(dir, entry.name), 'utf8')
      reports.push(JSON.parse(json.replace(/("seed"\s*:\s*)(-?\d+)(?=\s*[,}])/, '$1"$2"')))
    } catch { unreadable++ }
  }
  return {...summarize(reports), unreadable}
}

if (require.main === module) {
  if (!process.argv[2]) throw new Error('Usage: node summarize-wda-builds.cjs <expedition_reports directory>')
  const {summaries, excluded, unreadable} = readDirectory(process.argv[2])
  console.table(summaries)
  console.log('Medians per workload and scheduler. Stage work excludes waiting. No automatic acceptance verdict.')
  console.log({excluded, unreadable})
}

module.exports = {summarize, readDirectory}
