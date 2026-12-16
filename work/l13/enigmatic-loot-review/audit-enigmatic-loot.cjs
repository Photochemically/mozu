'use strict';
// Enigmatic Legacy 2.30.1 战利品来源只读审查。
// 只读锁定原件：Enigmatic Legacy JAR、When Dungeons Arise JAR、DimDoors JAR、原版 client、Forge SRG
// 与本仓库地牢目录。不执行模组代码、不写游戏文件、不加载 Forge。javap 只读字节码，
// 缺原件或指令对不上即报错，不得视为通过。
//
// 运行（在仓库根目录）：
//   node work/l13/enigmatic-loot-review/audit-enigmatic-loot.cjs            # 与已提交证据逐字段比对
//   node work/l13/enigmatic-loot-review/audit-enigmatic-loot.cjs --write    # 重建本目录证据
//   node work/l13/enigmatic-loot-review/audit-enigmatic-loot.cjs --check-config  # 额外核对实例配置
// 模组 JAR 必须由环境变量指定（不在仓库内提交本机绝对路径）：
//   MOZU_EL_JAR          Enigmatic Legacy 2.30.1（必填）
//   MOZU_WDA_JAR         When Dungeons Arise 2.1.58（必填）
//   MOZU_DD_JAR          DimDoors 5.4.4（必填）
//   MOZU_MC_JAR          原版 1.20.1 client（可选，缺省取 gradle-cache）
//   MOZU_FORGE_SRG_JAR   Forge 1.20.1-47.4.10 SRG（可选，缺省取 gradle-cache）
//   MOZU_EL_CONFIG       实例 enigmaticlegacy-common.omniconf（--check-config 时用）
// javap 取自 JAVA_HOME，缺省回落 PATH。
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const { execFileSync } = require('node:child_process');
const { archive, readNbt } = require('../audit-lib.cjs');
const { inspect, forgeDefault } = require('../pumpkin-review/audit-pumpkin-review.cjs');
const paths = require('../silent-gear-review/source-paths.cjs');

const runtime = require('./runtime.cjs');
const REPORT = path.join(__dirname, 'enigmatic-loot-review.json');
const REPO = path.join(__dirname, '..', '..', '..');

// 锁定原件 SHA-256（小写）。
const SHA = {
  enigmaticlegacy: 'cf8488350ccb03fdc5e1f3508a30137234b6dc85ea258b9ee37ceaa485f34024',
  wda: 'f8f1254dbe7ed7c1d5403f20361a36f0d0587c82b71313e3f427c7f1ce7c8a90',
  dimdoors: 'ee8193a36d07827e52d540a81d07460e3b47a0bda6366adef1873d9b02a83b52',
  minecraft: '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f',
  forge: '957f5200408e803d94c9a71efcebc34148c433eb91b648e3e8b071f466651d1f',
};

const CLS = {
  super: 'com.aizistral.enigmaticlegacy.handlers.SuperpositionHandler',
  handler: 'com.aizistral.enigmaticlegacy.handlers.EnigmaticEventHandler',
  modifier: 'com.aizistral.enigmaticlegacy.objects.SpecialLootModifier',
};

// 参与注入的地牢表清单方法（字节码顺序即注入顺序）。
const DUNGEON_GROUPS = [
  'getMergedAir$EarthenDungeons',
  'getMergedEnder$EarthenDungeons',
  'getAirDungeons',
  'getEarthenDungeons',
  'getNetherDungeons',
  'getWaterDungeons',
  'getEnderDungeons',
  'getOverworldDungeons',
  'getLibraries',
  'getBastionChests',
];

// 原版物品字段名（Items.f_XXXXX_）→ 物品 ID，已对照 Forge SRG Items.<clinit> 逐项核实。
const VANILLA_ITEMS = {
  f_42385_: 'minecraft:iron_pickaxe',
  f_42386_: 'minecraft:iron_axe',
  f_42383_: 'minecraft:iron_sword',
  f_42384_: 'minecraft:iron_shovel',
  f_42411_: 'minecraft:bow',
  f_42524_: 'minecraft:clock',
  f_42522_: 'minecraft:compass',
  f_42616_: 'minecraft:emerald',
  f_42518_: 'minecraft:slime_ball',
  f_42454_: 'minecraft:leather',
  f_42687_: 'minecraft:pumpkin_pie',
  f_42432_: 'minecraft:golden_pickaxe',
  f_42433_: 'minecraft:golden_axe',
  f_42430_: 'minecraft:golden_sword',
  f_42431_: 'minecraft:golden_shovel',
  f_41951_: 'minecraft:wither_rose',
  f_42586_: 'minecraft:ghast_tear',
  f_42448_: 'minecraft:lava_bucket',
  f_42589_: 'minecraft:potion',
  f_42584_: 'minecraft:ender_pearl',
  f_42545_: 'minecraft:ender_eye',
  f_42546_: 'minecraft:glistering_melon_slice',
  f_42677_: 'minecraft:golden_carrot',
  f_42714_: 'minecraft:phantom_membrane',
  f_42100_: 'minecraft:enchanting_table',
  f_42502_: 'minecraft:cake',
  f_42729_: 'minecraft:end_crystal',
  f_42713_: 'minecraft:trident',
};

// EnigmaticItems 字段名 → 注册名，已对照 en_us.json / 字节码核实。
const EL_ITEMS = {
  GOLEM_HEART: 'enigmaticlegacy:golem_heart',
  ANGEL_BLESSING: 'enigmaticlegacy:angel_blessing',
  ICHOR_BOTTLE: 'enigmaticlegacy:ichor_bottle',
  EYE_OF_NEBULA: 'enigmaticlegacy:eye_of_nebula',
  BLAZING_CORE: 'enigmaticlegacy:blazing_core',
  OCEAN_STONE: 'enigmaticlegacy:ocean_stone',
  VOID_PEARL: 'enigmaticlegacy:void_pearl',
  IRON_RING: 'enigmaticlegacy:iron_ring',
  MAGNET_RING: 'enigmaticlegacy:magnet_ring',
  UNHOLY_GRAIL: 'enigmaticlegacy:unholy_grail',
  LORE_INSCRIBER: 'enigmaticlegacy:lore_inscriber',
  EARTH_HEART: 'enigmaticlegacy:earth_heart',
  DARKEST_SCROLL: 'enigmaticlegacy:darkest_scroll',
  FORBIDDEN_FRUIT: 'enigmaticlegacy:forbidden_fruit',
  RECALL_POTION: 'enigmaticlegacy:recall_potion',
  MENDING_MIXTURE: 'enigmaticlegacy:mending_mixture',
  ASTRAL_DUST: 'enigmaticlegacy:astral_dust',
  ETHERIUM_ORE: 'enigmaticlegacy:etherium_ore',
  EXTRADIMENSIONAL_EYE: 'enigmaticlegacy:extradimensional_eye',
  INSIGNIA: 'enigmaticlegacy:insignia',
  TATTERED_TOME: 'enigmaticlegacy:tattered_tome',
  WITHERED_TOME: 'enigmaticlegacy:withered_tome',
  CORRUPTED_TOME: 'enigmaticlegacy:corrupted_tome',
  THICC_SCROLL: 'enigmaticlegacy:thicc_scroll',
  LORE_FRAGMENT: 'enigmaticlegacy:lore_fragment',
  VOID_STONE: 'enigmaticlegacy:void_stone',
  COMMON_POTION: 'enigmaticlegacy:common_potion',
  ENIGMATIC_EYE: 'enigmaticlegacy:enigmatic_eye',
  ASTRAL_FRUIT: 'enigmaticlegacy:astral_fruit',
};

function inputs() {
  const need = (name, hint) => {
    const v = process.env[name];
    assert.ok(v, 'Missing ' + name + ' (set it to the ' + hint + ' path)');
    return v;
  };
  const files = {
    enigmaticlegacy: need('MOZU_EL_JAR', 'Enigmatic Legacy 2.30.1'),
    wda: need('MOZU_WDA_JAR', 'When Dungeons Arise 2.1.58'),
    dimdoors: need('MOZU_DD_JAR', 'DimDoors 5.4.4'),
    minecraft: process.env.MOZU_MC_JAR || path.join(REPO, 'work/l13/gradle-cache/caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'),
    forge: process.env.MOZU_FORGE_SRG_JAR || forgeDefault('srg'),
  };
  const jars = {};
  for (const [key, file] of Object.entries(files)) {
    const jar = archive(file);
    assert.equal(jar.sha256, SHA[key], key + ' digest mismatch');
    jars[key] = jar;
  }
  return { jars, files };
}

const json = (jar, f) => JSON.parse(jar.read(f).toString('utf8'));

// ---------- 1. 全局战利品修改器与自有表 ----------
function glmFacts(jar) {
  const g = json(jar, 'data/forge/loot_modifiers/global_loot_modifiers.json');
  assert.equal(g.replace, false, 'GLM replace must be false');
  assert.deepEqual(g.entries, ['enigmaticlegacy:special_loot_modifier'], 'unexpected GLM entries');
  const s = json(jar, 'data/enigmaticlegacy/loot_modifiers/special_loot_modifier.json');
  assert.equal(s.type, 'enigmaticlegacy:special_loot_modifier', 'unexpected modifier type');
  assert.deepEqual(s.conditions, [], 'unexpected modifier conditions');
  const ownTables = jar.names.filter(n => n.startsWith('data/enigmaticlegacy/loot_tables/'));
  assert.deepEqual(ownTables, [], 'EL must not ship its own loot tables');
  return { replace: g.replace, entries: g.entries, special: s, hasOwnLootTables: false };
}

// ---------- 2. 原版表/物品字段名解析（Forge SRG） ----------
function resolveConstants(jarFile, className) {
  const exe = process.env.JAVA_HOME
    ? path.join(process.env.JAVA_HOME, 'bin', process.platform === 'win32' ? 'javap.exe' : 'javap')
    : 'javap';
  const out = execFileSync(exe, ['-J-Duser.language=en', '-c', '-p', '-classpath', jarFile, className],
    { encoding: 'utf8', maxBuffer: 16 * 1024 * 1024 });
  const lines = out.split(/\r?\n/);
  const map = {};
  for (let i = 0; i < lines.length; i++) {
    const m = lines[i].match(/putstatic.*Field (f_\d+_):Lnet\/minecraft\/resources\/ResourceLocation;/);
    if (m) {
      for (let j = i - 1; j >= Math.max(0, i - 6); j--) {
        const s = lines[j].match(/\/\/ String (.+)$/);
        if (s) { map[m[1]] = s[1]; break; }
      }
    }
  }
  return map;
}

// ---------- 3. 地牢表清单（SuperpositionHandler.getXxxDungeons） ----------
function dungeonLists(elFile, srgFile, api = inspect(elFile, [CLS.super])) {
  const tableFields = resolveConstants(srgFile, 'net.minecraft.world.level.storage.loot.BuiltInLootTables');
  const groups = {};
  for (const method of DUNGEON_GROUPS) {
    const body = api.code(CLS.super, method);
    const fields = [];
    for (const line of body) {
      const m = line.match(/Field net\/minecraft\/world\/level\/storage\/loot\/BuiltInLootTables\.(f_\d+_):/);
      if (m) fields.push(m[1]);
    }
    groups[method] = fields.map(f => {
      assert.ok(tableFields[f], 'Unresolved table field ' + f);
      return 'minecraft:' + tableFields[f];
    });
  }
  // getBastionChests 用于 nether 分支的 FORBIDDEN_FRUIT 条件，不是独立注入表。
  assert.ok(groups.getLibraries.length > 0 && groups.getBastionChests.length > 0);
  return { groups, tableFields };
}

// ---------- 4. SpecialLootModifier 行为 ----------
function modifierFacts(elFile, api = inspect(elFile, [CLS.modifier])) {
  runtime.checkModifier(api, CLS.modifier);
  const clinit = api.code(CLS.modifier, '<clinit>');
  const suspicious = [];
  for (const line of clinit) {
    const m = line.match(/String (archaeology\/[a-z_]+)$/);
    if (m) suspicious.push('minecraft:' + m[1]);
  }
  assert.equal(suspicious.length, 6, 'expected 6 suspicious tables');
  const doApply = api.code(CLS.modifier, 'doApply');
  const cfg = api.code(CLS.modifier, 'onConfig');
  assert.ok(cfg.some(l => l.includes('String CustomLoot')), 'missing CustomLoot prefix');
  assert.ok(cfg.some(l => l.includes('double 0.03d')), 'missing earthHeartChance default 0.03');
  return {
    suspiciousTables: suspicious,
    earthHeartChanceDefault: 0.03,
    markers: {
      requiresServerPlayer: doApply.some(l => l.includes('ServerPlayer')),
      vanillaChestPrefix: api.code(CLS.modifier, 'isVanillaChest').some(l => l.includes('String minecraft:chests/')),
      enigmaticEyeTag: doApply.some(l => l.includes('String LootedArchitectEye')),
      ichorBottleTag: doApply.some(l => l.includes('String LootedIchorBottle')),
      astralFruitTable: doApply.some(l => l.includes('String minecraft:chests/end_city_treasure')),
      astralFruitCursed: doApply.some(l => l.includes('isTheCursedOne')),
      earthHeartReplacesAll: doApply.some(l => l.includes('ObjectArrayList.clear')),
    },
  };
}

// ---------- 5. onLootTablesLoaded 注入结构（标记级核对） ----------
function injectionFacts(elFile, api = inspect(elFile, [CLS.handler])) {
  const body = api.code(CLS.handler, 'onLootTablesLoaded');
  const has = needle => body.some(l => l.includes(needle));
  // 主开关
  assert.ok(has('customDungeonLootEnabled'), 'missing customDungeonLootEnabled gate');
  // 池名
  for (const name of ['spellstones', 'epic', 'overworldLiterature', 'netherLiterature', 'endLiterature',
    'literature', 'el_special', 'specialpyramidloot', 'darkest_scroll']) {
    assert.ok(has('String ' + name), 'missing pool name ' + name);
  }
  // 注入目标表清单方法都必须在 onLootTablesLoaded 中出现
  for (const m of DUNGEON_GROUPS) assert.ok(has(m), 'missing ' + m + ' usage');
  // 关键物品字段出现
  const present = Object.fromEntries(Object.keys(EL_ITEMS).map(k => [k, has('Field com/aizistral/enigmaticlegacy/registries/EnigmaticItems.' + k + ':')]));
  // 池与门级核对（rolls 语义：setRolls(UniformGenerator.between(a,b))）
  assert.ok(has('LootTable.addPool'), 'missing addPool');
  assert.ok(has('LootTableLoadEvent.setTable'), 'missing setTable');
  return { poolNames: ['spellstones', 'epic', 'overworldLiterature', 'netherLiterature', 'endLiterature',
    'literature', 'el_special', 'specialpyramidloot', 'darkest_scroll'], itemFields: present };
}

// ---------- 6. 实例配置 ----------
// 注入物品的开关（配置文件内的键名与物品名不完全一致，这里只核对其默认 true）。
const CONFIG_KEYS = {
  golem_heart: 'HeartoftheGolemEnabled', angel_blessing: 'AngelsBlessingEnabled',
  ichor_bottle: 'BottleofIchorEnabled', eye_of_nebula: 'EyeofNebulaEnabled',
  blazing_core: 'BlazingCoreEnabled', ocean_stone: 'WilloftheOceanEnabled',
  void_pearl: 'PearloftheVoidEnabled', iron_ring: 'IronRingEnabled', magnet_ring: 'MagnetRingEnabled',
  unholy_grail: 'UnholyGrailEnabled', earth_heart: 'HeartoftheEarthEnabled',
  darkest_scroll: 'DarkestScrollEnabled', forbidden_fruit: 'ForbiddenFruitEnabled',
  recall_potion: 'PotionofRecallEnabled', mending_mixture: 'MendingMixtureEnabled',
  astral_dust: 'AstralDustEnabled', etherium_ore: 'EtheriumOreEnabled',
  extradimensional_eye: 'ExtradimensionalEyeEnabled', insignia: 'CharmingInsigniaEnabled',
  tattered_tome: 'TatteredTomeEnabled', withered_tome: 'WitheredTomeEnabled',
  corrupted_tome: 'CorruptedTomeEnabled', lore_fragment: 'LoreFragmentEnabled',
  void_stone: 'KeystoneofTheOblivionEnabled', common_potion: 'CommonPotionsEnabled',
  thicc_scroll: 'BlankScrollEnabled', lore_inscriber: 'TheArchitectsInkwellEnabled',
  enigmatic_eye: 'InscrutableEyeEnabled', astral_fruit: 'CelestialFruitEnabled',
};
function parseConfig(raw) {
  const lines = raw.split(/\r?\n/).map(l => l.trim());
  const get = (type, key, format) => {
    const prefix = type + ':' + key + '=';
    const hits = lines.filter(line => line.startsWith(prefix));
    assert(hits.length, 'missing config ' + key);
    assert.equal(hits.length, 1, 'duplicate config ' + key);
    const value = hits[0].slice(prefix.length);
    assert(format.test(value), 'invalid config ' + key);
    return value;
  };
  const bool = key => get('B', key, /^(true|false)$/) === 'true';
  const dbl = key => Number(get('D', key, /^(?:0(?:\.\d+)?|1(?:\.0+)?)$/));
  const facts = {
    customDungeonLootEnabled: bool('CustomDungeonLootEnabled'),
    earthHeartChance: dbl('CustomLootEarthHeartChance'),
    itemEnabled: {},
  };
  for (const [item, key] of Object.entries(CONFIG_KEYS)) facts.itemEnabled[item] = bool(key);
  return facts;
}
function configFacts(configFile) {
  return parseConfig(fs.readFileSync(configFile, 'utf8'));
}

// ---------- 7. WDA 交叉引用 ----------
function singleChildChance(table, child) {
  const containing = table.pools.filter(p => paths.references({pools: [p]}).includes(child));
  assert.equal(containing.length, 1, child);
  const pool = containing[0];
  assert.deepEqual(Object.keys(pool).sort(), ['entries', 'rolls']);
  assert.equal(pool.rolls, 1);
  let hit = 0, total = 0;
  for (const e of pool.entries) {
    assert(['minecraft:empty', 'minecraft:loot_table'].includes(e.type));
    assert(Object.keys(e).every(k => ['type', 'name', 'weight'].includes(k)));
    const w = e.weight ?? 1;
    assert(Number.isSafeInteger(w) && w > 0);
    if (e.type === 'minecraft:loot_table' && e.name === child) hit += w;
    total += w;
  }
  assert(hit > 0);
  return {child, hit, total};
}

function selectedPaths(graph, unresolved) {
  const id = (name, suffix) => 'dungeons_arise:chests/' + name + '/' + name + '_' + suffix;
  const samples = {};
  for (const [name, suffix, vanilla] of [
    ['merchant_campsite', 'tent', 'village/village_armorer'],
    ['plague_asylum', 'potions', 'nether_bridge'],
    ['thornborn_towers', 'top_treasure', 'simple_dungeon'],
    ['bandit_towers', 'barrels', 'desert_pyramid'],
    ['bandit_towers', 'normal', 'desert_pyramid'],
  ]) {
    const root = id(name, suffix), child = 'minecraft:chests/' + vanilla;
    assert.deepEqual(graph.trace(root), [child]);
    samples[root] = singleChildChance(graph.resolve(root), child);
  }
  // Read the shipped rule tuples. The separate WDA audit checks reachability of the original positions.
  const source = fs.readFileSync(path.join(REPO,
    'work/l13/bridge/src/main/java/dev/expedition/bridge/content/wda/WdaLootRepair.java'), 'utf8');
  assert(source.includes('substitute=CHESTS+structure+"/"+structure+"_"+suffix;'));
  const repairs = [];
  for (const [, group, obsolete, kind] of source.matchAll(/\b[A-Z_]+\("([a-z_]+)", "([a-z_/]+)", "([a-z_]+)",\s*"[0-9a-f]{64}"\)/g)) {
    const original = 'dungeons_arise:chests/' + obsolete;
    const substitute = id(group, kind);
    const sites = Object.entries(unresolved[original]).filter(([f]) => f.startsWith(group + '/'));
    assert(sites.length > 0, original);
    const targets = graph.trace(substitute);
    if (targets.length) assert(samples[substitute], 'Review new EL exposure ' + substitute);
    repairs.push({original, substitute, slots: sites.reduce((sum, [, row]) => sum + row.slots, 0), targets});
  }
  assert.equal(repairs.length, 6);
  return {samples, repairs};
}

function wdaFacts(jars, EL_TARGETS, catalog = catalogFacts()) {
  const graph = paths.tables(jars.wda, jars.minecraft, EL_TARGETS);
  const chestRefs = paths.containers(jars.wda, graph, EL_TARGETS, catalog);
  // 汇总每个候选目录里被命中模板的去重集合
  const matched = {};
  for (const [file, tables] of Object.entries(chestRefs.matchedTemplates)) {
    const target = 'dungeons_arise:' + file.split('/')[0];
    const entry = catalog.entries.find(e => e.target === target);
    const row = matched[target] ??= { tiers: entry.tiers, tables: new Set() };
    for (const name of Object.keys(tables)) row.tables.add(name);
  }
  for (const v of Object.values(matched)) v.tables = [...v.tables].sort();
  return {
    targetTables: EL_TARGETS,
    wdaTableCount: graph.count, templates: chestRefs.templates,
    distinctWdaTables: unique(Object.values(graph.subtableRefs).flat()).length,
    ...selectedPaths(graph, chestRefs.unresolved),
    subtableRefs: graph.subtableRefs,
    matchedTemplates: matched,
    directHits: chestRefs.directHits,
    unresolved: chestRefs.unresolved,
  };
}

// ---------- 8. DimDoors 原生房间交叉引用 ----------
function ddFacts(jars, EL_TARGETS, catalog = catalogFacts()) {
  const jar = jars.dimdoors;
  const prefix = 'resourcepacks/default/data/dimdoors/pockets/';
  const files = jar.names.filter(n => /\.(nbt|schem)$/.test(n) && n.includes('/pockets/')).sort();
  const elTargetHits = {}, ddOwn = {}, placements = {};
  for (const file of files) {
    const nbt = readNbt(jar.read(file));
    assert.equal(nbt.Version, 2, file);
    for (const e of nbt.BlockEntities ?? []) {
      const id = e.LootTable;
      if (!id || !(EL_TARGETS.includes(id) || id.startsWith('dimdoors:'))) continue;
      const refs = EL_TARGETS.includes(id) ? elTargetHits : ddOwn;
      const paths = refs[id] ??= [];
      if (!paths.includes(file)) paths.push(file);
      assert.equal(e.Pos.length, 3);
      assert(e.Pos.every(Number.isInteger));
      (placements[id] ??= []).push({file, block: e.Id, pos: e.Pos});
    }
  }
  const chest = json(jar, 'data/dimdoors/loot_tables/dungeon_chest.json');
  for (const pool of chest.pools) assert(pool.entries.every(e => ['item', 'empty'].includes(e.type)));
  const unresolved = Object.keys(ddOwn).filter(id =>
    !jar.names.some(f => f.endsWith('data/dimdoors/loot_tables/' + id.slice(9) + '.json')));
  const gold = JSON.parse(fs.readFileSync(path.join(REPO,
    'work/l13/bridge/src/main/resources/data/expedition_bridge/pockets/virtual/reward/native_treasure.json'), 'utf8'));
  assert.deepEqual(gold, {type: 'dimdoors:id', id: 'dungeon/upwards_t_treasure'});
  const generators = {};
  for (const name of [...catalog.nativeTargets.map(id => id.slice(9)), gold.id, 'lab/lab_experimentation']) {
    const g = json(jar, prefix + 'generators/' + name + '.json');
    assert.equal(g.type, 'dimdoors:schematic');
    assert.equal(g.builder.type, 'dimdoors:lazy_gen_pocket');
    const file = prefix + 'schematic/' + g.id + '.schem';
    assert(files.includes(file), file);
    const refs = (readNbt(jar.read(file)).BlockEntities ?? []).map(e => e.LootTable).filter(Boolean);
    generators[name] = {setupLoot: g.setup_loot ?? null, refs};
  }
  return {schematics: files.length, elTargetHits, ddOwn, placements, unresolved, generators,
    elSlots: Object.keys(elTargetHits).reduce((sum, id) => sum + placements[id].length, 0)};
}

function catalogFacts() {
  const dir = path.join(REPO, 'work', 'l13', 'bridge', 'src', 'main', 'resources', 'data', 'expedition_bridge', 'expedition_dungeons');
  const entries = [], nativeTargets = [];
  for (const f of fs.readdirSync(dir).filter(x => x.endsWith('.json'))) {
    const d = JSON.parse(fs.readFileSync(path.join(dir, f), 'utf8'));
    if (d.provider === 'native') nativeTargets.push(d.target);
    if (d.provider !== 'wda') continue;
    entries.push({ id: f.replace(/\.json$/, ''), target: d.target, tiers: d.tiers || [], tierWeights: d.tier_weights || [] });
  }
  entries.sort((a, b) => a.id.localeCompare(b.id));
  return { enabled: JSON.parse(fs.readFileSync(path.join(dir, 'settings.json'), 'utf8')).enabled, nativeTargets: nativeTargets.sort(), wdaCount: entries.length, entries };
}

function unique(arr) { return [...new Set(arr)].sort(); }

// ---------- 已核实的注入池结构（以原件逐槽校验字段、权重、数量与抽数） ----------
function poolCatalog() {
  const e = name => 'enigmaticlegacy:' + name;
  const v = name => 'minecraft:' + name;
  const epic = (group, entries) => ({ rolls: [1, 2], entries });
  const spell = (quality, entries) => ({ rolls: [quality, 1], entries });
  const w = (item, weight, extra) => Object.assign({ item, weight }, extra || {});
  return {
    spellstones: {
      mergedAirEarthen: spell(-12, [w(e('golem_heart'), 35), w(e('angel_blessing'), 65), w(e('ichor_bottle'), 65)]),
      mergedEnderEarthen: spell(-10, [w(e('eye_of_nebula'), 35), w(e('golem_heart'), 65)]),
      air: spell(-10, [w(e('angel_blessing'), 100), w(e('ichor_bottle'), 100)]),
      earthen: spell(-20, [w(e('golem_heart'), 100)]),
      nether: spell(-24, [w(e('blazing_core'), 100)]),
      water: spell(-20, [w(e('ocean_stone'), 100)]),
      ender: spell(-12, [w(e('eye_of_nebula'), 90), w(e('void_pearl'), 10)]),
    },
    epic: {
      overworld: epic('ow', [
        w(v('iron_pickaxe'), 10, { enchant: [20, 30], damage: [0.8, 1.0] }), w(v('iron_axe'), 10, { enchant: [20, 30], damage: [0.8, 1.0] }),
        w(v('iron_sword'), 10, { enchant: [20, 30], damage: [0.8, 1.0] }), w(v('iron_shovel'), 10, { enchant: [20, 30], damage: [0.8, 1.0] }),
        w(v('bow'), 10, { enchant: [20, 30], damage: [0.8, 1.0] }),
        w(e('iron_ring'), 20), w(e('common_potion'), 20, { potion: 'haste' }), w(e('magnet_ring'), 8), w(e('unholy_grail'), 1),
        w(e('lore_inscriber'), 5), w(v('clock'), 10), w(v('compass'), 10), w(v('emerald'), 20, { count: [1, 4] }),
        w(v('slime_ball'), 20, { count: [2, 10] }), w(v('leather'), 35, { count: [3, 8] }), w(v('pumpkin_pie'), 25, { count: [4, 16] }),
        w(e('earth_heart'), 7, { except: ['waterDungeons', 'pillager_outpost'] }),
      ]),
      nether: epic('ne', [
        w(v('golden_pickaxe'), 10, { enchant: [25, 30], damage: [1, 1] }), w(v('golden_axe'), 10, { enchant: [25, 30], damage: [1, 1] }),
        w(v('golden_sword'), 10, { enchant: [25, 30], damage: [1, 1] }), w(v('golden_shovel'), 10, { enchant: [25, 30], damage: [1, 1] }),
        w(e('void_stone'), 8), w(v('emerald'), 30, { count: [2, 7] }), w(v('wither_rose'), 25, { count: [1, 4] }),
        w(v('ghast_tear'), 10, { count: [1, 2] }), w(v('lava_bucket'), 30), w(v('potion'), 15, { potion: 'long_fire_resistance' }),
        w(e('forbidden_fruit'), 4, { only: 'bastionChests' }),
      ]),
      end: epic('end', [
        w(v('ender_pearl'), 40, { count: [2, 5] }), w(v('ender_eye'), 20, { count: [1, 2] }),
        w(v('glistering_melon_slice'), 30, { count: [1, 4] }), w(v('golden_carrot'), 30, { count: [1, 4] }),
        w(v('phantom_membrane'), 25, { count: [3, 7] }), w(v('enchanting_table'), 10), w(v('cake'), 15),
        w(v('end_crystal'), 7), w(e('lore_inscriber'), 10), w(e('recall_potion'), 15), w(e('mending_mixture'), 40),
        w(e('astral_dust'), 85, { count: [1, 4] }), w(e('etherium_ore'), 60, { count: [1, 2] }), w(e('extradimensional_eye'), 20),
      ]),
    },
    literature: {
      overworld: { rolls: [-7, 2], entries: [w(e('tattered_tome'), 100, { revelation: [[1, 3], [50, 500]] })] },
      nether: { rolls: [-7, 2], entries: [w(e('withered_tome'), 100, { revelation: [[1, 3], [100, 700]] })] },
      end: { rolls: [-7, 2], entries: [w(e('corrupted_tome'), 100, { revelation: [[1, 4], [200, 1000]] })] },
    },
    libraries: {
      elSpecial: { rolls: [2, 3], entries: [w(e('thicc_scroll'), 20, { count: [2, 6] }), w(e('lore_fragment'), 10, { count: [1, 2] })] },
      literature: { rolls: [-4, 3], entries: [w(e('tattered_tome'), 100, { revelation: [[1, 3], [50, 500]] })] },
    },
    underwaterElSpecial: { rolls: [-5, 1], entries: [w(v('trident'), 1, { enchant: [15, 40], damage: [0.5, 1.0] })] },
    specialPyramidLoot: { rolls: [-7, 1], entries: [w(e('insignia'), 100)] },
    darkestScroll: { rolls: [0, 1], entries: [w(e('darkest_scroll'), 100, { count: [1, 1] })] },
  };
}

function buildEvidence(input = inputs()) {
  const { jars, files } = input;
  const glm = glmFacts(jars.enigmaticlegacy);
  const base = 'com.aizistral.enigmaticlegacy.';
  const api = inspect(files.enigmaticlegacy, [...Object.values(CLS), base+'registries.EnigmaticItems',
    base+'EnigmaticLegacy', base+'mixin.MixinForgeHooks', base+'config.EtheriumConfigHandler',
    'com.aizistral.etherium.core.EtheriumEventHandler']);
  const dungeon = dungeonLists(files.enigmaticlegacy, files.forge, api);
  const pools = poolCatalog(), catalog = catalogFacts();
  const verification = runtime.verifyRuntime(input, api, CLS, dungeon, pools, VANILLA_ITEMS, EL_ITEMS, CONFIG_KEYS);
  verification.dimdoors = runtime.checkDD(files.dimdoors);
  const modifier = modifierFacts(files.enigmaticlegacy, api);
  const injection = injectionFacts(files.enigmaticlegacy, api);
  const EL_TARGETS = unique([].concat(...Object.values(dungeon.groups)));
  const wda = wdaFacts(jars, EL_TARGETS, catalog);
  const dd = ddFacts(jars, EL_TARGETS, catalog);
  return {
    schema: 2, verification,
    sha256: Object.fromEntries(Object.entries(jars).map(([k, j]) => [k, j.sha256])),
    globalLootModifier: glm,
    specialLootModifierBehavior: modifier,
    dungeonLootInjection: {
      configGate: 'CustomDungeonLootEnabled',
      targetTablesByGroup: dungeon.groups,
      injectionMarkers: injection,
      poolCatalog: pools,
      note: '仅当对应表被执行且池成功挂入时有效。epic 抽 1~2 次，法石成抽率为 1/(2-a)，区域文献为 2/10，书库文献为 3/8。',
    },
    wda: { crossReference: wda, catalog },
    dimdoors: dd,
  };
}

if (require.main === module) {
  const input = inputs();
  const result = buildEvidence(input);
  if (process.argv.includes('--check-config')) {
    const cfg = process.env.MOZU_EL_CONFIG || path.join(path.dirname(input.files.enigmaticlegacy), '..', 'config', 'enigmaticlegacy-common.omniconf');
    const cf = configFacts(cfg);
    assert.equal(cf.customDungeonLootEnabled, true, 'CustomDungeonLootEnabled must be true');
    assert.equal(cf.earthHeartChance, 0.03, 'EarthHeartChance must be 0.03');
    for (const [item, enabled] of Object.entries(cf.itemEnabled)) assert.equal(enabled, true, 'disabled item ' + item);
    console.log('Verified instance config: CustomDungeonLootEnabled=true, EarthHeartChance=0.03, injected items enabled');
  }
  if (process.argv.includes('--write')) fs.writeFileSync(REPORT, JSON.stringify(result, null, 1) + '\n');
  else assert.deepEqual(result, JSON.parse(fs.readFileSync(REPORT, 'utf8')), 'Enigmatic Legacy loot evidence drift');
  const wda = result.wda.crossReference;
  console.log('Verified ' + wda.targetTables.length + ' distinct EL-target vanilla tables, ' +
    wda.distinctWdaTables + '/' + wda.wdaTableCount + ' WDA tables with child paths, ' +
    result.dimdoors.elSlots + ' DD template placements');
}

module.exports = { singleChildChance, inputs, buildEvidence, glmFacts, modifierFacts, injectionFacts, dungeonLists, configFacts, parseConfig,
  wdaFacts, ddFacts, catalogFacts, poolCatalog, resolveConstants, SHA, DUNGEON_GROUPS, EL_ITEMS, VANILLA_ITEMS, CONFIG_KEYS };
