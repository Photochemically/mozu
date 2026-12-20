'use strict';
// B4 · 高价值结构材料的替代方案与兼容性审查。
// 只读核对锁定原件（WDA 2.1.58、Minecraft 1.20.1 client、Forge 47.4.10 universal、
// Create 6.0.8、Immersive Engineering 10.2.0、Silent Gear 3.6.7），
// 逐类核查 100 个高价值材料方块位置，按颜色/纹理/用途/硬度/光照/完整方块/红石/可回收价值
// 提出分级替代矩阵，并验证替代方块不会成为新的越级资源。
// 不读存档、不启动游戏、不制作美术、不实施替换。
//
// 运行（仓库根目录）：
//   node work/l13/loot-material-substitution-review/audit.cjs            # 与 results.json 比对
//   node work/l13/loot-material-substitution-review/audit.cjs --write    # 重建 results.json
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const { archive, readNbt } = require('../audit-lib.cjs');

const OUT = path.join(__dirname, 'results.json');
const MODS = process.env.MOZU_MODS || 'C:/mods';

const pins = {
  wda: 'f8f1254dbe7ed7c1d5403f20361a36f0d0587c82b71313e3f427c7f1ce7c8a90',
  client: '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f',
  forge: 'bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1',
  create: '6fbb910c367dbce8e4fc7e5bf64b6edd4de980906ed00af8e47e4af843c0d9b0',
  ie: '061dd0e8e066dc39277736d5607a47a18fee4aff428de3363882f96e5c405aaa',
  silentgear: '0f438b1919544e6ba0b4e44ee4496d7dfab878f90c9ab02cca46507217e0dc5a',
};
const files = {
  wda: process.env.MOZU_WDA_JAR || path.join(MODS, 'DungeonsArise-1.20.x-2.1.58-release.jar'),
  client: process.env.MOZU_MC_JAR || path.join(__dirname, '../gradle-cache/caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'),
  forge: process.env.MOZU_FORGE_UNIVERSAL_JAR || path.join(__dirname, '../gradle-cache/caches/forge_gradle/maven_downloader/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-universal.jar'),
  create: process.env.MOZU_CREATE_JAR || path.join(MODS, 'create-1.20.1-6.0.8.jar'),
  ie: process.env.MOZU_IE_JAR || path.join(MODS, 'ImmersiveEngineering-1.20.1-10.2.0-183.jar'),
  silentgear: process.env.MOZU_SILENTGEAR_JAR || path.join(MODS, 'silent-gear-1.20.1-3.6.7.jar'),
};

function pinnedJar(key) {
  assert.ok(fs.existsSync(files[key]), 'Missing ' + key + ' fixture');
  const jar = archive(files[key]);
  assert.equal(jar.sha256, pins[key], key + ' fixture drift');
  return jar;
}

const policy = require('../loot-budget/policy.json');
const values = require('../loot-valuation/values.json').items;

// 合并审计（loot-static-sources-review）已发现的候选 100 个位置。逐类核对。
const MATERIAL_BLOCKS = {
  'minecraft:netherite_block': 'apex',
  'minecraft:ancient_debris': 'apex',
  'minecraft:diamond_block': 'bulk',
  'minecraft:emerald_block': 'bulk',
  'minecraft:gold_block': 'bulk',
  'minecraft:iron_block': 'bulk',
  'minecraft:diamond_ore': 'bulk', 'minecraft:deepslate_diamond_ore': 'bulk',
  'minecraft:raw_iron_block': 'bulk', 'minecraft:raw_gold_block': 'bulk',
  'minecraft:gilded_blackstone': 'bulk',
};

// 材料方块目录：颜色/纹理/用途/硬度/工具等级/光照/完整方块/红石导电/可回收价值/替代候选。
// 硬度与工具等级为原版常数；红石导电指该方块可作为红石信号导体。
const CATALOG = {
  'minecraft:netherite_block': {
    group: 'apex', color: 'dark charcoal', texture: 'dark metal block', use: 'treasure / vault decoration',
    hardness: 50, tool: 'diamond', light: 0, fullBlock: true, redstone: true,
    recoverable: 'netherite_block → 9 netherite ingots',
    substitutes: ['minecraft:polished_blackstone', 'minecraft:blackstone', 'minecraft:black_concrete', 'minecraft:polished_deepslate'],
  },
  'minecraft:ancient_debris': {
    group: 'apex', color: 'brown-gray', texture: 'rough ancient plating', use: 'decorative plating / ruin accent',
    hardness: 30, tool: 'diamond', light: 0, fullBlock: true, redstone: false,
    recoverable: 'ancient_debris → netherite_scrap → netherite_ingot',
    substitutes: ['minecraft:terracotta', 'minecraft:brown_concrete', 'minecraft:smooth_basalt', 'minecraft:tuff'],
  },
  'minecraft:diamond_block': {
    group: 'bulk', color: 'cyan / light blue', texture: 'crystalline block', use: 'treasure vault',
    hardness: 5, tool: 'iron', light: 0, fullBlock: true, redstone: false,
    recoverable: 'diamond_block → 9 diamonds',
    substitutes: ['minecraft:cyan_concrete', 'minecraft:light_blue_concrete', 'minecraft:prismarine'],
  },
  'minecraft:deepslate_diamond_ore': {
    group: 'bulk', color: 'dark gray + cyan flecks', texture: 'deepslate ore', use: 'mine wall decoration',
    hardness: 4.5, tool: 'iron', light: 0, fullBlock: true, redstone: false,
    recoverable: 'diamond (fortune; silk touch → ore block)',
    substitutes: ['minecraft:deepslate', 'minecraft:cobbled_deepslate', 'minecraft:polished_deepslate'],
  },
  'minecraft:diamond_ore': {
    group: 'bulk', color: 'gray + cyan flecks', texture: 'stone ore', use: 'mine wall decoration',
    hardness: 3, tool: 'iron', light: 0, fullBlock: true, redstone: false,
    recoverable: 'diamond (fortune; silk touch → ore block)',
    substitutes: ['minecraft:stone', 'minecraft:cobblestone', 'minecraft:polished_andesite'],
  },
  'minecraft:gold_block': {
    group: 'bulk', color: 'yellow', texture: 'metallic gold block', use: 'treasure / decoration',
    hardness: 3, tool: 'iron', light: 0, fullBlock: true, redstone: true,
    recoverable: 'gold_block → 9 gold ingots',
    substitutes: ['minecraft:yellow_concrete', 'minecraft:yellow_terracotta', 'minecraft:honeycomb_block'],
  },
  'minecraft:emerald_block': {
    group: 'bulk', color: 'green', texture: 'crystalline green block', use: 'treasure / decoration',
    hardness: 5, tool: 'iron', light: 0, fullBlock: true, redstone: false,
    recoverable: 'emerald_block → 9 emeralds',
    substitutes: ['minecraft:green_concrete', 'minecraft:lime_concrete', 'minecraft:green_terracotta'],
  },
  'minecraft:iron_block': {
    group: 'bulk', color: 'light gray', texture: 'metallic iron block', use: 'structural / decoration',
    hardness: 5, tool: 'stone', light: 0, fullBlock: true, redstone: true,
    recoverable: 'iron_block → 9 iron ingots',
    substitutes: ['minecraft:smooth_stone', 'minecraft:light_gray_concrete', 'minecraft:polished_andesite'],
  },
  'minecraft:raw_gold_block': {
    group: 'bulk', color: 'yellow-orange', texture: 'raw gold ore block', use: 'ore pile / decoration',
    hardness: 5, tool: 'iron', light: 0, fullBlock: true, redstone: false,
    recoverable: 'raw_gold_block → 9 raw gold → smelt to gold',
    substitutes: ['minecraft:orange_concrete', 'minecraft:yellow_concrete', 'minecraft:yellow_terracotta'],
  },
  'minecraft:raw_iron_block': {
    group: 'bulk', color: 'light brown-gray', texture: 'raw iron ore block', use: 'ore pile / decoration',
    hardness: 5, tool: 'stone', light: 0, fullBlock: true, redstone: false,
    recoverable: 'raw_iron_block → 9 raw iron → smelt to iron',
    substitutes: ['minecraft:light_gray_concrete', 'minecraft:smooth_stone', 'minecraft:polished_andesite'],
  },
  'minecraft:gilded_blackstone': {
    group: 'bulk', color: 'black + gold flecks', texture: 'gilded stone', use: 'decoration (bastion)',
    hardness: 1.5, tool: 'wood', light: 0, fullBlock: true, redstone: false,
    recoverable: 'gilded_blackstone → gold (convertible source)',
    substitutes: ['minecraft:blackstone', 'minecraft:polished_blackstone'],
  },
};

// 分级替代矩阵：与 B4 预算一致——apex 零直出、钻石对齐 late 成长组、bulk 不设上限。
// keep[tierIndex] 为该类方块在 I..V 级建议保留比例。
const TIER_CEILING = {
  apex: [0, 0, 0.01, 0.05, 0.12],
  growth: [0, 0, 0.20, 0.35, 0.55],
};
function keepFraction(group, tier) {
  const t = tier - 1;
  if (group === 'apex') return TIER_CEILING.apex[t];
  if (group === 'bulk') {
    // 钻石类按 late 成长组对齐；其余 bulk 材料（金/绿宝石/铁/粗矿）不设上限。
    return 1;
  }
  return TIER_CEILING.growth[t];
}
// 钻石块/矿石单独按 late 成长组对齐（不是无限 bulk）。
const DIAMOND_BLOCKS = new Set(['minecraft:diamond_block', 'minecraft:diamond_ore', 'minecraft:deepslate_diamond_ore']);
function keepFractionFor(blockId, tier) {
  if (DIAMOND_BLOCKS.has(blockId)) return TIER_CEILING.growth[tier - 1];
  return keepFraction(CATALOG[blockId].group, tier);
}

// 越级目标集合：替代方块若能在配方中产出这些（无高价值共同输入），即成为新的越级资源。
// 基础金属（金/铁/铜/锌/绿宝石）不计入越级，另作次要提示。
const MATERIAL_BYPASS_TARGETS = new Set([
  'silentgear:crimson_steel_ingot', 'silentgear:crimson_steel_dust', 'silentgear:crimson_iron_ingot',
  'minecraft:netherite_ingot', 'minecraft:netherite_scrap', 'minecraft:ancient_debris',
  'minecraft:netherite_block', 'minecraft:netherite_upgrade_smithing_template',
  'minecraft:diamond', 'minecraft:diamond_block', 'create:electron_tube',
  'immersiveengineering:component_steel', 'create:sturdy_sheet', 'immersiveengineering:component_iron',
  'create:brass_ingot', 'immersiveengineering:ingot_steel', 'immersiveengineering:plate_steel',
]);
const TIER_SKIP = new Set([
  ...policy.apex, ...policy.growth, ...policy.artifact, ...policy.gear, ...MATERIAL_BYPASS_TARGETS,
]);
const BASIC_METALS = new Set([
  'minecraft:gold_ingot', 'minecraft:gold_nugget', 'minecraft:iron_ingot', 'minecraft:iron_nugget',
  'minecraft:copper_ingot', 'minecraft:copper_nugget', 'minecraft:zinc_ingot', 'minecraft:zinc_nugget',
  'minecraft:emerald', 'minecraft:raw_gold', 'minecraft:raw_iron', 'minecraft:raw_copper',
  'create:copper_nugget', 'create:zinc_nugget', 'minecraft:gold_block', 'minecraft:iron_block',
  'minecraft:emerald_block', 'minecraft:raw_gold_block', 'minecraft:raw_iron_block',
]);

const ID_RE = /^[a-z0-9_.-]+:[a-z0-9_/.-]+$/;
function isItemId(s) { return typeof s === 'string' && ID_RE.test(s); }

// 配方输入/输出提取（通用，覆盖原版与模组常见结构）。
function ingredientIds(x, out) {
  if (!x) return;
  if (typeof x === 'string') { if (isItemId(x)) out.add(x); return; }
  if (Array.isArray(x)) { for (const e of x) ingredientIds(e, out); return; }
  if (typeof x === 'object') {
    if (isItemId(x.item)) out.add(x.item);
    if (x.base_ingredient) ingredientIds(x.base_ingredient, out);
    if (x.ingredient) ingredientIds(x.ingredient, out);
    if (x.input) ingredientIds(x.input, out);
  }
}
function resultIds(x, out) {
  if (!x) return;
  if (typeof x === 'string') { if (isItemId(x)) out.add(x); return; }
  if (Array.isArray(x)) { for (const e of x) resultIds(e, out); return; }
  if (typeof x === 'object') {
    if (isItemId(x.item)) out.add(x.item);
    else if (isItemId(x.name)) out.add(x.name);
    else if (isItemId(x.id)) out.add(x.id);
    else if (x.output) resultIds(x.output, out);
  }
}
function recipeIO(json) {
  const inputs = new Set(), outputs = new Set();
  if (json.key && typeof json.key === 'object') for (const v of Object.values(json.key)) ingredientIds(v, inputs);
  for (const k of ['ingredient', 'ingredients', 'input', 'input0', 'input1', 'additives', 'base_ingredient'])
    ingredientIds(json[k], inputs);
  resultIds(json.result, outputs);
  resultIds(json.results, outputs);
  if (json.output) resultIds(json.output, outputs);
  return { inputs, outputs };
}

// 载入 vanilla + forge + 三个模组的配方，建立“输入 → 越级/基础金属输出”反查。
// 同一 ID 由后来源覆盖（forge 覆盖 vanilla，模组覆盖前者）。
function loadRecipes() {
  const jars = [
    ['client', 'minecraft'], ['forge', 'minecraft'], ['forge', 'forge'],
    ['create', 'create'], ['ie', 'immersiveengineering'], ['silentgear', 'silentgear'],
  ];
  const byId = new Map();
  for (const [key, ns] of jars) {
    const jar = pinnedJar(key);
    for (const name of jar.names) {
      const m = name.match(new RegExp('^data/' + ns + '/recipes/(.+)\\.json$'));
      if (!m) continue;
      const id = ns + ':' + m[1];
      byId.set(id, { id, source: key, json: JSON.parse(jar.read(name)) });
    }
  }
  return [...byId.values()];
}
function reverseIndex(recipes) {
  const byInput = new Map();
  for (const r of recipes) {
    const { inputs, outputs } = recipeIO(r.json);
    const high = [...outputs].filter((o) => TIER_SKIP.has(o) || BASIC_METALS.has(o));
    if (!high.length) continue;
    for (const input of inputs) {
      if (!byInput.has(input)) byInput.set(input, new Set());
      for (const h of high) byInput.get(input).add(h);
    }
  }
  return byInput;
}

// 提取掉落表中的全部可能掉落物品（含 alternatives/group/dynamic）。
function lootDrops(table) {
  const out = new Set();
  const walk = (e) => {
    if (!e) return;
    if (e.type === 'minecraft:item' && isItemId(e.name)) out.add(e.name);
    if (e.type === 'minecraft:alternatives' || e.type === 'minecraft:group')
      for (const c of e.children || []) walk(c);
    if (e.type === 'minecraft:dynamic' && isItemId(e.name)) out.add(e.name);
  };
  for (const pool of table.pools || []) for (const e of pool.entries || []) walk(e);
  return out;
}
// 替代方块校验：已注册（有掉落表）、掉落均为低价值、非越级、无可加工到越级路径。
function verifySubstitute(client, byInput, substitute) {
  const [ns, name] = substitute.split(':');
  const p = 'data/' + ns + '/loot_tables/blocks/' + name + '.json';
  const registered = client.names.includes(p);
  let drops = null, dropSafe = false;
  if (registered) {
    const t = JSON.parse(client.read(p));
    drops = [...lootDrops(t)];
    dropSafe = drops.length > 0 && drops.every((d) => !TIER_SKIP.has(d) && !BASIC_METALS.has(d));
  }
  const cls = classify(substitute);
  const outs = [...(byInput.get(substitute) || [])];
  const processableToTierSkip = outs.filter((o) => TIER_SKIP.has(o));
  const processableToBasic = outs.filter((o) => BASIC_METALS.has(o));
  return {
    registered, dropSafe, drops,
    class: cls,
    isTierSkip: TIER_SKIP.has(substitute),
    processableToTierSkip,
    processableToBasic,
    safe: registered && dropSafe && !TIER_SKIP.has(substitute) && processableToTierSkip.length === 0
      && cls !== 'apex' && cls !== 'growth' && cls !== 'artifact' && cls !== 'gear' && cls !== 'restricted' && cls !== 'late',
  };
}
function classify(id) {
  if (!id || !ID_RE.test(id)) return 'invalid';
  if (policy.apex.includes(id)) return 'apex';
  if (policy.growth.includes(id)) return 'growth';
  if (policy.artifact.includes(id)) return 'artifact';
  if (policy.gear.includes(id)) return 'gear';
  if (policy.bulk.includes(id)) return 'bulk';
  if (Object.hasOwn(policy.convertibleSources, id)) return 'convertible';
  const v = values[id];
  if (v) return v.restricted ? 'restricted' : v.tier === 'late' ? 'late' : v.tier;
  return 'unknown';
}

// 重新扫描候选建筑的材料方块，并与合并审计的 100 个位置交叉核对。
function scanBlocks(wda, candidateFolders) {
  const rows = [];
  const names = wda.names.filter((n) => /^data\/dungeons_arise\/structures\/[^/]+\/.+\.nbt$/.test(n));
  for (const name of names) {
    const folder = name.split('/')[3];
    if (!candidateFolders.has(folder)) continue;
    const template = name.split('/').slice(4).join('/');
    const raw = readNbt(wda.read(name));
    for (const b of raw.blocks || []) {
      const state = raw.palette[b.state];
      if (!state) continue;
      if (Object.hasOwn(MATERIAL_BLOCKS, state.Name)) {
        rows.push({ folder, template, block: state.Name, group: MATERIAL_BLOCKS[state.Name], pos: b.pos });
      }
    }
  }
  return rows;
}

// 六处高价值预装物资分类（展示/装饰/机关/实际奖励）。
function classifyPreloaded() {
  return [
    { source: 'mechanical_nest_crossing_10', item: 'minecraft:ancient_debris', kind: 'itemFrame',
      role: 'display', obtainable: true, class: 'apex',
      note: '展示框挂远古残骸；可见，敲框即得。建议低等级替换框内物品，保留展示框本体。' },
    { source: 'mechanical_nest_crossing_7', item: 'minecraft:netherite_hoe', kind: 'itemFrame',
      role: 'display', obtainable: true, class: 'apex',
      note: '隐形展示框（invisible:true）挂下界合金锄，作悬浮陈列。敲框即得。建议替换框内物品。' },
    { source: 'bathhouse_middle_3', item: 'minecraft:enchanted_golden_apple', kind: 'itemFrame',
      role: 'display', obtainable: true, class: 'artifact',
      note: '浴场食物陈列中的附魔金苹果（artifact）。敲框即得。建议替换为普通金苹果或保留展示。' },
    { source: 'bathhouse_middle_3', item: 'minecraft:diamond_helmet', kind: 'armorStand',
      role: 'display', obtainable: true, class: 'gear',
      note: '盔甲架陈列钻石头盔（DisabledSlots=0）。拆架即得。建议低等级替换头盔。' },
    { source: 'illager_windmill_part_0', item: 'minecraft:diamond', kind: 'hopper',
      role: 'mechanism', obtainable: 'unknown', class: 'bulk',
      note: '风车漏斗内 1 钻石，物品流向与机关用途未确认。不清空漏斗、不改机关，待实机核实用途后再定。' },
    { source: 'small_blimp_part_0', item: 'minecraft:diamond', kind: 'hopper',
      role: 'mechanism', obtainable: 'unknown', class: 'bulk',
      note: '飞艇漏斗内 1 钻石，物品流向与机关用途未确认。不清空漏斗、不改机关，待实机核实用途后再定。' },
  ];
}

let _cached = null;
function compute() {
  if (_cached) return _cached;
  const wda = pinnedJar('wda');
  const client = pinnedJar('client');
  pinnedJar('forge'); pinnedJar('create'); pinnedJar('ie'); pinnedJar('silentgear');

  const candidates = [];
  const DUNGEONS = path.join(__dirname, '../bridge/src/main/resources/data/expedition_bridge/expedition_dungeons');
  for (const file of fs.readdirSync(DUNGEONS)) {
    if (!file.endsWith('.json')) continue;
    const spec = JSON.parse(fs.readFileSync(path.join(DUNGEONS, file), 'utf8'));
    if (spec.provider === 'wda' && spec.target) candidates.push(spec.target.replace(/^dungeons_arise:/, ''));
  }
  candidates.sort();
  assert.equal(candidates.length, 29, 'unexpected WDA candidate count');
  const candidateFolders = new Set(candidates);

  const positions = scanBlocks(wda, candidateFolders);
  assert.equal(positions.length, 100, 'candidate material block positions drifted; expected 100');

  // 与合并审计结果交叉核对（逐块一致）。
  const merged = JSON.parse(fs.readFileSync(path.join(__dirname, '../loot-static-sources-review/results.json'), 'utf8'));
  assert.equal(merged.recoverableBlocks.length, 100, 'merged recoverableBlocks count drifted');
  const mine = new Map(positions.map((p) => [JSON.stringify([p.folder, p.template, p.block, p.pos]), p]));
  const theirs = new Map(merged.recoverableBlocks.map((p) => [JSON.stringify([p.folder, p.template, p.block, p.pos]), p]));
  assert.equal(mine.size, 100);
  for (const k of mine.keys()) assert(theirs.has(k), 'missing merged position ' + k);

  const byBlock = new Map(), byBuilding = new Map();
  for (const p of positions) {
    byBlock.set(p.block, (byBlock.get(p.block) || 0) + 1);
    byBuilding.set(p.folder, (byBuilding.get(p.folder) || 0) + 1);
  }

  const recipes = loadRecipes();
  const byInput = reverseIndex(recipes);

  const catalog = {};
  for (const [block, meta] of Object.entries(CATALOG)) {
    const substitutes = meta.substitutes.map((s) => verifySubstitute(client, byInput, s));
    catalog[block] = {
      ...meta,
      positions: byBlock.get(block) || 0,
      substitutes,
      keep: [1, 2, 3, 4, 5].map((t) => keepFractionFor(block, t)),
      primarySubstitute: meta.substitutes[0],
    };
    for (const s of substitutes) {
      assert(s.safe, 'unsafe substitute ' + s + ' for ' + block + ': ' + JSON.stringify(s));
    }
  }

  const keepRatios = {};
  for (let t = 1; t <= 5; t++) {
    let kept = 0;
    for (const p of positions) kept += keepFractionFor(p.block, t);
    keepRatios['tier' + t] = Math.round((kept / positions.length) * 10000) / 10000;
  }

  const result = {
    schema: 1,
    date: '2026-12-20',
    base: 'f401b5c',
    sha256: pins,
    candidates,
    positionsByBlock: Object.fromEntries([...byBlock].sort()),
    positionsByBuilding: Object.fromEntries([...byBuilding].sort()),
    catalog,
    keepRatios,
    substitutionMatrix: Object.fromEntries(Object.entries(CATALOG).map(([block, meta]) => [
      block, {
        substitute: meta.substitutes[0],
        keep: [1, 2, 3, 4, 5].map((t) => keepFractionFor(block, t)),
      },
    ])),
    recipeSources: [...new Set(recipes.map((r) => r.source))],
    recipeCount: recipes.length,
    highValueSetSize: TIER_SKIP.size,
    preloaded: classifyPreloaded(),
    notes: {
      diamondAlignedToGrowth: true,
      bulkUnlimited: true,
      rule: '保留所有地图五级均可出现；保留玩家建造与挖掘；不整栋禁止破坏。',
    },
  };
  _cached = result;
  return result;
}

function main({ write = false } = {}) {
  const result = compute();
  if (write) fs.writeFileSync(OUT, JSON.stringify(result, null, 2) + '\n');
  return result;
}

module.exports = {
  files, pins, pinnedJar, CATALOG, MATERIAL_BLOCKS, TIER_SKIP, BASIC_METALS, TIER_CEILING,
  keepFraction, keepFractionFor, classify, recipeIO, lootDrops, loadRecipes, reverseIndex,
  verifySubstitute, scanBlocks, classifyPreloaded, compute, main,
};
if (require.main === module) {
  const args = process.argv.slice(2);
  assert(!args.length || (args.length === 1 && args[0] === '--write'), 'Usage: node audit.cjs [--write]');
  const result = main({ write: !!args.length });
  if (!args.length) {
    assert.deepEqual(result, JSON.parse(fs.readFileSync(OUT, 'utf8')), 'Substitution audit drift');
    console.log('Verified B4 material substitution plan');
  } else {
    console.log('Wrote results.json');
  }
  console.log('positions', result.positionsByBlock && Object.values(result.positionsByBlock).reduce((a, b) => a + b, 0),
    'blocks', Object.keys(result.catalog).length, 'recipes', result.recipeCount,
    'keepRatio I..V', Object.values(result.keepRatios).join('/'));
}
