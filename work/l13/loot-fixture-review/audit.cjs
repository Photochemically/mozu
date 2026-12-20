'use strict';
// B4 · 展示架与机关本体的离线回收审查。
//
// 范围：只审查“本体”本身——普通展示框、发光展示框、盔甲架（实体）与
// 漏斗、发射器、投掷器、活塞、黏性活塞、比较器、观察者（方块）。
// 不评估这些本体内装的物品/药水（Codex 已负责 44 种展示槽物品与预装物资）。
//
// 复用 ../audit-lib.cjs 与 ../loot-static-sources-review/audit.cjs 的候选/拼图引用逻辑：
// 区分全部模板、候选目录、可引用模板与实际生成（离线只能得到“引用”，不能证明实际放置）。
// 只读核对锁定原件（WDA 2.1.58、Minecraft 1.20.1 client），读取方块掉落表、
// 有效挖掘工具标签、实体掉落条件（模板 NBT 标志）与已有加工配方，据此把每类本体
// 归入：可直接回收 / 可拆解 / 只能节省制作成本 / 受保护 / 待实测。
// 明确不把合成原料倒算成必得回收物。
//
// 运行（仓库根目录）：
//   node work/l13/loot-fixture-review/audit.cjs            # 与 results.json 逐字段比对
//   node work/l13/loot-fixture-review/audit.cjs --write    # 重建本目录 results.json
// 原件路径可用 MOZU_WDA_JAR、MOZU_MC_JAR 覆盖，模组目录用 MOZU_MODS。
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const { archive, readNbt, identifier } = require('../audit-lib.cjs');
const sources = require('../loot-static-sources-review/audit.cjs');
const substitution = require('../loot-material-substitution-review/audit.cjs');

const OUT = path.join(__dirname, 'results.json');
const values = require('../loot-valuation/values.json').items;

const files = {
  wda: sources.files.wda,
  client: substitution.files.client,
};
const pins = {
  wda: sources.pins.wda,
  client: substitution.pins.client,
};

// —— 审查对象：10 类“本体”。kind=block 走方块掉落表；kind=entity 走实体掉落条件。 ——
const FIXTURE_BLOCKS = new Set([
  'minecraft:hopper', 'minecraft:dispenser', 'minecraft:dropper',
  'minecraft:piston', 'minecraft:sticky_piston', 'minecraft:comparator', 'minecraft:observer',
]);
const FIXTURE_ENTITIES = new Set(['minecraft:item_frame', 'minecraft:glow_item_frame', 'minecraft:armor_stand']);
// 活塞头与移动中的活塞：无掉落表，不是独立可回收本体（只随活塞底座掉落）。
const NON_BODY_BLOCKS = new Set(['minecraft:piston_head', 'minecraft:moving_piston']);
// 红石块：与 10 类本体的关键区别——它是可逆的储存方块（可拆回 9 颗红石）。
// 不在本轮 10 类范围内，但作为“可拆解”对照单独扫描。
const RELATED_CONVERTIBLE = new Set(['minecraft:redstone_block']);

function pinnedJar(key) {
  assert.ok(fs.existsSync(files[key]), 'Missing ' + key + ' fixture');
  const jar = archive(files[key]);
  assert.equal(jar.sha256, pins[key], key + ' fixture drift');
  return jar;
}

// —— 有效挖掘工具：从 client.jar 的 mineable/needs 标签推导。 ——
function toolTags(client) {
  const mineable = new Map(), needs = new Map();
  for (const n of client.names) {
    const m = /^data\/minecraft\/tags\/blocks\/(mineable\/(pickaxe|axe|shovel)|needs_(stone|iron|diamond)_tool)\.json$/.exec(n);
    if (!m) continue;
    const body = JSON.parse(client.read(n));
    const id = m[1];
    for (const v of body.values || []) {
      const item = typeof v === 'string' ? v : v.id;
      if (id.startsWith('mineable/')) mineable.set(item, id.slice('mineable/'.length));
      else needs.set(item, id.slice('needs_'.length).replace('_tool', ''));
    }
  }
  return { mineable, needs };
}

// —— 方块掉落表：只枚举 item 条目与 alternatives/group/sequence 静态候选。 ——
function blockDrop(client, id) {
  const [ns, name] = id.split(':');
  const p = `data/${ns}/loot_tables/blocks/${name}.json`;
  if (!client.names.includes(p)) return { hasTable: false, drops: [], survivesExplosion: null };
  const table = JSON.parse(client.read(p));
  const out = new Set();
  const walk = (e) => {
    if (e.type === 'minecraft:item' && typeof e.name === 'string') out.add(e.name);
    else if (['minecraft:alternatives', 'minecraft:group', 'minecraft:sequence'].includes(e.type))
      for (const c of e.children || []) walk(c);
    else if (e.type) throw Error('Unresolved loot entry ' + e.type);
  };
  for (const pool of table.pools || []) for (const e of pool.entries || []) walk(e);
  const survivesExplosion = (table.pools || []).some((p) =>
    (p.conditions || []).some((c) => c.condition === 'minecraft:survives_explosion'));
  return { hasTable: true, drops: [...out], survivesExplosion };
}

// —— 配方读取与“基础材料估值”。基础材料值取自 loot-valuation/values.json；
//   可再生脚手架（木/石/箱/梯等）记为 0；无法定值的原料记为 null 并向上传播。 ——
function loadRecipes(client) {
  const byResult = new Map();
  for (const n of client.names) {
    if (!/^data\/minecraft\/recipes\/.*\.json$/.test(n)) continue;
    const j = JSON.parse(client.read(n));
    const result = j.result?.item || j.result?.id;
    if (result) byResult.set(result, { json: j, id: n.replace('data/minecraft/recipes/', '').replace('.json', '') });
  }
  return byResult;
}
function loadItemTags(client) {
  const tags = new Map();
  for (const n of client.names) {
    const m = /^data\/minecraft\/tags\/items\/(.+)\.json$/.exec(n);
    if (!m) continue;
    const body = JSON.parse(client.read(n));
    tags.set('minecraft:' + m[1], (body.values || []).map((v) => (typeof v === 'string' ? v : v.id)));
  }
  return tags;
}
// 基础材料估值：只取这 10 类配方中实际出现的、能落到 values.json 的原料。
const BASE_VALUE = (() => {
  const out = {};
  for (const [id, v] of [
    ['minecraft:iron_ingot', 4], ['minecraft:redstone', 3], ['minecraft:quartz', 2],
    ['minecraft:slime_ball', 2], ['minecraft:string', 2], ['minecraft:leather', 1],
  ]) {
    assert.equal(values[id]?.value, v, 'base value drifted for ' + id);
    out[id] = v;
  }
  return out;
})();
// 可再生脚手架：无 progress 价值，记为 0（不是“必得回收物”）。
const ZERO = new Set([
  'minecraft:stick', 'minecraft:cobblestone', 'minecraft:stone', 'minecraft:smooth_stone',
  'minecraft:smooth_stone_slab', 'minecraft:chest',
]);
const WOOD_SUFFIX = /_planks$|_log$|_wood$|_stem$|_hyphae$/;
function zeroScaffold(id) {
  return ZERO.has(id) || (id.startsWith('minecraft:') && WOOD_SUFFIX.test(id.slice('minecraft:'.length)));
}
function recipeIngredients(json) {
  const parts = [];
  if (json.type === 'minecraft:crafting_shapeless') {
    for (const ing of json.ingredients || []) {
      if (ing.tag) parts.push({ tag: ing.tag, count: 1 }); else if (ing.item) parts.push({ id: ing.item, count: 1 });
    }
    return parts;
  }
  const key = json.key || {};
  const counts = {};
  for (const row of json.pattern || []) for (const ch of row) {
    if (ch !== ' ' && key[ch]) counts[ch] = (counts[ch] || 0) + 1;
  }
  for (const [ch, n] of Object.entries(counts)) {
    const k = key[ch];
    if (k.tag) parts.push({ tag: k.tag, count: n }); else if (k.item) parts.push({ id: k.item, count: n });
  }
  return parts;
}
function valueOf(item, recipes, tags, seen = new Set()) {
  if (seen.has(item)) return null;
  seen.add(item);
  if (Object.hasOwn(BASE_VALUE, item)) return BASE_VALUE[item];
  if (zeroScaffold(item)) return 0;
  const rec = recipes.get(item);
  if (rec) {
    let total = 0;
    for (const part of recipeIngredients(rec.json)) {
      if (part.tag) {
        const expanded = tags.get(part.tag) || [];
        const vals = expanded.map((i) => valueOf(i, recipes, tags, seen)).filter((v) => v != null);
        if (!vals.length) return null;
        total += Math.min(...vals) * (part.count || 1);
      } else {
        const v = valueOf(part.id, recipes, tags, seen);
        if (v == null) return null;
        total += v * (part.count || 1);
      }
    }
    return total;
  }
  return null; // 无配方且无基础估值 → 未知（如 glow_ink_sac）
}

// —— 模板扫描：只统计本体位置，不评估本体内物品价值。 ——
function scanTemplates(wda, candidateFolders) {
  const names = wda.names.filter((n) => /^data\/dungeons_arise\/structures\/[^/]+\/.+\.nbt$/.test(n));
  const templates = new Map(); // id -> {jigsawPools}
  const rows = { blocks: [], entities: [], related: [] };
  let allTemplates = 0, candidateTemplates = 0;
  for (const name of names) {
    const folder = name.split('/')[3];
    const isCandidate = candidateFolders.has(folder);
    const template = name.split('/').slice(4).join('/');
    allTemplates++;
    if (isCandidate) candidateTemplates++;
    const raw = readNbt(wda.read(name));
    const id = 'dungeons_arise:' + folder + '/' + template.slice(0, -4);
    const jigsawPools = [];
    for (const b of raw.blocks || []) {
      const st = raw.palette[b.state];
      assert(st, 'invalid palette in ' + template);
      if (st.Name === 'minecraft:jigsaw') jigsawPools.push(b.nbt.pool);
    }
    templates.set(id, { jigsawPools });
    // 方块本体：去重坐标，排除活塞头/移动活塞（无掉落）。
    const seen = new Set();
    for (const b of raw.blocks || []) {
      const st = raw.palette[b.state];
      const key = b.pos.join(',');
      if (seen.has(key)) continue;
      seen.add(key);
      if (NON_BODY_BLOCKS.has(st.Name)) continue;
      if (FIXTURE_BLOCKS.has(st.Name)) {
        const validItems = (b.nbt?.Items || []).filter((i) => !!i && typeof i.id === 'string' && i.id && i.id !== 'minecraft:air' && Number.isInteger(i.Count) && i.Count > 0);
        rows.blocks.push({
          folder, template: template.slice(0, -4), type: st.Name, pos: b.pos,
          properties: st.Properties || {},
          preloaded: validItems.length,
          candidate: isCandidate,
        });
      } else if (RELATED_CONVERTIBLE.has(st.Name)) {
        rows.related.push({ folder, template: template.slice(0, -4), type: st.Name, pos: b.pos, candidate: isCandidate });
      }
    }
    // 实体本体：每个实体是一条独立本体（同坐标叠放的框分别计）。
    for (const e of raw.entities || []) {
      const nbt = e.nbt || {};
      if (!FIXTURE_ENTITIES.has(nbt.id)) continue;
      const flag = (v) => v === 1 || v === true || v === '1' || v === 'true';
      const isItem = (i) => !!i && typeof i.id === 'string' && i.id && i.id !== 'minecraft:air';
      const hasItem = isItem(nbt.Item);
      const equipped = ['HandItems', 'ArmorItems'].reduce((n, k) =>
        n + (nbt[k] || []).filter(isItem).length, 0);
      rows.entities.push({
        folder, template: template.slice(0, -4), type: nbt.id, pos: e.pos,
        candidate: isCandidate,
        fixed: flag(nbt.Fixed), invulnerable: flag(nbt.Invulnerable), invisible: flag(nbt.Invisible),
        marker: flag(nbt.Marker), disabledSlots: nbt.DisabledSlots ?? 0,
        hasDisplayedItem: hasItem || equipped > 0,
      });
    }
  }
  return { rows, templates, allTemplates, candidateTemplates };
}

// —— 拼图互斥：同一 template_pool 的正权重元素互斥（每个拼图口选一个）。 ——
function loadPools(wda) {
  const pools = new Map();
  for (const n of wda.names) {
    if (!/^data\/dungeons_arise\/worldgen\/template_pool\/.*\.json$/.test(n)) continue;
    const id = 'dungeons_arise:' + n.slice('data/dungeons_arise/'.length).replace(/\.json$/, '');
    const body = JSON.parse(wda.read(n));
    pools.set(id, (body.elements || [])
      .filter((e) => e.weight > 0 && e.element && e.element.location)
      .map((e) => identifier(e.element.location)));
  }
  return pools;
}

let _cached = null;
function compute() {
  if (_cached) return _cached;
  const wda = pinnedJar('wda');
  const client = pinnedJar('client');
  assert.equal(wda.sha256, pins.wda);

  const candidates = sources.loadCandidates();
  const candidateFolders = new Set(candidates.map((c) => c.folder));
  assert.equal(candidates.length, 29, 'unexpected WDA candidate count');

  const scan = scanTemplates(wda, candidateFolders);
  const graph = sources.linkedTemplates(wda, candidates, scan.templates);
  assert.equal(scan.allTemplates, 819, 'template count drifted');

  const tools = toolTags(client);
  const recipes = loadRecipes(client);
  const tags = loadItemTags(client);
  const pools = loadPools(wda);

  // 每类本体的回收分类。
  const fixtures = {};
  for (const id of [...FIXTURE_BLOCKS, ...FIXTURE_ENTITIES]) {
    const kind = FIXTURE_BLOCKS.has(id) ? 'block' : 'entity';
    const short = id.slice('minecraft:'.length);
    let validTool = null, mineable = null, needsTier = null, dropsSelf = false, survivesExplosion = null;
    if (kind === 'block') {
      mineable = tools.mineable.get(id) || null;
      needsTier = tools.needs.get(id) || null;
      validTool = mineable === 'pickaxe' ? 'pickaxe' + (needsTier ? '（' + needsTier + ' 级起）' : '（任意等级）')
        : mineable ? mineable : '无需工具（徒手即掉）';
      const drop = blockDrop(client, id);
      dropsSelf = drop.drops.includes(id);
      survivesExplosion = drop.survivesExplosion;
      assert(dropsSelf, 'unexpected block drop for ' + id);
    } else {
      dropsSelf = true; // 实体被破坏后掉落自身（含内部物品），见模板 NBT 标志与待实测项
    }
    // 可拆解：是否存在把本体当输入、产出基础材料的配方/熔炼。反向/升级配方不算拆解。
    const consumedBy = [];
    for (const n of client.names) {
      if (!/^data\/minecraft\/recipes\/.*\.json$/.test(n)) continue;
      const j = JSON.parse(client.read(n));
      if (JSON.stringify(j).includes(id)) consumedBy.push(n.replace('data/minecraft/recipes/', '').replace('.json', ''));
    }
    const disassemblable = kind === 'block' && consumedBy.some((n) =>
      !n.startsWith(short) && !['sticky_piston', 'glow_item_frame', 'hopper_minecart'].includes(n));
    const rec = recipes.get(id);
    const ingredients = rec ? recipeIngredients(rec.json) : [];
    const baseValue = rec ? valueOf(id, recipes, tags) : (kind === 'entity' ? 0 : null);
    fixtures[id] = {
      kind, validTool, mineable, needsTier, dropsSelf, survivesExplosion,
      consumedBy, disassemblable,
      ingredients: ingredients.map((p) => p.tag ? { tag: p.tag } : { id: p.id, count: p.count }),
      baseValue,
    };
  }

  // 位置归属：linked = 该模板能从候选池引用（不保证实际放置）。
  const linkedOf = (folder, template) =>
    graph.byFile.has('dungeons_arise:' + folder + '/' + template);
  const countPositions = (list) => {
    const out = {};
    for (const r of list) {
      const linked = linkedOf(r.folder, r.template);
      const key = r.type;
      out[key] = out[key] || { total: 0, candidate: 0, linked: 0 };
      out[key].total++;
      if (r.candidate) out[key].candidate++;
      if (linked) out[key].linked++;
    }
    return out;
  };
  const blockCounts = countPositions(scan.rows.blocks);
  const entityCounts = countPositions(scan.rows.entities);
  const relatedCounts = countPositions(scan.rows.related);

  // 实体掉落条件标志汇总（fixed/invulnerable 会阻止掉落，invisible 仅外观）。
  const entityFlags = {};
  for (const r of scan.rows.entities) {
    const e = entityFlags[r.type] || (entityFlags[r.type] = { fixed: 0, invulnerable: 0, invisible: 0, marker: 0, withItem: 0 });
    if (r.fixed) e.fixed++;
    if (r.invulnerable) e.invulnerable++;
    if (r.invisible) e.invisible++;
    if (r.marker) e.marker++;
    if (r.hasDisplayedItem) e.withItem++;
  }

  // 按建筑与拼片聚合（拼片即模板）。
  const byBuilding = {};
  for (const r of [...scan.rows.blocks, ...scan.rows.entities]) {
    const b = byBuilding[r.folder] || (byBuilding[r.folder] = { candidate: r.candidate, blocks: {}, entities: {} });
    const bucket = FIXTURE_BLOCKS.has(r.type) ? 'blocks' : 'entities';
    b[bucket][r.type] = (b[bucket][r.type] || 0) + 1;
  }
  const byPiece = [];
  {
    const agg = new Map();
    const add = (r) => {
      const key = r.folder + '/' + r.template;
      if (!agg.has(key)) agg.set(key, { folder: r.folder, template: r.template, candidate: r.candidate,
        linked: linkedOf(r.folder, r.template), blocks: {}, entities: {}, preloadedContainers: 0, displayEntities: 0 });
      const e = agg.get(key);
      if (FIXTURE_BLOCKS.has(r.type)) { e.blocks[r.type] = (e.blocks[r.type] || 0) + 1; if (r.preloaded) e.preloadedContainers++; }
      else { e.entities[r.type] = (e.entities[r.type] || 0) + 1; if (r.hasDisplayedItem) e.displayEntities++; }
    };
    for (const r of scan.rows.blocks) add(r);
    for (const r of scan.rows.entities) add(r);
    byPiece.push(...agg.values());
    byPiece.sort((a, b) => {
      const n = (x) => Object.values(x.blocks).reduce((s, v) => s + v, 0) + Object.values(x.entities).reduce((s, v) => s + v, 0);
      return n(b) - n(a) || a.folder.localeCompare(b.folder) || a.template.localeCompare(b.template);
    });
  }

  // 互斥拼片组：同一池内有多个含本体的元素时，标注为互斥，不得直接相加。
  const fixtureTemplates = new Set(scan.rows.blocks.map((r) => r.folder + '/' + r.template)
    .concat(scan.rows.entities.map((r) => r.folder + '/' + r.template)));
  const mutuallyExclusivePools = [];
  for (const [pool, els] of pools) {
    const bearing = els.filter((loc) => fixtureTemplates.has(loc.replace('dungeons_arise:', '')));
    if (bearing.length > 1) mutuallyExclusivePools.push({ pool, alternatives: bearing.sort() });
  }
  mutuallyExclusivePools.sort((a, b) => a.pool.localeCompare(b.pool));

  // 重复计价风险：本体 vs 内装物品 / 材料方块 / 活塞头。
  const groupByFolder = (list) => {
    const m = {};
    for (const r of list) { const k = r.folder + '|' + r.type; m[k] = (m[k] || 0) + 1; }
    return m;
  };
  const doubleCount = {
    preloadedContainers: scan.rows.blocks.filter((r) => r.preloaded > 0).map((r) => ({
      folder: r.folder, template: r.template, type: r.type, pos: r.pos, preloaded: r.preloaded,
    })),
    displayEntities: groupByFolder(scan.rows.entities.filter((r) => r.hasDisplayedItem)),
    displayEntityCount: scan.rows.entities.filter((r) => r.hasDisplayedItem).length,
    pistonHeadExcluded: (() => {
      let n = 0;
      for (const name of wda.names) {
        if (!/^data\/dungeons_arise\/structures\/[^/]+\/.+\.nbt$/.test(name)) continue;
        const raw = readNbt(wda.read(name));
        n += (raw.blocks || []).filter((b) => NON_BODY_BLOCKS.has(raw.palette[b.state]?.Name)).length;
      }
      return n;
    })(),
    relatedConvertible: groupByFolder(scan.rows.related),
    relatedConvertibleCount: scan.rows.related.length,
    note: '本体与内装物品分属两个维度：内装物品由 Codex/展示槽结算，本体只按“节省制作成本”评估，两者不叠加为同一份回收物。',
  };

  // 结构材料结算边界：10 类本体不在 StructureMaterials.Kind 枚举中（红石组件明确不替换）。
  const materialsSrc = fs.readFileSync(path.join(__dirname, '../bridge/src/main/java/dev/expedition/bridge/domain/StructureMaterials.java'), 'utf8');
  const stripped = materialsSrc.replace(/\/\*[\s\S]*?\*\/|\/\/[^\n]*/g, '').replace(/\s+/g, '');
  assert(![...FIXTURE_BLOCKS].some((id) => stripped.includes('"' + id.slice('minecraft:'.length) + '"')),
    'fixture block unexpectedly charged in StructureMaterials.Kind');
  assert(materialsSrc.includes('redstone component'), 'StructureMaterials redstone exclusion drifted');

  const result = {
    schema: 2,
    date: '2026-12-20',
    base: '21088aa',
    sha256: { wda: wda.sha256, client: client.sha256 },
    coverage: {
      allTemplates: scan.allTemplates,
      candidateFolders: candidates.length,
      candidateTemplates: scan.candidateTemplates,
      linkedTemplates: graph.byFile.size,
      otherTemplates: scan.allTemplates - scan.candidateTemplates,
      actualGeneration: 'unknown-offline',
      note: 'linkedTemplates 是正权重引用计数，不等于实际放置；互斥拼片与重复装配进一步压低实放数量。',
    },
    fixtures,
    counts: { blocks: blockCounts, entities: entityCounts, relatedConvertible: relatedCounts },
    entityFlags,
    byBuilding: Object.fromEntries(Object.entries(byBuilding).sort()),
    byPiece,
    mutuallyExclusivePools,
    doubleCount,
    notes: {
      scope: '只评估本体，不给内装物品/药水定价。本体不可逆拆解回原料（无熔炼/反向配方），回收价值 = 避免的合成成本。',
      protected: 'WDA 候选建筑的本体不在 ProtectedBlocks（保护仅覆盖原生房间出入口/支撑与重型机关房组件），可自由拆除。',
      pendingField: '实体掉落条件与桥接接纳/展示替换为运行行为，静态 NBT 标志不足以证明实机掉落；方块掉落已由掉落表锁定。',
      tool: '漏斗/发射器/投掷器/活塞/黏性活塞/观察者需镐（任意等级）；比较器徒手即掉；展示框/盔甲架为实体，击打即掉。',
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
  files, pins, pinnedJar, FIXTURE_BLOCKS, FIXTURE_ENTITIES, NON_BODY_BLOCKS, RELATED_CONVERTIBLE,
  BASE_VALUE, ZERO, toolTags, blockDrop, loadRecipes, loadItemTags, recipeIngredients, valueOf,
  scanTemplates, loadPools, compute, main,
};
if (require.main === module) {
  const args = process.argv.slice(2);
  assert(!args.length || (args.length === 1 && args[0] === '--write'), 'Usage: node audit.cjs [--write]');
  const result = main({ write: !!args.length });
  if (!args.length) {
    assert.deepEqual(result, JSON.parse(fs.readFileSync(OUT, 'utf8')), 'Fixture audit drift');
    console.log('Verified B4 fixture-body recycling audit');
  } else {
    console.log('Wrote results.json');
  }
  const total = Object.values(result.counts.blocks).reduce((s, v) => s + v.total, 0)
    + Object.values(result.counts.entities).reduce((s, v) => s + v.total, 0);
  console.log('fixture bodies', total, 'blocks', Object.keys(result.counts.blocks).length,
    'entities', Object.keys(result.counts.entities).length,
    'mutuallyExclusivePools', result.mutuallyExclusivePools.length,
    'pistonHeadExcluded', result.doubleCount.pistonHeadExcluded);
}
