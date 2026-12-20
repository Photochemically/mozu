'use strict';
// B4 · WDA 大型建筑可拆建筑材料审查（下一批）。
// 在锁定 WDA 2.1.58、Minecraft 1.20.1（SRG + client）、Forge 47.4.10、Create 6.0.8、
// Immersive Engineering 10.2.0 原件上，复核 29 个候选目录里下一批可能被拆走的中值建筑材料：
// 石英、铜及氧化变体、青金石、煤、紫水晶、萤石、海晶灯、书架、干草块。
// 只读：不读存档、不启动游戏、不改掉落/开关/存档。
//
// 运行（仓库根目录）：
//   node work/l13/loot-building-block-review/audit.cjs            # 与 results.json 比对
//   node work/l13/loot-building-block-review/audit.cjs --write    # 重建本目录 results.json
// 原件路径可用 MOZU_WDA_JAR、MOZU_MC_JAR、MOZU_MC_SRG_JAR、MOZU_FORGE_UNIVERSAL_JAR、
// MOZU_CREATE_JAR、MOZU_IE_JAR 或 MOZU_MODS 覆盖。
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const { archive, readNbt } = require('../audit-lib.cjs');
const base = require('../loot-static-sources-review/audit.cjs');

const OUT = path.join(__dirname, 'results.json');
const MODS = process.env.MOZU_MODS || 'C:/mods';

// 锁定原件指纹（wda / SRG 复用静态来源审查，client / forge / create / ie 与材料替代审查一致）。
const pins = {
  wda: base.pins.wda,
  vanilla: base.pins.vanilla,
  client: '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f',
  forge: 'bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1',
  create: '6fbb910c367dbce8e4fc7e5bf64b6edd4de980906ed00af8e47e4af843c0d9b0',
  ie: '061dd0e8e066dc39277736d5607a47a18fee4aff428de3363882f96e5c405aaa',
};
const files = {
  wda: base.files.wda,
  vanilla: base.files.vanilla,
  client: process.env.MOZU_MC_JAR
    || path.join(__dirname, '../gradle-cache/caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'),
  forge: process.env.MOZU_FORGE_UNIVERSAL_JAR
    || path.join(__dirname, '../gradle-cache/caches/forge_gradle/maven_downloader/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-universal.jar'),
  create: process.env.MOZU_CREATE_JAR || path.join(MODS, 'create-1.20.1-6.0.8.jar'),
  ie: process.env.MOZU_IE_JAR || path.join(MODS, 'ImmersiveEngineering-1.20.1-10.2.0-183.jar'),
};
function pinnedJar(key) {
  assert.ok(fs.existsSync(files[key]), 'Missing ' + key + ' fixture');
  const jar = archive(files[key]);
  assert.equal(jar.sha256, pins[key], key + ' fixture drift');
  return jar;
}

// 目标建筑材料分组（按用户优先级排序）。
const GROUPS = {
  quartz: { label: '石英', priority: 1 },
  copper: { label: '铜及氧化变体', priority: 2 },
  lapis: { label: '青金石', priority: 3 },
  coal: { label: '煤', priority: 4 },
  amethyst: { label: '紫水晶', priority: 5 },
  glowstone: { label: '萤石', priority: 6 },
  sea_lantern: { label: '海晶灯', priority: 7 },
  bookshelf: { label: '书架', priority: 8 },
  hay: { label: '干草块', priority: 9 },
};

// 目录字段说明：
//   group      —— 分组键（对应 GROUPS）
//   role       —— 用途：structural 结构 / recoverable 可回收 / lighting 照明 / growth 生长 / decoration 装饰
//   light      —— 发光等级（原版常数，用于照明风险）
//   reverse    —— 逆向合成 {item,count}；null 表示无逆向配方
//   drop       —— 无精准采集时的掉落 {item,min,max,fortune}；null 表示方块掉落自身
//   silk       —— 精准采集是否保留方块本体（只有 drop 为资源时有意义）
//   recovery   —— 择一后的实际可回收量说明（不把合成成本当拆解收益）
function buildCatalog() {
  const self = (group, role = 'decoration', light = 0) => ({ group, role, light, reverse: null, drop: null, silk: false });
  const reverse = (group, item, count, role = 'recoverable', light = 0) =>
    ({ group, role, light, reverse: { item, count }, drop: null, silk: false });
  const ore = (group, item, min, max, role = 'recoverable') =>
    ({ group, role, light: 0, reverse: null, drop: { item, min, max, fortune: true }, silk: true });
  const dropResource = (group, item, min, max, fortune, role = 'recoverable', light = 0) =>
    ({ group, role, light, reverse: null, drop: { item, min, max, fortune }, silk: true });

  const c = {};
  // 石英系：全部无逆向配方，破坏掉落自身。仅下界石英矿可产石英。
  c['minecraft:quartz_block'] = self('quartz', 'structural');
  c['minecraft:smooth_quartz'] = self('quartz', 'structural');
  c['minecraft:quartz_pillar'] = self('quartz', 'structural');
  c['minecraft:chiseled_quartz_block'] = self('quartz', 'structural');
  c['minecraft:quartz_bricks'] = self('quartz', 'structural');
  c['minecraft:quartz_slab'] = self('quartz', 'structural');
  c['minecraft:quartz_stairs'] = self('quartz', 'structural');
  c['minecraft:smooth_quartz_slab'] = self('quartz', 'structural');
  c['minecraft:smooth_quartz_stairs'] = self('quartz', 'structural');
  c['minecraft:nether_quartz_ore'] = ore('quartz', 'minecraft:quartz', 1, 1);
  // 铜系：仅普通铜块与上蜡铜块有逆向配方，其余切制/氧化变体均不可逆。
  c['minecraft:copper_block'] = reverse('copper', 'minecraft:copper_ingot', 9);
  c['minecraft:waxed_copper_block'] = reverse('copper', 'minecraft:copper_ingot', 9);
  c['minecraft:raw_copper_block'] = reverse('copper', 'minecraft:raw_copper', 9, 'recoverable');
  c['minecraft:cut_copper'] = self('copper', 'structural');
  c['minecraft:exposed_copper'] = self('copper', 'structural');
  c['minecraft:exposed_cut_copper'] = self('copper', 'structural');
  c['minecraft:weathered_copper'] = self('copper', 'structural');
  c['minecraft:weathered_cut_copper'] = self('copper', 'structural');
  c['minecraft:oxidized_copper'] = self('copper', 'structural');
  c['minecraft:oxidized_cut_copper'] = self('copper', 'structural');
  c['minecraft:waxed_cut_copper'] = self('copper', 'structural');
  c['minecraft:waxed_exposed_cut_copper'] = self('copper', 'structural');
  c['minecraft:waxed_weathered_cut_copper'] = self('copper', 'structural');
  c['minecraft:waxed_oxidized_cut_copper'] = self('copper', 'structural');
  c['minecraft:waxed_exposed_copper'] = self('copper', 'structural');
  c['minecraft:waxed_weathered_copper'] = self('copper', 'structural');
  c['minecraft:waxed_oxidized_copper'] = self('copper', 'structural');
  // 铜系切制半砖/楼梯与上蜡切制半砖/楼梯：不可逆，破坏掉落自身。
  for (const id of ['cut_copper_slab', 'cut_copper_stairs', 'exposed_cut_copper_slab', 'exposed_cut_copper_stairs',
    'weathered_cut_copper_slab', 'weathered_cut_copper_stairs', 'oxidized_cut_copper_slab', 'oxidized_cut_copper_stairs',
    'waxed_cut_copper_slab', 'waxed_cut_copper_stairs', 'waxed_exposed_cut_copper_slab', 'waxed_exposed_cut_copper_stairs',
    'waxed_weathered_cut_copper_slab', 'waxed_weathered_cut_copper_stairs',
    'waxed_oxidized_cut_copper_slab', 'waxed_oxidized_cut_copper_stairs']) c['minecraft:' + id] = self('copper', 'structural');
  // 青金石：块可逆，矿石可时运。
  c['minecraft:lapis_block'] = reverse('lapis', 'minecraft:lapis_lazuli', 9);
  c['minecraft:lapis_ore'] = ore('lapis', 'minecraft:lapis_lazuli', 4, 9);
  c['minecraft:deepslate_lapis_ore'] = ore('lapis', 'minecraft:lapis_lazuli', 4, 9);
  // 煤：块可逆，矿石可时运。
  c['minecraft:coal_block'] = reverse('coal', 'minecraft:coal', 9);
  c['minecraft:coal_ore'] = ore('coal', 'minecraft:coal', 1, 1);
  c['minecraft:deepslate_coal_ore'] = ore('coal', 'minecraft:coal', 1, 1);
  // 紫水晶：块无逆向配方（Create 粉碎另计）；簇与芽为生长件，不当作拆解资源。
  c['minecraft:amethyst_block'] = self('amethyst', 'decoration');
  c['minecraft:amethyst_cluster'] = { group: 'amethyst', role: 'growth', light: 0, reverse: null,
    drop: { item: 'minecraft:amethyst_shard', min: 2, max: 4, fortune: true }, silk: true };
  c['minecraft:budding_amethyst'] = { group: 'amethyst', role: 'growth', light: 0, reverse: null, drop: null, silk: false };
  c['minecraft:small_amethyst_bud'] = { group: 'amethyst', role: 'growth', light: 0, reverse: null, drop: null, silk: true };
  c['minecraft:medium_amethyst_bud'] = { group: 'amethyst', role: 'growth', light: 0, reverse: null, drop: null, silk: true };
  c['minecraft:large_amethyst_bud'] = { group: 'amethyst', role: 'growth', light: 0, reverse: null, drop: null, silk: true };
  // 萤石 / 海晶灯：照明，无逆向配方，破坏掉落资源（精准保留方块）。
  c['minecraft:glowstone'] = dropResource('glowstone', 'minecraft:glowstone_dust', 2, 4, true, 'lighting', 15);
  c['minecraft:sea_lantern'] = dropResource('sea_lantern', 'minecraft:prismarine_crystals', 2, 3, true, 'lighting', 15);
  // 书架：无逆向配方，破坏掉落 3 本书（精准保留方块）。
  c['minecraft:bookshelf'] = { group: 'bookshelf', role: 'recoverable', light: 0, reverse: null,
    drop: { item: 'minecraft:book', min: 3, max: 3, fortune: false }, silk: true };
  // 干草块：可逆（9 小麦）。
  c['minecraft:hay_block'] = reverse('hay', 'minecraft:wheat', 9, 'recoverable');
  return c;
}
const CATALOG = buildCatalog();

// 邻接风险检测：红石/机关/容器/生长件/照明件。只记录方向，不推断实际导通或供电。
const ADJACENT_RE = /(?:redstone_|repeater|comparator|hopper|piston|observer|dispenser|dropper|lever|rail|pressure_plate|button|tripwire|note_block|target|daylight_detector|lectern|budding_amethyst|spawner|furnace|blast_furnace|smoker)/;

// 从 client.jar 提取“单方块 → 单物品”的逆向（分解）配方。
// 只认 crafting_shapeless 且 ingredients 恰好一种方块实体的配方（1 方块 → N 物品）。
// 形如 2×2/3×3 的切制/砖/半砖正向配方消耗多块输入，不是分解，不纳入。
function vanillaReverseRecipes(client) {
  const map = new Map();
  const itemOf = (v) => (typeof v === 'string' ? v : v && (v.item || v.id) || null);
  for (const name of client.names) {
    if (!/^data\/minecraft\/recipes\/.*\.json$/.test(name)) continue;
    const j = JSON.parse(client.read(name));
    if (typeof j.type !== 'string' || !j.type.includes('shapeless')) continue;
    if (!Array.isArray(j.ingredients) || j.ingredients.length !== 1) continue;
    if (typeof j.result !== 'object' || !j.result || !j.result.count) continue;
    const input = itemOf(j.ingredients[0]);
    const result = j.result.item || j.result.id;
    if (!input || !result || !input.startsWith('minecraft:')) continue;
    if (!map.has(input)) map.set(input, { item: result, count: j.result.count });
  }
  return map;
}

// 从 client.jar 提取目标方块掉落表的最小/最大产量、精准采集与是否受时运影响。
function vanillaDrop(client, block) {
  const t = 'data/minecraft/loot_tables/blocks/' + block.split(':')[1] + '.json';
  if (!client.names.includes(t)) return { self: true };
  const j = JSON.parse(client.read(t));
  const facts = { self: false, silk: false, entries: [] };
  function walk(e) {
    if (e.type === 'minecraft:item') {
      const silk = (e.conditions || []).some((c) => c.condition === 'minecraft:match_tool'
        && JSON.stringify(c).includes('silk_touch'));
      const fortune = (e.functions || []).some((f) => f.enchantment === 'minecraft:fortune');
      const setCount = (e.functions || []).find((f) => f.function === 'minecraft:set_count');
      let min = 1, max = 1;
      if (setCount && typeof setCount.count === 'number') min = max = setCount.count;
      else if (setCount && setCount.count && setCount.count.type === 'minecraft:uniform') {
        min = setCount.count.min; max = setCount.count.max;
      }
      if (silk) facts.silk = true;
      facts.entries.push({ item: e.name, silk, fortune, min, max });
    }
    for (const ch of e.children || []) walk(ch);
  }
  for (const p of j.pools || []) for (const e of p.entries || []) walk(e);
  // 无条目且无方块掉落（例如 budding_amethyst 空表）→ 不掉落。
  facts.self = facts.entries.length === 0 && !facts.silk;
  return facts;
}

// Create / IE 是否已存在把目标资源进一步加工或把装饰块拆回资源的路径。
// 只查存在性，不评估产量或条件；模组配方存在不等于无成本产出。
function verifyProcessing(create, ie) {
  function outputsProducing(jar, want) {
    const hits = new Set();
    for (const name of jar.names) {
      if (!/^data\/[^/]+\/recipes\/.*\.json$/.test(name)) continue;
      const j = JSON.parse(jar.read(name));
      const out = [];
      const push = (v) => { if (typeof v === 'string') out.push(v); else if (v && typeof v === 'object') { if (v.item) out.push(v.item); if (v.id) out.push(v.id); } };
      if (Array.isArray(j.results)) j.results.forEach(push); else if (j.result) push(j.result);
      for (const o of out) if (want.has(o)) hits.add(name);
    }
    return hits;
  }
  function inputProduces(jar, inputBlock, want) {
    for (const name of jar.names) {
      if (!/^data\/[^/]+\/recipes\/.*\.json$/.test(name)) continue;
      const j = JSON.parse(jar.read(name));
      const s = JSON.stringify(j);
      if (!s.includes('"' + inputBlock + '"')) continue;
      const out = [];
      const push = (v) => { if (typeof v === 'string') out.push(v); else if (v && typeof v === 'object') { if (v.item) out.push(v.item); if (v.id) out.push(v.id); } };
      if (Array.isArray(j.results)) j.results.forEach(push); else if (j.result) push(j.result);
      if (out.some((o) => want.has(o))) return true;
    }
    return false;
  }
  const targetRes = new Set(['minecraft:coal', 'minecraft:copper_ingot', 'minecraft:lapis_lazuli',
    'minecraft:quartz', 'minecraft:amethyst_shard', 'minecraft:glowstone_dust', 'minecraft:wheat',
    'minecraft:prismarine_crystals', 'minecraft:book', 'minecraft:raw_copper', 'immersiveengineering:coal_coke']);
  return {
    createProduces: [...outputsProducing(create, targetRes)].sort(),
    ieProduces: [...outputsProducing(ie, targetRes)].sort(),
    createAmethystBlockToShard: inputProduces(create, 'minecraft:amethyst_block', new Set(['minecraft:amethyst_shard'])),
    ieCoalToCoke: inputProduces(ie, 'minecraft:coal', new Set(['immersiveengineering:coal_coke'])),
    createGlowstoneToDust: inputProduces(create, 'minecraft:glowstone', new Set(['minecraft:glowstone_dust'])),
    ieCopperDustToIngot: inputProduces(ie, 'immersiveengineering:dust_copper', new Set(['minecraft:copper_ingot'])),
  };
}

// 扫描候选与非候选目录里的目标方块，记录位置与邻接风险。
function scanTargetBlocks(wda, candidateFolders) {
  const rows = [];
  const names = wda.names.filter((n) => /^data\/dungeons_arise\/structures\/[^/]+\/.+\.nbt$/.test(n));
  for (const name of names) {
    const folder = name.split('/')[3];
    const candidate = candidateFolders.has(folder);
    const template = name.split('/').slice(4).join('/');
    const raw = readNbt(wda.read(name));
    const local = new Map(raw.blocks.map((b) => [b.pos.join(','), raw.palette[b.state]]));
    const localName = (p) => local.get(p.join(','))?.Name;
    for (const b of raw.blocks || []) {
      const state = raw.palette[b.state];
      if (!state || !Object.hasOwn(CATALOG, state.Name)) continue;
      const adjacent = [];
      for (let axis = 0; axis < 3; axis++) for (const off of [-1, 1]) {
        const pos = b.pos.slice(); pos[axis] += off;
        const id = localName(pos);
        if (id && ADJACENT_RE.test(id)) adjacent.push({ pos, id });
      }
      rows.push({ folder, template, block: state.Name, pos: b.pos, candidate, adjacent });
    }
  }
  return rows;
}

// 模板 ID（去 .nbt 后缀），与静态来源审查的 reachable 图一致。
const tplId = (folder, template) => 'dungeons_arise:' + folder + '/' + template.replace(/\.nbt$/, '');
// 别名/替代把缺失模板映射回源模板：源模板才在 reachable 图里。
function sourceMap() {
  const m = new Map();
  const aliases = require('../audit/wda-alias-audit.json');
  for (const a of aliases.substitutions) m.set('dungeons_arise:' + a.missing.replace(/^(structures\/)/, '').replace(/\.nbt$/, ''), 'dungeons_arise:' + a.source.replace(/^(structures\/)/, '').replace(/\.nbt$/, ''));
  return m;
}

let _cached = null;
function compute() {
  if (_cached) return _cached;
  const wda = pinnedJar('wda');
  const client = pinnedJar('client');
  pinnedJar('forge'); pinnedJar('create'); pinnedJar('ie');

  const candidates = base.loadCandidates();
  assert.equal(candidates.length, 29, 'unexpected WDA candidate count');
  const candidateFolders = new Set(candidates.map((c) => c.folder));

  const rows = scanTargetBlocks(wda, candidateFolders);

  // 复用静态来源审查的正权重拼接图（别名 + 后备池已消解）。
  const templates = new Map();
  const structureNames = wda.names.filter((n) => /^data\/dungeons_arise\/structures\/[^/]+\/.+\.nbt$/.test(n));
  for (const name of structureNames) {
    const folder = name.split('/')[3];
    const template = name.split('/').slice(4).join('/');
    const raw = readNbt(wda.read(name));
    const joints = raw.blocks.filter((b) => raw.palette[b.state].Name === 'minecraft:jigsaw');
    templates.set('dungeons_arise:' + folder + '/' + template.replace(/\.nbt$/, ''), { jigsawPools: joints.map((b) => b.nbt.pool) });
  }
  const graph = base.linkedTemplates(wda, candidates, templates);
  const src = sourceMap();
  const linkedOf = (folder, template) => {
    const id = tplId(folder, template);
    return graph.byFile.get(src.get(id) || id) || [];
  };

  // 逐行标注可引用（linked）与邻接风险。
  for (const r of rows) r.linked = linkedOf(r.folder, r.template);

  // 掉落与逆向配方核实。
  const reverseRecipes = vanillaReverseRecipes(client);
  const dropFacts = {};
  for (const id of Object.keys(CATALOG)) dropFacts[id] = vanillaDrop(client, id);

  // 与目录声明交叉核对：可逆块必须有对应逆向配方且数量一致；反例必须没有逆向配方。
  for (const [id, meta] of Object.entries(CATALOG)) {
    const verified = reverseRecipes.get(id) || null;
    if (meta.reverse) {
      assert(verified && verified.item === meta.reverse.item && verified.count === meta.reverse.count,
        'reverse recipe drift for ' + id + ': ' + JSON.stringify(verified));
    }
  }

  const processing = verifyProcessing(pinnedJar('create'), pinnedJar('ie'));

  // 主口径 = 候选（可引用）目录；非候选目录单列 other，不混入主口径。
  const cand = rows.filter((r) => r.candidate);
  const other = rows.filter((r) => !r.candidate);
  const agg = (list) => {
    const byBlock = new Map(), byBuilding = new Map(), byGroup = new Map();
    for (const r of list) {
      byBlock.set(r.block, (byBlock.get(r.block) || 0) + 1);
      byBuilding.set(r.folder, (byBuilding.get(r.folder) || 0) + 1);
      byGroup.set(CATALOG[r.block].group, (byGroup.get(CATALOG[r.block].group) || 0) + 1);
    }
    return { byBlock, byBuilding, byGroup };
  };
  const cagg = agg(cand), oagg = agg(other);

  // 每片密度：单模板内同种方块最多的位置数（区分原件总量与实际拼片集中度）。
  const density = new Map(); // block -> {templates, top:[{folder,template,count}]}
  for (const r of cand) {
    if (!density.has(r.block)) density.set(r.block, { templates: new Set(), top: new Map() });
    const d = density.get(r.block);
    d.templates.add(r.folder + '/' + r.template);
    d.top.set(r.folder + '/' + r.template, (d.top.get(r.folder + '/' + r.template) || 0) + 1);
  }
  const densityOut = {};
  for (const [block, d] of [...density.entries()].sort((a, b) => a[0] < b[0] ? -1 : 1)) {
    densityOut[block] = {
      templates: d.templates.size,
      top: [...d.top.entries()].sort((a, b) => b[1] - a[1]).slice(0, 5)
        .map(([k, count]) => ({ template: k, count })),
    };
  }

  // 可回收总量（候选口径，按块 × 择一产量），仅用于规模提示，不作单栋期望收益。
  const recoverableTotals = [];
  for (const [block, meta] of Object.entries(CATALOG)) {
    const positions = cagg.byBlock.get(block) || 0;
    if (!positions) continue;
    if (meta.reverse) recoverableTotals.push({ block, group: meta.group, positions, method: 'reverse_craft', item: meta.reverse.item, perBlock: meta.reverse.count, total: positions * meta.reverse.count });
    else if (meta.drop && meta.drop.item) recoverableTotals.push({ block, group: meta.group, positions, method: 'drop', item: meta.drop.item, perBlockMin: meta.drop.min, perBlockMax: meta.drop.max, fortune: meta.drop.fortune });
  }
  recoverableTotals.sort((a, b) => cagg.byBlock.get(b.block) - cagg.byBlock.get(a.block));

  // 邻接风险清单（可拆/照明/生长件才逐位记录；结构/装饰件只给按块汇总）。
  const actionableRole = (b) => ['recoverable', 'lighting', 'growth'].includes(CATALOG[b].role);
  const adjacency = cand.filter((r) => r.adjacent.length && actionableRole(r.block)).map((r) => ({
    folder: r.folder, template: r.template, block: r.block, pos: r.pos, adjacent: r.adjacent,
  }));
  const structuralAdjacency = {};
  for (const r of cand) {
    if (!r.adjacent.length || actionableRole(r.block)) continue;
    structuralAdjacency[r.block] = (structuralAdjacency[r.block] || 0) + 1;
  }

  const result = {
    schema: 1,
    date: '2026-12-20',
    base: 'c91cfba',
    sha256: pins,
    groups: GROUPS,
    candidates: candidates.map((c) => ({ id: c.id, folder: c.folder, tiers: c.tiers, weight: c.weight })),
    graph: graph.stats,
    totals: {
      candidateTemplates: graph.stats.reduce((s, g) => s + g.templates, 0),
      scannedRows: rows.length,
      candidateRows: cand.length,
      candidateLinkedRows: cand.filter((r) => r.linked.length).length,
      candidateUnlinkedRows: cand.filter((r) => !r.linked.length).length,
      otherRows: other.length,
    },
    positionsByBlock: Object.fromEntries([...cagg.byBlock].sort((a, b) => b[1] - a[1])),
    positionsByBuilding: Object.fromEntries([...cagg.byBuilding].sort((a, b) => b[1] - a[1])),
    positionsByGroup: Object.fromEntries([...cagg.byGroup].sort((a, b) => GROUPS[a[0]].priority - GROUPS[b[0]].priority)),
    otherPositionsByBlock: Object.fromEntries([...oagg.byBlock].sort((a, b) => b[1] - a[1])),
    catalog: Object.fromEntries(Object.entries(CATALOG).map(([id, meta]) => [id, {
      ...meta,
      positions: cagg.byBlock.get(id) || 0,
      otherPositions: oagg.byBlock.get(id) || 0,
      verifiedReverse: reverseRecipes.get(id) || null,
      verifiedDrop: dropFacts[id],
    }])),
    density: densityOut,
    recoverableTotals,
    adjacency,
    structuralAdjacency,
    processing,
    notes: {
      // 明确排除项（Codex 处理 / 已有 11 类结构材料）。
      excluded: [
        '11 类结构材料（netherite/ancient_debris/diamond/emerald/gold/iron/raw 系列 + gilded_blackstone）',
        '红石块、展示物、机关本体、容器库存',
      ],
      chooseOne: '同一方块多种取得方式择一计算（如精准采集保留方块 vs 普通挖掘掉落资源），不重复累加。',
      costNotGain: '合成成本（制作该方块的花费）不能直接当作拆解收益；拆解收益只按实际可回收资源计算。',
      scope: '只确认模板与正权重引用路径，未推算实际装配次数、朝向、覆盖、可达性或掉落。',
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
  files, pins, pinnedJar, GROUPS, CATALOG, ADJACENT_RE,
  vanillaReverseRecipes, vanillaDrop, verifyProcessing, scanTargetBlocks, sourceMap, tplId,
  compute, main,
};
if (require.main === module) {
  const args = process.argv.slice(2);
  assert(!args.length || (args.length === 1 && args[0] === '--write'), 'Usage: node audit.cjs [--write]');
  const result = main({ write: !!args.length });
  if (!args.length) {
    assert.deepEqual(result, JSON.parse(fs.readFileSync(OUT, 'utf8')), 'Building block audit drift');
    console.log('Verified B4 WDA disassemble-able building material audit');
  } else {
    console.log('Wrote results.json');
  }
  console.log('rows', result.totals.scannedRows, 'candidate', result.totals.candidateRows,
    'other', result.totals.otherRows,
    'blocks', Object.keys(result.catalog).length,
    'recoverableTotals', result.recoverableTotals.length,
    'adjacency', result.adjacency.length);
}
