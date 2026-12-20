'use strict';
// B4 · 展示架与机关本体的离线回收审查。
//
// 范围：只审查“本体”本身——普通展示框、发光展示框、盔甲架（实体）与
// 漏斗、发射器、投掷器、活塞、黏性活塞、比较器、观察者（方块）。
// 本体与预装内容分开，仅核对既有槽位。按候选目录、拼图引用和总库分别统计。
// 方块速度标签和正确工具要求分开。配方投入不计作回收收入。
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
// 活塞头与移动中的活塞：无掉落表，不是独立可回收本体。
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

// —— 挖掘速度标签与等级：从 client.jar 的 mineable/needs 标签推导。 ——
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

// These pinned tables all have exactly one roll. Refuse conditional alternatives or extra drops.
function blockDrop(client, id) {
  const [ns, name] = id.split(':');
  const p = `data/${ns}/loot_tables/blocks/${name}.json`;
  if (!client.names.includes(p)) return {hasTable:false,drops:[],survivesExplosion:null};
  const table = JSON.parse(client.read(p));
  assert.equal(table.type,'minecraft:block');
  assert(!table.functions);
  const entry = {type:'minecraft:item',name:id};
  if (table.pools[0].entries[0].functions) entry.functions = [{function:'minecraft:copy_name',source:'block_entity'}];
  assert.deepEqual(table.pools,[{rolls:1,bonus_rolls:0,conditions:[{condition:'minecraft:survives_explosion'}],entries:[entry]}]);
  return {hasTable:true,drops:[id],survivesExplosion:true};
}

// Join exact slots against both B4 snapshots and the hopper study. A loaded carrier
// and its contents have distinct identities. No ledger debit is made here.
const oldDisplays = require('../loot-budget/displays/sites.json');
const contents = require('../loot-budget/contents/results.json');
const hopper = require('../loot-hopper-review/results.json');
const {itemStack} = require('../loot-hopper-review/audit.cjs');
const {collect,order} = require('../loot-budget/contents/sources.cjs');
const {verifyDrops,reviewRecipes} = require('./evidence.cjs');
const key = (...parts) => JSON.stringify(parts);
const fileOf = r => r.folder + '/' + r.template;
const physical = r => key(fileOf(r),r.pos);
const sourceID = r => 'dungeons_arise:' + fileOf(r);
function reconcile(rows, current = contents, previous = oldDisplays, inventory = hopper.preloadedContainers) {
  const existing = new Map(), seen = new Set(), preloaded = new Map();
  const put = (file,index,pos,carrier,slot,id,count) => {
    const k = key(file,index ?? pos,slot);
    assert(!existing.has(k),'duplicate accounting slot ' + k);
    existing.set(k, {pos,carrier,id,count});
  };
  for (const s of previous.slots) put(fileOf(s),s.index,s.pos,s.entity,s.origin,s.item,1);
  for (const p of current.pieces) for (const s of p.slots) {
    const c = current.catalog[s.code];
    assert.equal(c.source, s.index == null ? 'inventory' : 'display');
    put(p.template,s.index,s.pos,s.carrier,s.slot,c.id,s.count);
  }
  for (const r of inventory) {
    const k = physical({...r,template:r.template.replace(/\.nbt$/,'')});
    assert(!preloaded.has(k),'duplicate inventory carrier');
    preloaded.set(k,r);
  }
  const display = {carriers:0, slots:0}, stock = {carriers:0, slots:0, units:0};
  for (const r of [...rows.blocks,...rows.entities]) {
    const file = fileOf(r), body = key(file,r.index ?? r.pos);
    assert(!seen.has(body),'duplicate fixture body ' + body);
    seen.add(body);
    if (!r.linked || !r.slots.length) continue;
    if (r.index == null) {
      const inv = preloaded.get(body);
      assert(inv && inv.type === r.type, 'inventory holder mismatch ' + body);
      assert.deepEqual(JSON.parse(JSON.stringify(r.slots.map(s=>itemStack(s.stack)))),inv.items);
      preloaded.delete(body);
      stock.carriers++;
      stock.slots += r.slots.length;
      for (const s of r.slots) stock.units += s.stack.Count;
    } else {
      display.carriers++;
      display.slots += r.slots.length;
    }
    for (const {slot,stack} of r.slots) {
      const k = key(file,r.index ?? r.pos,slot);
      assert.deepEqual(existing.get(k),{pos:r.pos,carrier:r.type,id:stack.id,count:stack.Count}, 'slot mismatch ' + k);
      existing.delete(k);
    }
  }
  assert.equal(existing.size,0,'accounting slots without a carrier');
  assert.equal(preloaded.size,0,'inventory sites without a carrier');
  return {display,inventory:stock,liveDebit36:0};
}

function reviewMaterials(rows) {
  // The enum generates its item IDs from constant names, not quoted recipe inputs.
  const source = fs.readFileSync(path.join(__dirname,
    '../bridge/src/main/java/dev/expedition/bridge/domain/StructureMaterials.java'),'utf8');
  const body = source.split('enum Kind {')[1].split(';')[0];
  const kinds = [...body.matchAll(/\b([A-Z_]+)\s*\(/g)].map(m=>'minecraft:'+m[1].toLowerCase()).sort();
  assert.deepEqual(kinds, [...Object.keys(substitution.MATERIAL_BLOCKS),'minecraft:redstone_block'].sort());
  assert.match(body,/REDSTONE_BLOCK\("expedition_bridge:temple_power","redstone",9\)/);
  for (const id of FIXTURE_BLOCKS) assert(!kinds.includes(id));
  const materials = require('../loot-static-sources-review/results.json').recoverableBlocks;
  const fixtures = new Map([...rows.blocks,...rows.related].filter(r=>r.linked).map(r=>[physical(r),r.type]));
  const reference = r => ({...r,template:r.template.replace(/\.nbt$/,'')});
  const keys = new Set();
  for (const r of materials) {
    const k = physical(reference(r));
    assert(!keys.has(k) && !fixtures.has(k) && kinds.includes(r.block), k);
    keys.add(k);
  }
  const nearby = require('../loot-material-substitution-review/results.json').adjacentCandidates;
  const adjacent = [];
  for (const r of nearby) {
    const site = reference(r);
    assert(keys.has(physical(site)));
    for (const n of r.adjacent) {
      if (!FIXTURE_BLOCKS.has(n.id) && !RELATED_CONVERTIBLE.has(n.id)) continue;
      assert.equal(fixtures.get(physical({...site,pos:n.pos})),n.id);
      assert.equal(n.pos.reduce((s,x,i)=>s+Math.abs(x-r.pos[i]),0),1);
      adjacent.push({file:fileOf(site),material:r.block,at:r.pos,fixture:n.id,pos:n.pos});
    }
  }
  return {materialsChecked:keys.size, overlappingSites:0, adjacent};
}

function scanTemplates(wda, candidateFolders) {
  const names = wda.names.filter(n=>/^data\/dungeons_arise\/structures\/[^/]+\/.+\.nbt$/.test(n)).sort();
  const lampPairs = [];
  const templates = new Map(), rows = {blocks:[], entities:[], related:[]};
  let candidateTemplates = 0, excluded = 0, allPreloaded = 0;
  for (const name of names) {
    const [,folder,template] = /^data\/dungeons_arise\/structures\/([^/]+)\/(.+)\.nbt$/.exec(name);
    const candidate = candidateFolders.has(folder);
    if (candidate) candidateTemplates++;
    const base = {folder,template,candidate};
    const raw = readNbt(wda.read(name)), jigsawPools = [], seen = new Set(), lamps = new Set(), power = [];
    for (const b of raw.blocks) {
      const st = raw.palette[b.state];
      if (st.Name === 'minecraft:redstone_lamp') lamps.add(key(...b.pos));
      if (st.Name === 'minecraft:redstone_block') power.push(b.pos);
      if (st.Name === 'minecraft:jigsaw') jigsawPools.push(identifier(b.nbt.pool));
      if (NON_BODY_BLOCKS.has(st.Name)) excluded++;
      if (b.nbt?.Items?.length) allPreloaded++;
      if (!FIXTURE_BLOCKS.has(st.Name) && !RELATED_CONVERTIBLE.has(st.Name)) continue;
      const pos = b.pos.join(',');
      assert(!seen.has(pos),'duplicate fixture site ' + name + ' ' + pos);
      seen.add(pos);
      const row = {...base,type:st.Name,pos:b.pos};
      if (RELATED_CONVERTIBLE.has(st.Name)) rows.related.push(row);
      else {
        const slots = (b.nbt?.Items ?? []).map(stack=>({slot:stack.Slot,stack}));
        assert(!slots.length || !b.nbt.LootTable, 'mixed preloaded inventory');
        rows.blocks.push({...row,slots});
      }
    }
    if (power.length) {
      const adjacent = new Set();
      let pairs = 0, sources = 0;
      for (const pos of power) {
        const before = pairs;
        for (const axis of [0,1,2]) for (const delta of [-1,1]) {
          const p = pos.slice();
          p[axis] += delta;
          if (lamps.has(key(...p))) { pairs++; adjacent.add(key(...p)); }
        }
        if (pairs > before) sources++;
      }
      lampPairs.push({file:fileOf(base),blocks:power.length,sources,lamps:adjacent.size,pairs});
    }
    templates.set(sourceID(base), {jigsawPools});
    for (const [index,e] of (raw.entities || []).entries()) {
      const n = e.nbt;
      if (!FIXTURE_ENTITIES.has(n.id)) continue;
      const slots = [];
      collect(n,index,e.pos,slots);
      rows.entities.push({...base,type:n.id,pos:e.pos,index,slots,fixed:!!n.Fixed,
        invulnerable:!!n.Invulnerable,invisible:!!n.Invisible,marker:!!n.Marker,disabledSlots:n.DisabledSlots ?? 0});
    }
  }
  return {rows,lampPairs,templates,excluded,allPreloaded,allTemplates:names.length,candidateTemplates};
}

// One draw applies to one connector. Multiple connectors can target the same pool.
function reviewPools(wda, templates, pieces) {
  const root = 'data/dungeons_arise/worldgen/', prefix = root+'template_pool/';
  const aliases = require('../audit/wda-alias-audit.json');
  const id = k => 'dungeons_arise:' + k.replace(/^(worldgen\/template_pool|structures)\//,'').replace(/\.(json|nbt)$/,'');
  const mappings = [...aliases.aliases,...aliases.substitutions];
  function resolve(k, isPool) {
    const row = mappings.find(r => (r.pool === true) === isPool && id(r.missing) === k);
    return row ? id(row.source) : k;
  }
  const pools = [], files = new Set(pieces.map(sourceID));
  for (const n of wda.names.filter(n=>n.startsWith(prefix) && n.endsWith('.json')).sort()) {
    const pool = 'dungeons_arise:'+n.slice(prefix.length,-5);
    const data = JSON.parse(wda.read(n));
    const positive = data.elements.filter(e=>e.weight>0);
    const bearing = positive.filter(e=>e.element.location && files.has(resolve(identifier(e.element.location),false)))
      .map(e=>({template:resolve(identifier(e.element.location),false),weight:e.weight}));
    if (bearing.length) pools.push({pool,positiveEntries:positive.length,
      totalWeight:positive.reduce((s,e)=>s+e.weight,0),bearing});
  }
  const start = JSON.parse(wda.read(root+'structure/mechanical_nest.json')).start_pool;
  const first = pools.find(r=>r.pool === start);
  assert(first && first.positiveEntries===1 && first.bearing.length===1);
  const entry = first.bearing[0].template, connectors = {};
  for (const k of templates.get(entry).jigsawPools) {
    const pool = resolve(k,true);
    connectors[pool] = (connectors[pool]||0)+1;
  }
  return {pools,nest:{start,entry,connectors}};
}


let cached;
function compute() {
  if (cached) return cached;
  const wda = pinnedJar('wda'), client = pinnedJar('client'), candidates = sources.loadCandidates();
  for (const pin of [oldDisplays.wda,contents.wda,hopper.sha256.wda]) assert.equal(wda.sha256,pin);
  const scan = scanTemplates(wda,new Set(candidates.map(c=>c.folder)));
  const {byFile} = sources.linkedTemplates(wda,candidates,scan.templates);
  const {rows} = scan;
  for (const list of Object.values(rows)) for (const r of list) r.linked = byFile.has(sourceID(r));
  assert.equal(scan.allPreloaded,hopper.coverage.allPreloaded);
  const tools = toolTags(client);
  const blocks = [...FIXTURE_BLOCKS,...RELATED_CONVERTIBLE];
  const {pins:classes,toolRequired} = verifyDrops(blocks);
  const {info:fixtures,rates,sha256,redstonePerBlock} = reviewRecipes(client,[...blocks,...FIXTURE_ENTITIES]);
  for (const [id,f] of Object.entries(fixtures)) {
    if (FIXTURE_ENTITIES.has(id)) {
      f.kind = 'entity';
      f.dropPath = id === 'minecraft:armor_stand' ? 'conditional-player-break' : 'conditional-frame-break';
      continue;
    }
    const drop = blockDrop(client,id);
    assert.deepEqual(drop,{hasTable:true,drops:[id],survivesExplosion:true});
    Object.assign(f,{kind:'block',mineable:tools.mineable.get(id)??null,needsTier:tools.needs.get(id)??null,
      toolRequired:toolRequired[id],dropPath:'conditional-block-table',survivesExplosion:drop.survivesExplosion});
  }
  for (const id of NON_BODY_BLOCKS) assert(!blockDrop(client,id).hasTable);
  const countPositions = list => {
    const out = {};
    for (const r of list) {
      const x = out[r.type] ??= {total:0,candidate:0,linked:0};
      x.total++;
      if (r.candidate) x.candidate++;
      if (r.linked) x.linked++;
    }
    return out;
  };
  const entityFlags = {};
  for (const r of rows.entities) {
    const x = entityFlags[r.type] ??= {fixed:0,invulnerable:0,invisible:0,marker:0,disabledSlots:0,withItem:0};
    for (const k of ['fixed','invulnerable','invisible','marker','disabledSlots']) if (r[k]) x[k]++;
    if (r.slots.length) x.withItem++;
  }
  const pieces = new Map(), byFolder = {};
  const preloadedContainers = [];
  for (const [bucket,list] of Object.entries(rows)) for (const r of list) {
    const {folder,template,candidate,linked,type} = r;
    const init = () => ({candidate,blocks:{},entities:{},related:{}});
    if (!pieces.has(fileOf(r))) pieces.set(fileOf(r),{folder,template,linked,...init(),
      preloadedContainers:0,displayEntities:0,blockRecipePoints:0,redstoneUnits:0});
    const p = pieces.get(fileOf(r)), directory = byFolder[folder] ??= init();
    for (const row of [p,directory]) row[bucket][type] = (row[bucket][type] || 0)+1;
    if (bucket==='related') p.redstoneUnits += redstonePerBlock;
    if (bucket==='entities' && r.slots.length) p.displayEntities++;
    if (bucket==='blocks') {
      assert(fixtures[type].recipePoints > 0);
      p.blockRecipePoints += fixtures[type].recipePoints;
      if (r.slots.length) {
        p.preloadedContainers++;
        preloadedContainers.push({folder,template,type,pos:r.pos,linked,slots:r.slots.length});
      }
    }
  }
  const byPiece = [...pieces.values()].sort((a,b)=>b.blockRecipePoints-a.blockRecipePoints || order(fileOf(a),fileOf(b)));
  const related = countPositions(rows.related)['minecraft:redstone_block'];
  const linkedRedstone = related.linked * redstonePerBlock;
  const result = {
    schema:3,date:'2026-12-20',base:'21088aa',sha256:{wda:wda.sha256,...sha256},classes,
    coverage:{allTemplates:scan.allTemplates,candidateFolders:candidates.length,candidateTemplates:scan.candidateTemplates,
      linkedTemplates:byFile.size,otherTemplates:scan.allTemplates-scan.candidateTemplates,actualGeneration:'unknown-offline'},
    counts:{blocks:countPositions(rows.blocks),entities:countPositions(rows.entities),relatedConvertible:countPositions(rows.related)},
    entityFlags,fixtures,rates,byFolder,byPiece,
    ...reviewPools(wda,scan.templates,byPiece),
    doubleCount:{preloadedContainers,allInventorySites:scan.allPreloaded,pistonHeadExcluded:scan.excluded,
      ...reconcile(rows),...reviewMaterials(rows)},
    redstone:{redstonePerBlock,lampPairs:scan.lampPairs.map(x=>({...x,linked:byFile.has('dungeons_arise:'+x.file)})),
      linkedUnitsOnce:linkedRedstone,pointsOnce:linkedRedstone*rates['minecraft:redstone']},
    notes:{
      scope:'按模板各一次核对。单个接口一次选取，同池可复用。没有实放概率或整栋上限。',
      pricing:'recipePoints 为原版配方投入参考，不作拆料收入，不写入原有 economicPoints。未知价格保留 null。',
      inputs:'directInputsOf 只记录所列原件内已检查字段中的精确物品输入，不覆盖动态配方、标签替代、脚本或实机回收。',
      protection:'实际放置、位置保护、破坏方式、游戏规则和事件共同影响能否回收。'
    }
  };
  cached = result;
  return result;
}
function main({ write = false } = {}) {
  const result = compute();
  if (write) fs.writeFileSync(OUT, JSON.stringify(result, null, 2) + '\n');
  return result;
}

module.exports = {
  files, pins, pinnedJar, FIXTURE_BLOCKS, FIXTURE_ENTITIES, NON_BODY_BLOCKS, RELATED_CONVERTIBLE,
  toolTags, blockDrop, scanTemplates, reconcile, compute, main,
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
    'bearingPools', result.pools.length,
    'pistonHeadExcluded', result.doubleCount.pistonHeadExcluded);
}
