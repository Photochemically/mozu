'use strict';
// B4 静态来源审查：WDA 预装物资与实体容器。
// 只读锁定 WDA 2.1.58 模板与桥接源码/原版字节码，核查哪些来源不经过
// LootTable.fill（m_287188_）结算，从而绕过 B4 首开/整栋账本。
// 不读存档、不启动游戏、不执行模组代码、不写游戏文件。
//
// 运行（仓库根目录）：
//   node work/l13/loot-static-sources-review/audit.cjs            # 与 results.json 逐字段比对
//   node work/l13/loot-static-sources-review/audit.cjs --write    # 重建本目录 results.json
// 原件路径可用 MOZU_WDA_JAR、MOZU_MC_SRG_JAR 覆盖，模组目录用 MOZU_MODS。
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const { execFileSync } = require('node:child_process');
const { archive, readNbt } = require('../audit-lib.cjs');
const { ordered } = require('../pumpkin-review/verify-pumpkin-paths.cjs');
const { inspect } = require('../pumpkin-review/audit-pumpkin-review.cjs');

const OUT = path.join(__dirname, 'results.json');
const BRIDGE = path.join(__dirname, '../bridge/src/main/java/dev/expedition/bridge');
const CONTENT = path.join(BRIDGE, 'content/wda');
const DUNGEONS = path.join(__dirname, '../bridge/src/main/resources/data/expedition_bridge/expedition_dungeons');

const pins = {
  wda: 'f8f1254dbe7ed7c1d5403f20361a36f0d0587c82b71313e3f427c7f1ce7c8a90',
  vanilla: 'fc29f5048dbe3ca6e4c7440a62329e83eedd8c53abf2eb1a4b4090249f1b90de',
};
const files = {
  wda: process.env.MOZU_WDA_JAR
    || path.join(process.env.MOZU_MODS || 'C:/mods', 'DungeonsArise-1.20.x-2.1.58-release.jar'),
  vanilla: process.env.MOZU_MC_SRG_JAR
    || path.join(__dirname, '../gradle-cache/caches/forge_gradle/mcp_repo/net/minecraft/joined/1.20.1-20230612.114412/joined-1.20.1-20230612.114412-srg.jar'),
};

// 只读打开并校验锁定原件。
function pinnedJar(key) {
  assert.ok(fs.existsSync(files[key]), 'Missing ' + key + ' fixture');
  const jar = archive(files[key]);
  assert.equal(jar.sha256, pins[key], key + ' fixture drift');
  return jar;
}

const policy = require('../loot-budget/policy.json');
const values = require('../loot-valuation/values.json').items;

// 结算仅覆盖“被索引的箱/桶 + 带 LootTable”。这里记录哪些容器类型会被桥接追踪。
const SETTLED_BLOCKS = new Set(['minecraft:chest', 'minecraft:barrel', 'minecraft:trapped_chest']);
// 其它方块容器：可预装物品，但桥接 setBlock 只追踪箱/桶，且 afterFill 也只认箱/桶。
const UNSETTLED_CONTAINER_BLOCKS = new Set([
  'minecraft:dispenser', 'minecraft:dropper', 'minecraft:hopper', 'minecraft:shulker_box',
  'minecraft:brewing_stand', 'minecraft:furnace', 'minecraft:blast_furnace', 'minecraft:smoker',
  'minecraft:campfire', 'minecraft:soul_campfire',
]);
const ENTITY_CONTAINERS = new Set(['minecraft:chest_minecart', 'minecraft:hopper_minecart', 'minecraft:furnace_minecart']);
const FRAME_ENTITIES = new Set(['minecraft:item_frame', 'minecraft:glow_item_frame']);
// 可回收的高价值材料方块（作为结构方块直接放置，玩家挖掘可得，不经任何箱表）。
const MATERIAL_BLOCKS = {
  'minecraft:netherite_block': 'apex',
  'minecraft:ancient_debris': 'apex',
  'minecraft:diamond_block': 'bulk',
  'minecraft:emerald_block': 'bulk',
  'minecraft:gold_block': 'bulk',
  'minecraft:iron_block': 'bulk',
};
// 嵌套容器 / 实体乘客：单独标注，不把内层内容再当作一份可直接取得的外层奖励。
const CONTAINER_ITEMS = new Set([
  'minecraft:shulker_box', 'minecraft:chest', 'minecraft:trapped_chest', 'minecraft:barrel',
  'minecraft:dispenser', 'minecraft:dropper', 'minecraft:hopper', 'minecraft:chest_minecart',
  'minecraft:hopper_minecart',
]);
const ID_RE = /^[a-z0-9_.-]+:[a-z0-9_./-]+$/;

// 成长组分类：优先 policy 的 apex/growth/artifact/gear/bulk 与可加工来源，
// 再落到 values.json 的 tier；未知/装饰/无效 ID 不折算成可拿奖励。
const classSet = new Map();
for (const id of policy.apex) classSet.set(id, 'apex');
for (const id of policy.growth) classSet.set(id, 'growth');
for (const id of policy.artifact) classSet.set(id, 'artifact');
for (const id of policy.gear) classSet.set(id, 'gear');
for (const id of policy.bulk) classSet.set(id, 'bulk');
for (const [source, result] of Object.entries(policy.convertibleSources)) classSet.set(source, classSet.get(result) || 'bulk');
function classifyReward(id) {
  if (!id || !ID_RE.test(id)) return 'invalid';
  if (classSet.has(id)) return classSet.get(id);
  const v = values[id];
  if (v) {
    if (v.restricted) return 'restricted';
    if (v.tier === 'late') return 'late';
    if (v.tier === 'mid') return 'mid';
    if (v.tier === 'early') return 'early';
    if (v.tier === 'cosmetic') return 'cosmetic';
  }
  return 'unknown';
}
// 是否算作“可拿奖励”（越级风险或成长材料），而不是装饰/陷阱/低值。
const REWARD_CLASSES = new Set(['apex', 'growth', 'artifact', 'gear', 'restricted', 'late']);
const DIAMOND_ITEMS = new Set(['minecraft:diamond', 'minecraft:diamond_block']);
function isRewardClass(cls) { return REWARD_CLASSES.has(cls); }
// 任务要点：成长组、可加工来源、下界合金（apex）、钻石、特殊遗物（artifact）。
function isReward(item, cls) {
  return isRewardClass(cls)
    || (cls === 'bulk' && DIAMOND_ITEMS.has(item))
    || Object.hasOwn(policy.convertibleSources, item);
}
// 净含量：忽略空气与零/负数量。
function countOf(item) {
  if (!item || typeof item !== 'object' || !item.id || item.id === 'minecraft:air') return 0;
  const c = item.Count;
  return (c === undefined ? 1 : c) > 0 ? (c === undefined ? 1 : c) : 0;
}

// 桥接源码核查：结算只覆盖箱/桶 + LootTable。用真实代码断言，不靠文档转述。
function readSrc(file) { return fs.readFileSync(path.join(CONTENT, file), 'utf8'); }
function stripped(file) {
  return readSrc(file).replace(/\/\*[\s\S]*?\*\/|\/\/[^\n]*/g, '').replace(/\s+/g, '');
}
function verifyBridge() {
  const region = stripped('IslandPlacementRegion.java');
  assert(region.includes('state.is(net.minecraft.world.level.block.Blocks.CHEST)')
    && region.includes('state.is(net.minecraft.world.level.block.Blocks.BARREL)'), 'setBlock tracking scope');
  assert(region.includes('supplies.placed(pos)') && region.includes('lootRepair.placed(pos)'), 'placed hook');
  const tech = stripped('TechSupplyPilot.java');
  assert(tech.includes('saved.getString("LootTable")'), 'index reads LootTable string');
  assert(tech.includes('if(!state.is(Blocks.CHEST)&&!state.is(Blocks.BARREL))returnnull;'), 'container() limits to chest/barrel');
  assert(tech.includes('if(!box.getBlockState().is(Blocks.CHEST)&&!box.getBlockState().is(Blocks.BARREL))return;'), 'afterFill limits to chest/barrel');
  assert(tech.includes('if(saved.contains("LootTable")||!TechClaim.marked('), 'afterFill rejects still-loottable or unmarked');
  const gem = stripped('GemFill.java');
  assert(gem.includes('instanceofRandomizableContainerBlockEntity'), 'GemFill.before requires container block entity');
  assert(gem.includes('||!(box.getBlockState().is(Blocks.CHEST)||box.getBlockState().is(Blocks.BARREL)))return;'), 'GemFill.before excludes non-chest/barrel');
  assert(gem.includes('if(saved.contains("LootTable")||!source.hasUUID("Portal"))return;'), 'GemFill.before requires LootTable + Portal marker');
  const repair = stripped('WdaLootRepair.java');
  assert(repair.includes('saved.contains("Items")'), 'loot repair skips preloaded-Items sites');
  return {
    placedTracking: 'IslandPlacementRegion.setBlock tracks only Blocks.CHEST / Blocks.BARREL',
    indexing: 'TechSupplyPilot.observe/index reads LootTable string from chest/barrel RandomizableContainerBlockEntity',
    containerFilter: 'TechSupplyPilot.container() and afterFill() limit to chest/barrel',
    gemBefore: 'GemFill.before: RandomizableContainerBlockEntity + chest/barrel + dungeons_arise shiraz_palace|bandit_towers + has LootTable + Portal marker',
    lootRepair: 'WdaLootRepair.apply skips sites whose saved tag contains Items',
  };
}

// 原版字节码：无 LootTable 的容器永远不会填充（tryLoadLootTable 只在存在
// "LootTable" 标签时赋值 f_59605_；unpackLootTable 首条 ifnull 直接返回）。
const MC = 'net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity';
function verifyVanilla() {
  pinnedJar('vanilla');
  const api = inspect(files.vanilla, [MC]);
  const load = api.code(MC, 'm_59631_');
  ordered(load, /ldc.*LootTable/, /bipush\s+8/, /m_128425_/, /ifeq/);
  assert(load.some(l => /putfield.*f_59605_/.test(l)), 'tryLoadLootTable sets f_59605_');
  const unpack = api.code(MC, 'm_59640_');
  ordered(unpack, /getfield.*f_59605_/, /ifnull/, 'LootTable.m_287188_');
  return {
    tryLoadLootTable: 'm_59631_: only sets f_59605_ when "LootTable" tag present',
    unpackLootTable: 'm_59640_: getfield f_59605_ -> ifnull (return) before LootTable.m_287188_',
    conclusion: 'a container with preloaded Items and no LootTable has f_59605_ == null, so LootTable.fill never runs and the B4 fill hooks never fire',
  };
}

// 候选建筑（provider=wda），以桥接 expedition_dungeons 目录为准。
function loadCandidates() {
  const list = [];
  for (const file of fs.readdirSync(DUNGEONS)) {
    if (!file.endsWith('.json')) continue;
    const spec = JSON.parse(fs.readFileSync(path.join(DUNGEONS, file), 'utf8'));
    if (spec.provider !== 'wda' || !spec.target) continue;
    const folder = spec.target.replace(/^dungeons_arise:/, '');
    list.push({ id: spec.target, folder, tiers: spec.tiers, weight: spec.weight });
  }
  list.sort((a, b) => (a.folder < b.folder ? -1 : 1));
  assert.equal(list.length, 29, 'unexpected WDA candidate count');
  return list;
}

// 一个模板的扫描结果。kind: blockContainer / entityContainer / itemFrame / itemEntity / armorStand / materialBlock。
function scanTemplate(raw, folder, template) {
  const rows = [];
  const push = (kind, type, item, count, pos, extra) => rows.push({
    folder, template, kind, type, item, count, pos, ...(extra || {}),
  });
  const itemsOf = (list) => (list || []).filter((x) => x && x.id && x.id !== 'minecraft:air' && (x.Count === undefined || x.Count > 0));
  for (const b of raw.blocks || []) {
    const state = raw.palette[b.state];
    if (!state) continue;
    const name = state.Name;
    const nbt = b.nbt;
    if (SETTLED_BLOCKS.has(name) || UNSETTLED_CONTAINER_BLOCKS.has(name)) {
      for (const it of itemsOf(nbt && nbt.Items)) {
        push('blockContainer', name, it.id, it.Count === undefined ? 1 : it.Count, b.pos,
          { settled: SETTLED_BLOCKS.has(name), hasLootTable: !!(nbt && nbt.LootTable) });
      }
      // 战利品表与预装物品并存（两份来源不得重复计价）。
      if (nbt && nbt.LootTable && itemsOf(nbt.Items).length) {
        push('both', name, null, 0, b.pos, {});
      }
    } else if (MATERIAL_BLOCKS[name]) {
      push('materialBlock', name, name, 1, b.pos, { group: MATERIAL_BLOCKS[name] });
    }
    // 嵌套容器：容器物品内含另一容器的 Items。
    for (const it of itemsOf(nbt && nbt.Items)) {
      if (CONTAINER_ITEMS.has(it.id) && it.tag && it.tag.BlockEntityTag) {
        push('nestedContainer', name, it.id, 1, b.pos, {});
      }
    }
  }
  for (const e of raw.entities || []) {
    const id = e.nbt && e.nbt.id;
    if (FRAME_ENTITIES.has(id)) {
      const it = e.nbt.Item;
      if (it && it.id && it.id !== 'minecraft:air') {
        push('itemFrame', id, it.id, it.Count === undefined ? 1 : it.Count, e.pos, {});
      }
    } else if (id === 'minecraft:item') {
      const it = e.nbt.Item;
      if (it && it.id && it.id !== 'minecraft:air') {
        push('itemEntity', id, it.id, it.Count === undefined ? 1 : it.Count, e.pos, {});
      }
    } else if (id === 'minecraft:armor_stand') {
      for (const key of ['HandItems', 'ArmorItems']) {
        for (const it of itemsOf(e.nbt[key])) {
          push('armorStand', id, it.id, it.Count === undefined ? 1 : it.Count, e.pos, { slotGroup: key });
        }
      }
    } else if (ENTITY_CONTAINERS.has(id)) {
      for (const it of itemsOf(e.nbt.Items)) {
        push('entityContainer', id, it.id, it.Count === undefined ? 1 : it.Count, e.pos, { hasLootTable: !!e.nbt.LootTable });
      }
    }
    if (e.nbt && e.nbt.Passengers && e.nbt.Passengers.length) {
      push('passenger', id, null, e.nbt.Passengers.length, e.pos, {});
    }
  }
  return { folder, template, rows };
}

// 汇总一层（candidate / other）的计数。
function aggregate(rows) {
  const byKey = new Map();
  for (const r of rows) {
    const key = [r.kind, r.type, r.item].join('|');
    if (!byKey.has(key)) byKey.set(key, { kind: r.kind, type: r.type, item: r.item, containers: 0, count: 0 });
    const row = byKey.get(key);
    row.containers += r.kind === 'blockContainer' || r.kind === 'entityContainer' || r.kind === 'both' ? 1 : 0;
    row.count += r.count || 0;
  }
  return [...byKey.values()].sort((a, b) =>
    (a.kind < b.kind ? -1 : 1) || (a.type < b.type ? -1 : 1) || (a.item < b.item ? -1 : 1));
}

let _cached = null;
function compute() {
  if (_cached) return _cached;
  const wda = pinnedJar('wda');
  const candidates = loadCandidates();
  const candidateFolders = new Set(candidates.map((c) => c.folder));
  const structureNames = wda.names.filter((n) => /^data\/dungeons_arise\/structures\/[^/]+\/.+\.nbt$/.test(n));

  const templateTotals = { candidateTemplates: 0, otherTemplates: 0, blockContainers: 0, withLootTable: 0, withItems: 0, withBoth: 0 };
  const candidateRows = [];
  const otherRows = [];
  const otherFolders = new Set();
  const both = [];
  const nested = [];
  const passengers = [];

  for (const name of structureNames) {
    const folder = name.split('/')[3];
    const isCandidate = candidateFolders.has(folder);
    const template = name.split('/').pop();
    const raw = readNbt(wda.read(name));
    if (isCandidate) templateTotals.candidateTemplates++;
    else { templateTotals.otherTemplates++; otherFolders.add(folder); }
    // 全局容器/表统计（沿用整份模板，不限候选）。
    for (const b of raw.blocks || []) {
      const state = raw.palette[b.state];
      if (!state) continue;
      if (SETTLED_BLOCKS.has(state.Name) || UNSETTLED_CONTAINER_BLOCKS.has(state.Name)) {
        templateTotals.blockContainers++;
        const items = (b.nbt && b.nbt.Items || []).filter((x) => x && x.id && x.id !== 'minecraft:air' && (x.Count === undefined || x.Count > 0));
        if (items.length) templateTotals.withItems++;
        if (b.nbt && b.nbt.LootTable) {
          templateTotals.withLootTable++;
          if (items.length) templateTotals.withBoth++;
        }
      }
    }
    const scanned = scanTemplate(raw, folder, template);
    for (const r of scanned.rows) {
      if (r.kind === 'both') both.push({ folder, template, type: r.type, pos: r.pos });
      else if (r.kind === 'nestedContainer') nested.push({ folder, template, type: r.type, item: r.item, pos: r.pos });
      else if (r.kind === 'passenger') passengers.push({ folder, template, type: r.type, count: r.count, pos: r.pos });
      else (isCandidate ? candidateRows : otherRows).push(r);
    }
  }

  // 候选建筑的高价值可拿奖励（逐件，含位置，便于追溯）。
  const rewards = [];
  const recoverableBlocks = [];
  for (const r of candidateRows) {
    if (r.kind === 'materialBlock') {
      recoverableBlocks.push({ folder: r.folder, template: r.template, block: r.item, group: r.group, pos: r.pos });
      continue;
    }
    const cls = classifyReward(r.item);
    if (isReward(r.item, cls)) {
      rewards.push({ folder: r.folder, template: r.template, kind: r.kind, type: r.type, item: r.item, count: r.count, class: cls, pos: r.pos });
    }
  }
  rewards.sort((a, b) =>
    (REWARD_RANK[a.class] - REWARD_RANK[b.class]) || (a.folder < b.folder ? -1 : 1) || (a.item < b.item ? -1 : 1));
  recoverableBlocks.sort((a, b) =>
    (BLOCK_RANK[a.group] - BLOCK_RANK[b.group]) || (a.folder < b.folder ? -1 : 1));

  const findings = {
    candidate: { blockContainers: aggregate(candidateRows.filter((r) => r.kind === 'blockContainer')), entityContainers: aggregate(candidateRows.filter((r) => r.kind === 'entityContainer')), itemFrames: aggregate(candidateRows.filter((r) => r.kind === 'itemFrame')), itemEntities: aggregate(candidateRows.filter((r) => r.kind === 'itemEntity')), armorStands: aggregate(candidateRows.filter((r) => r.kind === 'armorStand')) },
    other: { blockContainers: aggregate(otherRows.filter((r) => r.kind === 'blockContainer')), entityContainers: aggregate(otherRows.filter((r) => r.kind === 'entityContainer')), itemFrames: aggregate(otherRows.filter((r) => r.kind === 'itemFrame')), itemEntities: aggregate(otherRows.filter((r) => r.kind === 'itemEntity')), armorStands: aggregate(otherRows.filter((r) => r.kind === 'armorStand')) },
  };

  const result = {
    schema: 1,
    date: '2026-12-20',
    base: 'a2949ba',
    sha256: pins,
    candidates: candidates.map((c) => ({ id: c.id, folder: c.folder, tiers: c.tiers, weight: c.weight })),
    otherFolders: [...otherFolders].sort(),
    templateTotals,
    settlement: { bridge: verifyBridge(), vanilla: verifyVanilla() },
    findings,
    rewards,
    recoverableBlocks,
    both,
    nested,
    passengers,
  };
  _cached = result;
  return result;
}

const REWARD_RANK = { apex: 0, growth: 1, artifact: 2, gear: 3, restricted: 4, late: 5 };
const BLOCK_RANK = { apex: 0, bulk: 1 };

function main({ write = false } = {}) {
  const result = compute();
  if (write) fs.writeFileSync(OUT, JSON.stringify(result, null, 2) + '\n');
  return result;
}

module.exports = {
  files, pins, pinnedJar, loadCandidates, scanTemplate, classifyReward, isRewardClass, isReward,
  countOf, aggregate, verifyBridge, verifyVanilla, compute, main,
  SETTLED_BLOCKS, UNSETTLED_CONTAINER_BLOCKS, ENTITY_CONTAINERS, FRAME_ENTITIES, MATERIAL_BLOCKS, CONTAINER_ITEMS,
};
if (require.main === module) {
  const args = process.argv.slice(2);
  assert(!args.length || (args.length === 1 && args[0] === '--write'), 'Usage: node audit.cjs [--write]');
  const result = main({ write: !!args.length });
  if (!args.length) {
    assert.deepEqual(result, JSON.parse(fs.readFileSync(OUT, 'utf8')), 'Static source audit drift');
    console.log('Verified B4 WDA preloaded-supply / entity-container sources');
  } else {
    console.log('Wrote results.json');
  }
  console.log('candidates', result.candidates.length, 'otherFolders', result.otherFolders.length,
    'templates', result.templateTotals.candidateTemplates + result.templateTotals.otherTemplates,
    'rewards', result.rewards.length, 'recoverableBlocks', result.recoverableBlocks.length);
}
