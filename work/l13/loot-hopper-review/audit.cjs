'use strict';
// B4 预装漏斗与关联机关的只读审查。
// 复用 ../audit-lib.cjs 与上两轮（loot-static-sources-review、loot-material-substitution-review）
// 的结论，核对锁定 WDA 2.1.58 原件中 illager_windmill_part_0 与 small_blimp_part_0 的
// 预装钻石漏斗：追踪钻石所在槽、漏斗朝向、输入/输出容器、锁定与红石条件、比较器，
// 以及风车铁块旁四个漏斗与预装钻石是否相连。
// 只读：不改物品、不清空漏斗、不写运行时代码、不读存档、不启动游戏。
//
// 运行（仓库根目录）：
//   node work/l13/loot-hopper-review/audit.cjs            # 与 results.json 逐字段比对
//   node work/l13/loot-hopper-review/audit.cjs --write    # 重建本目录 results.json
// 原件路径可用 MOZU_WDA_JAR 覆盖，模组目录用 MOZU_MODS。
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const { archive, readNbt } = require('../audit-lib.cjs');

const OUT = path.join(__dirname, 'results.json');
const DUNGEONS = path.join(__dirname, '../bridge/src/main/resources/data/expedition_bridge/expedition_dungeons');

// 锁定原件：WDA 2.1.58。指纹来自 work/l13/audit/target-versions.json 与 manifest.json。
const PINS = {
  wda: 'f8f1254dbe7ed7c1d5403f20361a36f0d0587c82b71313e3f427c7f1ce7c8a90',
};
const FILES = {
  wda: process.env.MOZU_WDA_JAR
    || path.join(process.env.MOZU_MODS || 'C:/mods', 'DungeonsArise-1.20.x-2.1.58-release.jar'),
};

function pinnedJar(key) {
  assert.ok(fs.existsSync(FILES[key]), 'Missing ' + key + ' fixture: ' + FILES[key]);
  const jar = archive(FILES[key]);
  assert.equal(jar.sha256, PINS[key], key + ' fixture drift');
  return jar;
}

// 本审查只关心的两个原件模板（其余预装容器作为“漏项”旁证一并扫描）。
const FOCUS_TEMPLATES = new Set([
  'data/dungeons_arise/structures/illager_windmill/illager_windmill_part_0.nbt',
  'data/dungeons_arise/structures/small_blimp/small_blimp_part_0.nbt',
]);

// 容器类型：追踪漏斗物品流向的终点。
const CONTAINER_TYPES = new Set([
  'minecraft:hopper', 'minecraft:chest', 'minecraft:trapped_chest', 'minecraft:barrel',
  'minecraft:dispenser', 'minecraft:dropper', 'minecraft:shulker_box',
  'minecraft:brewing_stand', 'minecraft:furnace', 'minecraft:blast_furnace', 'minecraft:smoker',
]);
// 桥接首开账本只结算箱/桶（与 loot-static-sources-review 的 TRACKED_BLOCKS 一致）。
const SETTLED_BLOCKS = new Set(['minecraft:chest', 'minecraft:barrel']);
// 六面方向向量（Minecraft：north=-Z、south=+Z、west=-X、east=+X）。
const FACING_VEC = {
  down: [0, -1, 0], up: [0, 1, 0],
  north: [0, 0, -1], south: [0, 0, 1],
  west: [-1, 0, 0], east: [1, 0, 0],
};
// 相邻可给漏斗供能的红石组件（静态锁定判据的旁证）。
const REDSTONE_SOURCES = new Set([
  'minecraft:redstone_block', 'minecraft:lever', 'minecraft:repeater', 'minecraft:comparator',
  'minecraft:redstone_torch', 'minecraft:redstone_wall_torch', 'minecraft:observer',
  'minecraft:target', 'minecraft:daylight_detector', 'minecraft:tripwire_hook',
  'minecraft:detector_rail', 'minecraft:redstone_wire', 'minecraft:button',
  'minecraft:polished_blackstone_button', 'minecraft:stone_button', 'minecraft:oak_button',
  'minecraft:spruce_button', 'minecraft:birch_button', 'minecraft:jungle_button',
  'minecraft:acacia_button', 'minecraft:dark_oak_button', 'minecraft:mangrove_button',
  'minecraft:cherry_button', 'minecraft:bamboo_button', 'minecraft:crimson_button',
  'minecraft:warped_button',
]);

// 高价值判据：与 loot-static-sources-review 的 isReward 对齐。
// 复用同一批 policy.json / values.json，避免重复维护分类。
const policy = require('../loot-budget/policy.json');
const values = require('../loot-valuation/values.json').items;
const DIAMOND_ITEMS = new Set(['minecraft:diamond', 'minecraft:diamond_block']);
const classSet = new Map();
for (const id of policy.apex) classSet.set(id, 'apex');
for (const id of policy.growth) classSet.set(id, 'growth');
for (const id of policy.artifact) classSet.set(id, 'artifact');
for (const id of policy.gear) classSet.set(id, 'gear');
for (const id of policy.bulk) classSet.set(id, 'bulk');
function classify(id) {
  if (classSet.has(id)) return classSet.get(id);
  if (Object.hasOwn(policy.convertibleSources, id)) return 'convertible';
  const v = values[id];
  if (!v) return 'unknown';
  if (v.restricted) return 'restricted';
  return v.tier; // early/mid/late/cosmetic
}
const REWARD_CLASSES = new Set(['apex', 'growth', 'artifact', 'gear', 'restricted', 'late']);
function isHighValue(id) {
  const cls = classify(id);
  return REWARD_CLASSES.has(cls)
    || (cls === 'bulk' && DIAMOND_ITEMS.has(id))
    || Object.hasOwn(policy.convertibleSources, id);
}
function countOf(it) {
  if (typeof it?.id !== 'string' || it.id === 'minecraft:air') return 0;
  const c = it.Count;
  return Number.isInteger(c) && c > 0 && c <= 127 ? c : 0;
}

// 候选建筑（provider=wda），与 bridge 的 expedition_dungeons 目录一致。
function loadCandidates() {
  const list = [];
  for (const file of fs.readdirSync(DUNGEONS)) {
    if (!file.endsWith('.json')) continue;
    const spec = JSON.parse(fs.readFileSync(path.join(DUNGEONS, file), 'utf8'));
    if (spec.provider === 'wda' && spec.target) list.push(spec.target.replace(/^dungeons_arise:/, ''));
  }
  list.sort();
  assert.equal(list.length, 29, 'unexpected WDA candidate count');
  return list;
}

// 单模板块表：pos -> {name, properties, nbt}。
function blockMap(raw) {
  const map = new Map();
  for (const b of raw.blocks || []) {
    const st = raw.palette[b.state];
    assert(st, 'invalid palette index');
    map.set(b.pos.join(','), { name: st.Name, properties: st.Properties || {}, nbt: b.nbt || {} });
  }
  return map;
}

// 沿漏斗朝向追踪物品输出链（只读）。返回链上每一步与终点结论。
// 终点：容器（可继续/可停）/ 空气或非容器（死路）。
function traceHopperChain(map, startPos) {
  const chain = [];
  const seen = new Set();
  let pos = startPos;
  for (let i = 0; i < 64; i++) {
    const key = pos.join(',');
    if (seen.has(key)) { chain.push({ pos, loop: true }); break; }
    seen.add(key);
    const cell = map.get(key);
    if (!cell) { chain.push({ pos, terminal: 'absent' }); break; }
    if (cell.name === 'minecraft:hopper') {
      chain.push({ pos, type: 'hopper', facing: cell.properties.facing, enabled: cell.properties.enabled });
      const vec = FACING_VEC[cell.properties.facing];
      assert(vec, 'unknown hopper facing ' + cell.properties.facing);
      pos = [pos[0] + vec[0], pos[1] + vec[1], pos[2] + vec[2]];
      continue;
    }
    if (CONTAINER_TYPES.has(cell.name)) {
      chain.push({ pos, type: cell.name.replace('minecraft:', ''), facing: cell.properties.facing });
      break;
    }
    chain.push({ pos, type: cell.name.replace('minecraft:', ''), terminal: 'non-container' });
    break;
  }
  const last = chain[chain.length - 1];
  const reachesSettled = chain.some((s) => s.type === 'chest' || s.type === 'barrel');
  const terminalKind = last && !last.loop
    ? (last.type === 'hopper' ? 'hopper' : (last.terminal === 'non-container' || last.terminal === 'absent' ? 'dead-end' : last.type))
    : 'loop';
  return { chain, reachesSettled, terminalKind };
}

// 六面邻居中的红石组件（静态锁定旁证）。redstone_block 恒供能；torch/wire 读 lit/power。
function adjacentRedstone(map, pos) {
  const out = [];
  for (const [dir, vec] of Object.entries(FACING_VEC)) {
    const key = [pos[0] + vec[0], pos[1] + vec[1], pos[2] + vec[2]].join(',');
    const cell = map.get(key);
    if (!cell) continue;
    if (!REDSTONE_SOURCES.has(cell.name)) continue;
    out.push({
      dir, pos: key.split(',').map(Number), type: cell.name.replace('minecraft:', ''),
      lit: cell.properties.lit, power: cell.properties.power, powered: cell.properties.powered,
      mode: cell.properties.mode, facing: cell.properties.facing,
    });
  }
  return out;
}

// 重扫候选目录所有“含物品”的预装容器（hopper/dropper/dispenser/箱子等），
// 用于“漏项”旁证：除两颗钻石外是否还有高价值漏项。
function scanPreloadedContainers(jar, candidateFolders) {
  const names = jar.names.filter((n) => /^data\/dungeons_arise\/structures\/[^/]+\/.+\.nbt$/.test(n));
  const rows = [];
  for (const name of names) {
    const folder = name.split('/')[3];
    if (!candidateFolders.has(folder)) continue;
    const raw = readNbt(jar.read(name));
    for (const b of raw.blocks || []) {
      const st = raw.palette[b.state];
      if (!st) continue;
      if (!CONTAINER_TYPES.has(st.Name)) continue;
      const nbt = b.nbt || {};
      const items = (nbt.Items || []).filter(countOf);
      if (!items.length) continue;
      rows.push({
        folder, template: name.split('/').slice(4).join('/'), type: st.Name,
        pos: b.pos, facing: st.Properties.facing, enabled: st.Properties.enabled,
        items: items.map((it) => ({ slot: it.Slot, id: it.id, count: it.Count })),
      });
    }
  }
  return rows;
}

let _cached = null;
function compute() {
  if (_cached) return _cached;
  const wda = pinnedJar('wda');
  const candidates = loadCandidates();
  const candidateFolders = new Set(candidates);

  // 1) 重扫所有含物品预装容器，提取高价值项。
  const containers = scanPreloadedContainers(wda, candidateFolders);
  const highValueItems = [];
  for (const c of containers) {
    for (const it of c.items) if (isHighValue(it.id)) {
      highValueItems.push({ folder: c.folder, template: c.template, type: c.type, pos: c.pos, item: it.id, count: it.count, slot: it.slot });
    }
  }

  // 2) 追踪两个钻石漏斗与风车铁块簇。
  const diamondTraces = [];
  for (const name of [...FOCUS_TEMPLATES]) {
    const raw = readNbt(wda.read(name));
    const map = blockMap(raw);
    const folder = name.split('/')[3];
    const template = name.split('/').slice(4).join('/');
    for (const b of raw.blocks || []) {
      const st = raw.palette[b.state];
      if (st.Name !== 'minecraft:hopper') continue;
      const items = (b.nbt?.Items || []).filter((it) => it.id === 'minecraft:diamond' && countOf(it));
      if (!items.length) continue;
      const diamond = items[0];
      const chain = traceHopperChain(map, b.pos);
      diamondTraces.push({
        folder, template, pos: b.pos, item: 'minecraft:diamond', count: diamond.Count,
        slot: diamond.Slot, facing: st.Properties.facing, enabled: st.Properties.enabled === 'true',
        outputChain: chain.chain, terminalKind: chain.terminalKind, reachesSettled: chain.reachesSettled,
        adjacentRedstone: adjacentRedstone(map, b.pos),
        locking: st.Properties.enabled === 'false' ? 'locked-by-stored-state' : 'unlocked-stored-state',
      });
    }
  }
  assert.equal(diamondTraces.length, 2, 'expected exactly 2 preloaded diamond hoppers');

  // 3) 风车铁块 (24,10,18) 旁四漏斗簇。
  const windmillRaw = readNbt(wda.read('data/dungeons_arise/structures/illager_windmill/illager_windmill_part_0.nbt'));
  const windmillMap = blockMap(windmillRaw);
  const ironPos = [24, 10, 18];
  assert.equal(windmillMap.get(ironPos.join(','))?.name, 'minecraft:iron_block', 'iron block drifted');
  const ironHoppers = [];
  for (const [dir, vec] of Object.entries(FACING_VEC)) {
    if (dir === 'up' || dir === 'down') continue;
    const key = [ironPos[0] + vec[0], ironPos[1] + vec[1], ironPos[2] + vec[2]].join(',');
    const cell = windmillMap.get(key);
    if (cell?.name === 'minecraft:hopper') {
      ironHoppers.push({ pos: key.split(',').map(Number), dir, facing: cell.properties.facing, enabled: cell.properties.enabled });
    }
  }
  assert.equal(ironHoppers.length, 4, 'expected 4 hoppers around the iron block');
  const allFaceInward = ironHoppers.every((h) => {
    const vec = FACING_VEC[h.facing];
    return h.pos[0] + vec[0] === ironPos[0] && h.pos[1] + vec[1] === ironPos[1] && h.pos[2] + vec[2] === ironPos[2];
  });
  // 钻石在 y=1，铁块在 y=10，且四漏斗都朝内；二者不同电路。
  const diamondConnectedToIron = diamondTraces.some((d) =>
    d.folder === 'illager_windmill' && d.outputChain.some((s) => s.pos && s.pos[0] === ironPos[0] && s.pos[1] === ironPos[1] && s.pos[2] === ironPos[2]));

  // 4) 与上轮静态来源结果交叉核对：6 项高价值预装中，2 颗钻石匹配。
  const prior = JSON.parse(fs.readFileSync(path.join(__dirname, '../loot-static-sources-review/results.json'), 'utf8'));
  const priorDiamonds = prior.rewards.filter((r) => r.kind === 'blockContainer' && r.type === 'minecraft:hopper' && r.item === 'minecraft:diamond');
  assert.equal(priorDiamonds.length, 2, 'prior static review should list 2 hopper diamonds');
  const priorDiamondKeys = new Set(priorDiamonds.map((r) => JSON.stringify([r.folder, r.template.slice(0, -4), r.pos, r.slot])));
  const myDiamondKeys = new Set(diamondTraces.map((d) => JSON.stringify([d.folder, d.template.slice(0, -4), d.pos, d.slot])));
  assert.deepEqual([...myDiamondKeys].sort(), [...priorDiamondKeys].sort(), 'diamond hopper cross-check drift');

  // 5) 已知高价值项 = 2 颗钻石；超出即为漏项。
  const knownKeys = new Set(prior.rewards.map((r) => JSON.stringify([r.folder, r.template.slice(0, -4), r.pos, r.item])));
  const newHighValueLeaks = highValueItems
    .filter((h) => !knownKeys.has(JSON.stringify([h.folder, h.template.slice(0, -4), h.pos, h.item])))
    .map((h) => ({ ...h, template: h.template.slice(0, -4) }));

  const result = {
    schema: 1,
    date: '2026-12-20',
    base: '976825e',
    sha256: PINS,
    candidates: candidates.length,
    focusTemplates: [...FOCUS_TEMPLATES],
    diamondTraces,
    ironBlockCluster: {
      folder: 'illager_windmill', template: 'illager_windmill_part_0', ironPos,
      hoppers: ironHoppers, allFaceInward, diamondConnectedToIron,
      conclusion: allFaceInward && !diamondConnectedToIron
        ? 'four hoppers face into the solid iron block; not connected to the preloaded diamond'
        : 'connection unexpectedly detected',
    },
    preloadedContainerCount: containers.length,
    preloadedContainers: containers,
    highValuePreloadedItems: highValueItems.map((h) => ({ ...h, template: h.template.slice(0, -4) })),
    newHighValueLeaks,
    notes: {
      settlementScope: 'bridge first-open settles only chest/barrel with LootTable; hopper contents are observed read-only and not settled.',
      mechanism: 'diamond hoppers are part of redstone mechanisms; keep items and mechanism untouched.',
      crossPieceOrRuntime: 'runtime redstone timing, player reach, breaking protection and dispenser behaviour are field-only (待实测).',
    },
  };
  // 结果 JSON 化：去除 undefined 字段，保证 --write 与只读比对一致。
  _cached = JSON.parse(JSON.stringify(result));
  return _cached;
}

function main({ write = false } = {}) {
  const result = compute();
  if (write) fs.writeFileSync(OUT, JSON.stringify(result, null, 2) + '\n');
  return result;
}

module.exports = {
  FILES, PINS, pinnedJar, loadCandidates, blockMap, traceHopperChain, adjacentRedstone,
  scanPreloadedContainers, isHighValue, classify, compute, main,
  CONTAINER_TYPES, SETTLED_BLOCKS, FACING_VEC, FOCUS_TEMPLATES,
};
if (require.main === module) {
  const args = process.argv.slice(2);
  assert(!args.length || (args.length === 1 && args[0] === '--write'), 'Usage: node audit.cjs [--write]');
  const result = main({ write: !!args.length });
  if (!args.length) {
    assert.deepEqual(result, JSON.parse(fs.readFileSync(OUT, 'utf8')), 'Hopper review drift');
    console.log('Verified B4 preloaded hopper / mechanism review');
  } else {
    console.log('Wrote results.json');
  }
  console.log('candidates', result.candidates, 'preloadedContainers', result.preloadedContainerCount,
    'diamondTraces', result.diamondTraces.length, 'newHighValueLeaks', result.newHighValueLeaks.length);
}
