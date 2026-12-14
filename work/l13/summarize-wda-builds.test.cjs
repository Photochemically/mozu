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
