'use strict'
// Read only the specified snapshot. Never infer absence from a zero count, a different source or an unloaded chunk.
const fs = require('node:fs')
const assert = require('node:assert/strict')
const integer = Number.isSafeInteger
const chunk = v => integer(v) && v >= -1875000 && v <= 1875000
const pair = a => Array.isArray(a) && a.length === 2 && a.every(chunk)
const known = new Map()
for (const suffix of ['plain', 'forest', 'taiga'])
  known.set('born_in_chaos_v1:dark_tower_' + suffix, ['bic_dark_tower_v', 'born_in_chaos_v1:dark_tower_plain'])
for (const suffix of ['plains', 'forest'])
  known.set('born_in_chaos_v1:observation_tower_' + suffix, ['bic_lookout_iv', 'born_in_chaos_v1:observation_tower_plains'])
for (const suffix of ['spruce', 'main', 'sand', 'leaf'])
  known.set('apotheosis:tower_' + suffix, ['apo_' + suffix + '_iv', 'apotheosis:tower_' + suffix])

function check(report, id, home, here) {
  assert.ok(known.has(id) && pair(home) && pair(here), '请指定已接入塔的注册名、起点和观察区块坐标')
  assert.ok(report.source === 'current_server_memory' && report.reportSchema === 2 &&
    report.runtimeAcceptancePassed === false, '不支持的实例快照')
  const data = report.towerRouting
  const pending = reason => ({ status: 'INCOMPLETE', reason })
  if (!data || data.mode === 'OFF') return pending('未启用本次分流')
  assert.ok(['REDIRECT', 'OBSERVE'].includes(data.mode) && typeof data.expired === 'boolean')
  if (data.expired) return pending('数据包已重载，需重启存档')
  const redirect = data.mode === 'REDIRECT'
  const row = data.sources[id]
  assert.deepEqual([row.gate, row.target], known.get(id), '来源和口袋目标不匹配')
  const {validStarts: n, suppressedStarts: denied, lastStartChunks: recent} = row
  assert.ok(typeof row.preflight === 'boolean' && integer(n) && n >= 0 && integer(denied))
  assert.equal(denied, redirect && row.preflight ? n : 0, '模式、预检与拦截次数冲突')
  assert.ok(Array.isArray(recent) && recent.length === Math.min(n, 16) && recent.every(pair))
  if (!row.preflight) return pending('原件或口袋未通过预检，保留该组自然建筑')
  const probe = data.probe
  if (!probe || probe.loaded !== true || probe.chunkX !== here[0] || probe.chunkZ !== here[1])
    return pending('没有在目标主世界区块读取引用')
  if (!row.startStates || row.probeReferences == null || row.probeStart == null) return pending('缺结构登记证据')
  assert.ok(Array.isArray(row.startStates) && row.startStates.length === recent.length &&
    row.startStates.every(s => ['UNLOADED','PRESENT','ABSENT'].includes(s)))
  assert.ok(integer(row.probeReferences) && row.probeReferences >= 0 && typeof row.probeStart === 'boolean')
  const matches = recent.map(([x,z],i) => x === home[0] && z === home[1] ? i : -1).filter(i => i >= 0)
  if (!matches.length) return pending(n ? '最近记录中没有指定起点' : '本次会话没有该塔的有效生成')
  const state = row.startStates[matches.at(-1)]
  if (state === 'UNLOADED') return pending('起点区块尚未加载')
  assert.equal(state, redirect ? 'ABSENT' : 'PRESENT', '起点登记和拦截结果冲突，请核实区块与模组')
  if (redirect && (row.probeStart || row.probeReferences))
    return pending('指定起点已拦截，但观察区块仍有同种塔，需查邻塔或旧区块')
  return {status: redirect ? 'SUPPRESSED' : 'OBSERVED', id, home, here,
    references: row.probeReferences, gate: row.gate, target: row.target}
}

module.exports = {check}
if (require.main === module) {
  try {
    const [file, id, ...args] = process.argv.slice(2)
    assert.ok(file && args.length === 4 && args.every(s => /^-?\d+$/.test(s)),
      '用法 node tower-check.cjs 快照.json 结构ID 起点区块X 起点区块Z 观察区块X 观察区块Z')
    const result = check(JSON.parse(fs.readFileSync(file, 'utf8')), id, args.slice(0,2).map(Number), args.slice(2).map(Number))
    console.log(JSON.stringify(result, null, 2))
    if (result.status === 'INCOMPLETE') process.exitCode = 2
  } catch (error) {
    console.error(error.message)
    process.exitCode = 1
  }
}
