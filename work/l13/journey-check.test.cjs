'use strict'
const test = require('node:test')
const assert = require('node:assert/strict')
const path = require('node:path')
const fs = require('node:fs')
const { compare } = require('./journey-check.cjs')

// Use the actual Java serializer, including the long seed and both kinds of endpoint.
const fixture = path.join(__dirname, 'bridge/build/reports/l13-fixture/synthetic.json')
assert.ok(fs.existsSync(fixture), '先运行桥接测试 RouteInspectionTest 生成合成快照')
const sample = fs.readFileSync(fixture, 'utf8')
function capture(n, load = 'A') {
  const report = JSON.parse(sample)
  report.ledgerLoadId = load
  report.gameTime = n
  report.capturedAtUtc = new Date(1000 * n).toISOString()
  report.entranceChecks = [{ portal: report.scope, state: 'INTACT', retirement: 'WAIT' }]
  return report
}
function changed(mutate) {
  const first = capture(1), second = capture(2)
  mutate(second.portals[0], second, first.portals[0], first)
  return compare([first, second])
}
const codes = result => result.issues.map(x => x.code)

test('real serialized shape, returning and releasing a finished operation never certify gameplay', () => {
  const out = changed((p, r) => {
    p.participants[0].presence = 'EXITED'
    p.allParticipantsSafelyExited = true
    r.travelOperations = []
  })
  assert.deepEqual(out.issues, [])
  assert.deepEqual(out.missing, [])
  assert.equal(out.runtimeAcceptancePassed, false)
})
test('two copies of one export or exports from a single load do not prove reload', () => {
  assert.ok(codes(compare([capture(1), capture(1)])).includes('duplicate_capture'))
  assert.deepEqual(compare([capture(1), capture(2)], null, true).missing, ['reload'])
  const across = compare([capture(1), capture(2, 'B')], null, true)
  assert.equal(across.ledgerLoads, 2)
  assert.deepEqual(across.missing, [])
})
test('a reload requires fresh resident evidence, temporarily unloaded endpoints are inconclusive', () => {
  const second = capture(2, 'B')
  second.routeChecks[0].state = 'UNLOADED'
  second.entranceChecks[0].state = 'UNAVAILABLE'
  const out = compare([capture(1), second], null, true)
  assert.deepEqual(out.issues, [])
  assert.deepEqual(out.missing, ['entrance', 'route_targets'])
  assert.deepEqual(compare([capture(1), second, capture(3, 'B')], null, true).missing, [])
})
test('the 64 bit seed remains comparable across the JavaScript precision boundary', () => {
  const out = changed((p, _, before) => {
    p.seedExact = (BigInt(before.seedExact) - 1n).toString()
    assert.equal(Number(before.seedExact), Number(p.seedExact))
  })
  assert.ok(codes(out).includes('seed_changed'))
})
test('target state alone is insufficient when the recorded owner or internal endpoint disagrees', () => {
  const out = changed((p, r) => {
    r.routeChecks[0].actualPortal = 'other'
    r.routeChecks[1].actualLocal.x++
  })
  assert.deepEqual(codes(out), ['target_disagrees', 'target_disagrees'])
  assert.ok(codes(changed((_, r) => { r.routeChecks[0].state = 'MISSING_BLOCK' })).includes('route_MISSING_BLOCK'))
})
test('anchor, participant, confirmed boss and fixed room history cannot silently disappear', () => {
  const out = changed((p, r, old) => {
    old.recordedDefeatedBossIds.push('final')
    p.destination.nativePocketId++
    p.returnAnchors = {}
    p.participants = []
  })
  for (const code of ['participant_lost', 'return_anchor_changed', 'boss_completion_lost', 'instance_or_routes_changed'])
    assert.ok(codes(out).includes(code))
})
test('changing a draw or duplicating it under another UUID is detected', () => {
  const out = changed((p, r) => {
    const op = r.travelOperations[0]
    op.outcome = 'LIMBO'
    r.travelOperations.push({ ...op, id: 'duplicate' })
  })
  for (const code of ['draw_or_owner_changed', 'parallel_draw', 'wrong_landing_dimension']) assert.ok(codes(out).includes(code))
})
test('ordinary portal cannot close and a surviving gold entrance is flagged', () => {
  const ordinary = changed(p => { p.phase = 'CLOSED' })
  assert.ok(codes(ordinary).includes('premature_closure'))
  const gold = changed((p, r, old, previous) => {
    for (const row of [old, p]) { row.kind = 'GOLD'; row.doorType = 'GOLD'; row.configuredTier = 0 }
    previous.travelOperations = r.travelOperations = []
    p.participants[0].presence = 'EXITED'
    p.allParticipantsSafelyExited = true
    p.phase = 'CLOSED'
  })
  assert.deepEqual(codes(gold), ['entrance_or_link_changed'])
})
test('cross-boundary references and repeated old sessions cannot validate a return', () => {
  const old = capture(1)
  old.portals[0].internalLinks[0].target.x = 45
  old.routeChecks[1].actualLocal.x = 45
  const out = compare([old, capture(2, 'B'), capture(3)], null, true)
  assert.ok(codes(out).includes('endpoint_outside_pocket'))
  assert.ok(codes(out).includes('load_revisited'))
})
test('personal travel never inherits an exploration roll', () => {
  const out = changed((p, r) => {
    r.travelOperations[0].route = 'LIVING_EXIT'
    r.travelOperations[0].outcome = 'LIMBO'
  })
  assert.ok(codes(out).includes('living_limbo'))
})
test('unverified legacy reports and malformed or mixed input cannot pass', () => {
  const old = capture(1)
  delete old.entranceChecks
  delete old.routeChecks
  delete old.portals[0].seedExact
  assert.deepEqual(compare([old]).missing, ['exact_seed','entrance','route_targets','comparison'])
  const bad = capture(2)
  bad.scope = 'different'
  assert.throws(() => compare([old, bad]))
  assert.throws(() => compare([]))
  assert.throws(() => compare([{...old, runtimeAcceptancePassed:true}]))
})

test('a legacy door without a type is inconclusive and cannot conceal later changes',()=>{
  const old=capture(2)
  delete old.portals[0].doorType
  const first=capture(1),last=capture(3)
  const result=compare([first,old,last])
  assert.deepEqual(result.issues,[])
  assert.deepEqual(result.missing,['door_type'])
  last.portals[0].doorType='ECHO'
  assert.ok(codes(compare([first,old,last])).includes('entrance_changed'))
  old.portals[0].entrance.x++
  assert.ok(codes(compare([first,old])).includes('entrance_changed'))
})
