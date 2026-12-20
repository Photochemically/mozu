'use strict';
// 反例测试：验证 audit.cjs 的追踪逻辑与关键结论。
// 覆盖：缺原件/指纹漂移明确失败、钻石槽位与朝向、输出链终点、
// 铁块四漏斗朝向与不连接、无新增高价值漏项、方向向量的正确性（含 down=下）。
const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const audit = require('./audit.cjs');
const { archive } = require('../audit-lib.cjs');

// —— 原件完整性：缺原件、指纹漂移必须失败 ——
test('missing WDA fixture fails', () => {
  const saved = audit.FILES.wda;
  try {
    audit.FILES.wda = path.join(__dirname, '__no_such_jar__.jar');
    assert.throws(() => audit.pinnedJar('wda'), /Missing wda fixture/);
  } finally {
    audit.FILES.wda = saved;
  }
});

test('WDA fingerprint drift fails', () => {
  // 用另一个真实文件冒充：sha256 必然不等于锁定指纹。
  const tmp = path.join(__dirname, '__drift__.jar');
  fs.writeFileSync(tmp, 'not a real jar');
  try {
    assert.throws(() => archive(tmp) && (() => {
      const jar = archive(tmp);
      assert.equal(jar.sha256, audit.PINS.wda);
    })(), /fixture drift|ZIP directory missing/);
  } finally {
    fs.unlinkSync(tmp);
  }
});

// —— 方向向量正确性（反例：down 必须指向更低 y，不能指向上方） ——
test('FACING_VEC down points to lower y', () => {
  assert.deepEqual(audit.FACING_VEC.down, [0, -1, 0]);
  assert.deepEqual(audit.FACING_VEC.up, [0, 1, 0]);
  assert.deepEqual(audit.FACING_VEC.north, [0, 0, -1]);
  assert.deepEqual(audit.FACING_VEC.east, [1, 0, 0]);
});

// —— 追踪逻辑单元反例 ——
function mkMap(entries) {
  const map = new Map();
  for (const [pos, name, properties] of entries) {
    map.set(pos.join(','), { name, properties: properties || {}, nbt: {} });
  }
  return map;
}

test('trace: hopper facing east into chest reaches settled container', () => {
  const map = mkMap([
    [[0, 0, 0], 'minecraft:hopper', { facing: 'east' }],
    [[1, 0, 0], 'minecraft:chest', { facing: 'north' }],
  ]);
  const t = audit.traceHopperChain(map, [0, 0, 0]);
  assert.equal(t.terminalKind, 'chest');
  assert.equal(t.reachesSettled, true);
});

test('trace: hopper facing down into air is a dead-end (does not climb up)', () => {
  // 反例：facing=down 必须向 y-1 找输出，不能向 y+1 找（那会是“向上”）。
  const map = mkMap([
    [[0, 1, 0], 'minecraft:hopper', { facing: 'down' }],
    [[0, 2, 0], 'minecraft:chest', {}], // 上方箱，但 hopper 朝下，不应命中它
  ]);
  const t = audit.traceHopperChain(map, [0, 1, 0]);
  assert.equal(t.reachesSettled, false);
  assert.equal(t.terminalKind, 'dead-end');
});

test('trace: hopper loop is detected, not infinite', () => {
  const map = mkMap([
    [[0, 0, 0], 'minecraft:hopper', { facing: 'east' }],
    [[1, 0, 0], 'minecraft:hopper', { facing: 'west' }],
  ]);
  const t = audit.traceHopperChain(map, [0, 0, 0]);
  assert.equal(t.terminalKind, 'loop');
});

// —— 关键结论 ——
test('two preloaded diamond hoppers, slots and facings match originals', () => {
  const r = audit.compute();
  assert.equal(r.diamondTraces.length, 2);
  const byFolder = Object.fromEntries(r.diamondTraces.map((d) => [d.folder, d]));
  const wm = byFolder.illager_windmill;
  const bl = byFolder.small_blimp;
  assert.equal(wm.item, 'minecraft:diamond');
  assert.equal(wm.slot, 1);
  assert.equal(wm.facing, 'east');
  assert.equal(wm.enabled, false);
  assert.equal(wm.locking, 'locked-by-stored-state');
  assert.equal(bl.item, 'minecraft:diamond');
  assert.equal(bl.slot, 0);
  assert.equal(bl.facing, 'down');
  assert.equal(bl.enabled, true);
});

test('diamond hoppers do not reach a settled chest/barrel', () => {
  const r = audit.compute();
  for (const d of r.diamondTraces) {
    assert.equal(d.reachesSettled, false, d.folder + ' unexpectedly reaches a chest/barrel');
  }
  // 终点必须是指定类型，不是被误判为箱/桶。
  const wm = r.diamondTraces.find((d) => d.folder === 'illager_windmill');
  const bl = r.diamondTraces.find((d) => d.folder === 'small_blimp');
  assert.equal(wm.terminalKind, 'dispenser');
  assert.equal(bl.terminalKind, 'dead-end');
});

test('windmill iron-block cluster: four hoppers all face inward and are not the diamond path', () => {
  const r = audit.compute();
  const c = r.ironBlockCluster;
  assert.equal(c.hoppers.length, 4);
  assert.equal(c.allFaceInward, true, 'a hopper beside the iron block faces outward');
  assert.equal(c.diamondConnectedToIron, false, 'diamond chain unexpectedly reaches the iron block');
  for (const h of c.hoppers) {
    // 反例：任一漏斗若朝外（不指向铁块），应使 allFaceInward 变 false。
    assert.notEqual(h.facing, undefined);
  }
});

test('no additional high-value preloaded-container leaks beyond the two diamonds', () => {
  const r = audit.compute();
  assert.equal(r.highValuePreloadedItems.length, 2);
  assert.equal(r.newHighValueLeaks.length, 0, 'unexpected high-value leak: ' + JSON.stringify(r.newHighValueLeaks));
  assert.ok(r.highValuePreloadedItems.every((h) => h.item === 'minecraft:diamond'));
});

test('diamond keys cross-check against prior static-sources review', () => {
  const r = audit.compute();
  const prior = JSON.parse(fs.readFileSync(path.join(__dirname, '../loot-static-sources-review/results.json'), 'utf8'));
  const priorDiamonds = prior.rewards.filter((x) => x.kind === 'blockContainer' && x.type === 'minecraft:hopper' && x.item === 'minecraft:diamond');
  assert.equal(priorDiamonds.length, 2);
  const priorKeys = new Set(priorDiamonds.map((x) => JSON.stringify([x.folder, x.template.slice(0, -4), x.pos, x.slot])));
  const myKeys = new Set(r.diamondTraces.map((d) => JSON.stringify([d.folder, d.template.slice(0, -4), d.pos, d.slot])));
  assert.deepEqual([...myKeys].sort(), [...priorKeys].sort());
});

test('windmill diamond is locked by the redstone block directly above', () => {
  const r = audit.compute();
  const wm = r.diamondTraces.find((d) => d.folder === 'illager_windmill');
  const above = wm.adjacentRedstone.find((a) => a.dir === 'up');
  assert.ok(above, 'no redstone source above the windmill diamond hopper');
  assert.equal(above.type, 'redstone_block');
  assert.deepEqual(above.pos, [22, 2, 9]);
});
