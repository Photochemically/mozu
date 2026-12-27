'use strict'
// Read explicit state exports only. Never discover a world directory or modify a save.
const fs = require('node:fs')
const { isDeepStrictEqual: equal } = require('node:util')
const { ok } = require('node:assert/strict')
const site = v => {
  ok(v && typeof v.dimension === 'string' && v.dimension && [v.x, v.y, v.z].every(Number.isSafeInteger), '无效站位')
  return JSON.stringify([v.dimension, v.x, v.y, v.z])
}

// Presence alone can span disconnects, separate visits or stale callbacks.
// A party trace needs the same pair visibly inside, split, then both returned.
function partyTrace(frames) {
  let concurrent = false, split = false
  const pairs = new Map()
  let currentLoad
  for (const {load, tick, present, returned} of frames) {
    if (!load || !Number.isSafeInteger(tick)) { pairs.clear(); continue }
    if (currentLoad !== load) { pairs.clear(); currentLoad = load }
    for (const [key, pair] of pairs) {
      const {a, b} = pair
      if (tick <= pair.tick) continue
      if (pair.first && returned.has(a) && returned.has(b)) return {concurrent, split, bothReturned:true}
      if (pair.first && !returned.has(pair.first)) { pairs.delete(key); continue }
      if (!pair.first && (returned.has(a) && present.has(b) || returned.has(b) && present.has(a))) {
        pair.first = returned.has(a) ? a : b
        pair.tick = tick
        split = true
      }
    }
    const players = [...present].sort()
    for (const [i, a] of players.entries()) for (let j=i+1;j<players.length;j++) {
      const b=players[j], key=JSON.stringify([a,b])
      concurrent = true
      if (!pairs.has(key)) pairs.set(key, {a,b,tick})
    }
  }
  return {concurrent, split, bothReturned:false}
}

function compare(reports, requested, requireReload = false, requireParty = false) {
  const frames = []
  ok(reports.length, '至少提供一份快照')
  const id = requested || reports.find(r => r.portals?.length === 1)?.portals[0].id
  ok(id, '全服快照有多个实例，请用 --portal 指定 UUID')
  const issues = [], notes = [], history = [], missing = new Set()
  const loads = new Set(), times = new Set(), participants = new Set()
  const ops = new Map(), defeated = new Set(), anchors = new Map(), verified = new Set()
  let pinned, identity, doorType, selection, latestTime, lastLoad, arrival = false, closed = false, physical = false, endpoints = []
  for (const [i, r] of reports.entries()) {
    const issue = code => issues.push({ sample: i + 1, code })
    const note = code => notes.push({ sample: i + 1, code })
    ok(r.source === 'current_server_memory' && r.reportSchema === 2 && r.runtimeAcceptancePassed === false, '不支持的快照')
    ok(r.portalCount === r.portals.length && (r.scope === 'all_instances' || r.scope === id), '快照范围不匹配')
    const rows = r.portals.filter(p => p.id === id)
    ok(rows.length === 1, '快照缺少指定实例或有重复记录')
    const p = rows[0]
    ok(['EXPLORATION','UNSTABLE','GOLD'].includes(p.kind) &&
      ['NEW','PREPARING','RESERVED','GENERATING','READY','FAILED','CLOSING','CLOSED'].includes(p.phase), '未知门或生命周期状态')
    const bounds = p.destination?.bounds
    const inside = point => p.destination && point.dimension === p.destination.dimension &&
      ['x','y','z'].every((axis,n) => point[axis] >= bounds[n] && point[axis] <= bounds[n+3])
    if (p.destination) {
      ok(Array.isArray(bounds) && bounds.length === 6 && bounds.every(Number.isSafeInteger), '缺少实例边界')
      if (!inside(p.destination.arrival)) issue('arrival_outside_pocket')
    }
    if (p.exits.some(s => !inside(s)) || p.internalLinks.some(l => !inside(l.source) || !inside(l.target)))
      issue('endpoint_outside_pocket')
    if (r.capturedAtUtc) {
      if (times.has(r.capturedAtUtc)) issue('duplicate_capture')
      times.add(r.capturedAtUtc)
    } else missing.add('capture_timestamp')
    if (r.ledgerLoadId) {
      if (lastLoad && lastLoad !== r.ledgerLoadId && loads.has(r.ledgerLoadId)) issue('load_revisited')
      lastLoad = r.ledgerLoadId
      if (requireReload && loads.size && !loads.has(r.ledgerLoadId)) {
        if (!physical) missing.add('previous_entrance')
        if (endpoints.some(s => !verified.has(s))) missing.add('previous_targets')
        physical = false
        verified.clear()
      }
      loads.add(r.ledgerLoadId)
    } else if (requireReload) missing.add('load_id')
    if (!Number.isSafeInteger(r.gameTime)) missing.add('game_time')
    if (r.gameTime < latestTime) issue('time_reversed')
    latestTime = r.gameTime
    if (!p.seedExact) missing.add('exact_seed')
    if (p.seedExact != null) ok(/^-?\d+$/.test(p.seedExact) && typeof p.seedExact === 'string', '无效种子')
    // Older schema-2 exports predate the doorType field. Record the gap, but
    // never forget the most recent observed type across an incomplete capture.
    if (p.doorType === undefined) missing.add('door_type')
    else {
      ok(typeof p.doorType === 'string' && p.doorType.length > 0, '无效门型')
      if (doorType && doorType !== p.doorType) issue('entrance_changed')
      doorType = p.doorType
    }
    const key = [p.kind, p.configuredTier, site(p.entrance)]
    if (identity && !equal(key, identity)) issue('entrance_changed')
    identity = key
    if (selection && !equal(selection, p.selection)) issue('selection_changed')
    if (p.selection) selection = p.selection
    if (closed && p.phase !== 'CLOSED') issue('closed_reopened')
    if (p.phase === 'FAILED') issue('quarantined')
    if (p.phase === 'CLOSING') note('closing')
    closed = p.phase === 'CLOSED'
    if (p.phase === 'READY' && (!p.destination || !p.exits.length)) issue('ready_without_destination_or_exits')
    const routes = [...p.exits.map(s => [site(s), 'EXIT']),
      ...p.internalLinks.map(l => [site(l.source), 'INTERNAL', site(l.target)])]
    const bySource = new Map(routes.map(([s, kind, target]) => [s, { kind, target }]))
    if (bySource.size !== routes.length) issue('duplicate_endpoint')
    if (p.phase === 'READY' || pinned) {
      const fixed = [p.effectiveTier, p.structure, p.destination, routes.sort(), p.protectedBlocks.map(site).sort()]
      if (pinned && !equal(pinned, fixed)) issue('instance_or_routes_changed')
      if (pinned && !['READY','CLOSING','CLOSED'].includes(p.phase)) issue('ready_reverted')
      pinned = fixed
    }
    endpoints = [...bySource.keys()]
    if (arrival && !p.hasConfirmedArrival) issue('arrival_lost')
    arrival ||= p.hasConfirmedArrival
    const living = new Set(p.livingVisitors)
    if (living.size !== p.livingVisitors.length) issue('duplicate_living_visitor')
    const online = new Map()
    if (requireParty) for (const player of r.onlinePlayers || []) {
      ok(typeof player.id === 'string' && player.id && typeof player.alive === 'boolean','无效在线玩家')
      site(player.position)
      if (online.has(player.id)) issue('duplicate_online_player')
      online.set(player.id, player)
    }
    const present = new Set(), returned = new Set()
    const seen = new Set()
    for (const v of p.participants) {
      if (seen.has(v.player)) issue('duplicate_participant')
      seen.add(v.player)
      if (!['ACTIVE','EXITED','ENTERING','DISCONNECTED','AWAITING_RESPAWN'].includes(v.presence)) issue('invalid_presence')
      const live = online.get(v.player)
      if (live?.alive && !living.has(v.player) && v.sourceAnchor) {
        if (v.presence === 'ACTIVE' && p.phase === 'READY' && inside(live.position)) present.add(v.player)
        if (v.presence === 'EXITED' && live.position.dimension === v.sourceAnchor.dimension &&
          ['minecraft:overworld','minecraft:the_nether','minecraft:the_end'].includes(v.sourceAnchor.dimension)) returned.add(v.player)
      }
      if (v.temporarilyInLivingSpace !== living.has(v.player)) issue('living_status_disagrees')
      if (!v.sourceAnchor || !p.returnAnchors[v.player]) issue('participant_missing_anchor')
      else if (site(v.sourceAnchor) !== site(p.returnAnchors[v.player])) issue('participant_anchor_disagrees')
    }
    if (requireParty) frames.push({load:r.ledgerLoadId, tick:r.gameTime, present, returned})
    for (const player of participants) if (!seen.has(player)) issue('participant_lost')
    for (const player of seen) participants.add(player)
    const allOut = Boolean(p.hasConfirmedArrival && seen.size && p.participants.every(v => v.presence === 'EXITED'))
    if (allOut !== p.allParticipantsSafelyExited) issue('exit_summary_disagrees')
    if ((closed || p.phase === 'CLOSING') && (p.kind === 'EXPLORATION' || !allOut || living.size)) issue('premature_closure')
    for (const [player, old] of anchors) {
      if (!p.returnAnchors[player] || site(p.returnAnchors[player]) !== old) issue('return_anchor_changed')
    }
    for (const [player, value] of Object.entries(p.returnAnchors)) anchors.set(player, site(value))
    for (const boss of defeated) if (!p.recordedDefeatedBossIds.includes(boss)) issue('boss_completion_lost')
    for (const boss of p.recordedDefeatedBossIds) defeated.add(boss)
    const active = new Set(), operationIds = new Set()
    for (const op of r.travelOperations.filter(t => t.portal === id)) {
      if (operationIds.has(op.id)) issue('duplicate_operation')
      operationIds.add(op.id)
      if (!['DESTINATION','LIMBO'].includes(op.outcome) || !['PREPARED','LANDED'].includes(op.state) ||
        ![p.kind + '_ENTER', p.kind + '_EXIT', 'LIVING_ENTER', 'LIVING_EXIT'].includes(op.route)) issue('invalid_transit')
      const route = op.player + '/' + op.route
      if (active.has(route)) issue('parallel_draw')
      active.add(route)
      const prior = ops.get(op.id)
      const signature = [route, op.outcome, site(op.source), site(op.anchor)]
      if (prior && !equal(signature, prior.signature)) issue('draw_or_owner_changed')
      if (prior?.landed && (!equal(op.landing, prior.landed) || op.state !== 'LANDED')) issue('landing_reverted')
      if (op.state === 'LANDED' && !op.landing) issue('landing_missing')
      if (op.route.startsWith('LIVING_') && op.outcome === 'LIMBO') issue('living_limbo')
      if (!op.route.startsWith('LIVING_')) {
        if (op.outcome === 'LIMBO' && p.kind === 'GOLD') issue('gold_limbo')
        const world = op.outcome === 'LIMBO' ? 'dimdoors:limbo' :
          op.route.endsWith('_ENTER') ? 'dimdoors:dungeon_pockets' : op.anchor.dimension
        if (op.landing && op.landing.dimension !== world) issue('wrong_landing_dimension')
        if (anchors.get(op.player) !== site(op.anchor)) issue('transit_anchor_disagrees')
        if (op.route.endsWith('_ENTER')) {
          if (site(op.source) !== site(p.entrance) || site(op.anchor) !== site(p.entrance)) issue('wrong_entry_source')
          if (op.outcome === 'DESTINATION' && op.landing && !inside(op.landing)) issue('arrival_outside_pocket')
        } else if (bySource.get(site(op.source))?.kind !== 'EXIT') issue('unregistered_exit')
      }
      ops.set(op.id, { signature, landed: op.state === 'LANDED' ? op.landing : null })
    }
    const door = r.entranceChecks?.filter(x => x.portal === id) || []
    if (door.length > 1) issue('duplicate_entrance_check')
    const state = door[0]?.state
    if (closed || p.phase === 'CLOSING') physical = false
    if (!state || ['UNLOADED','UNAVAILABLE','NO_RIFT'].includes(state)) note('entrance_unconfirmed')
    else if (p.phase === 'CLOSING') {
      if (!['CLEAR','LOWER_ONLY','INTACT'].includes(state)) issue('closing_blocked')
    } else if (state !== (closed ? 'CLEAR' : 'INTACT')) issue('entrance_or_link_changed')
    else physical = true
    const inspected = new Set()
    for (const check of r.routeChecks || []) {
      ok(r.scope === id && r.portals.length === 1, '路线核验仅支持单实例快照')
      const s = site(check.source), route = bySource.get(s)
      if (inspected.has(s) || !route || check.kind !== route.kind) { issue('unexpected_route_check'); continue }
      inspected.add(s)
      if (check.state === 'MATCHED') {
        if (route.kind === 'EXIT' ? check.actualPortal !== id : !check.actualLocal || site(check.actualLocal) !== route.target)
          issue('target_disagrees')
        else verified.add(s)
      } else if (['UNLOADED','NO_RESIDENT_RIFT','UNAVAILABLE'].includes(check.state)) note('route_unconfirmed')
      else issue('route_' + check.state)
    }
    history.push({ sample: i + 1, phase: p.phase, entrance: state || 'UNKNOWN', participants: seen.size,
      living: living.size, pendingOrLanded: active.size, defeatedBosses: defeated.size, seenRoutes: inspected.size })
  }
  if (new Set(reports.map(r => r.portals.find(p => p.id === id).seedExact).filter(Boolean)).size > 1)
    issues.push({code:'seed_changed'})
  if (requireReload && loads.size < 2) missing.add('reload')
  if (!physical) missing.add('entrance')
  if (!pinned) missing.add('ready_instance')
  if (endpoints.some(s => !verified.has(s))) missing.add('route_targets')
  if (history.at(-1).phase === 'CLOSING') missing.add('closure')
  if (reports.length < 2) missing.add('comparison')
  const party = requireParty && partyTrace(frames)
  if (requireParty && !party.bothReturned) missing.add(!party.concurrent ? 'party_together' :
    !party.split ? 'party_separate_exit' : 'party_both_returned')
  return { portal: id, ledgerLoads: loads.size, runtimeAcceptancePassed: false, history, issues, missing: [...missing], notes,
    ...(requireParty ? {party} : {}) }
}
module.exports = { compare }
if (require.main === module) {
  try {
    const args = process.argv.slice(2)
    const options = new Set()
    let id
    while (args[0]?.startsWith('--')) {
      const flag = args.shift()
      ok(['--portal','--reload','--party'].includes(flag) && !options.has(flag), '无效或重复的选项')
      options.add(flag)
      if (flag === '--portal') { id = args.shift(); ok(id && !id.startsWith('--'), '缺少实例编号') }
    }
    const result = compare(args.map(f => JSON.parse(fs.readFileSync(f, 'utf8'))), id, options.has('--reload'), options.has('--party'))
    console.log(JSON.stringify(result, null, 2))
    process.exitCode = result.issues.length ? 1 : result.missing.length ? 2 : 0
  } catch (error) { console.error(error.message); process.exitCode = 1 }
}
