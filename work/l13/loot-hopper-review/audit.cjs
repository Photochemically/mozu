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
const { readNbt } = require('../audit-lib.cjs');

const OUT = path.join(__dirname, 'results.json');
const sources = require('../loot-static-sources-review/audit.cjs');
const prior = require('../loot-static-sources-review/results.json');
const substitutions = require('../loot-material-substitution-review/results.json');
const { files: FILES, pins: PINS, pinnedJar, loadCandidates, countOf, classifyReward: classify } = sources;
const rates = require('../bridge/src/main/resources/b4/settlement-v1.json');
const tiers = require('../bridge/src/main/resources/b4/tiers-v1.json');

// 本审查只关心的两个原件模板（其余预装容器作为“漏项”旁证一并扫描）。
const FOCUS_TEMPLATES = new Set([
  'data/dungeons_arise/structures/illager_windmill/illager_windmill_part_0.nbt',
  'data/dungeons_arise/structures/small_blimp/small_blimp_part_0.nbt',
]);

const CONTAINER_TYPES = new Set([...sources.TRACKED_BLOCKS, ...sources.UNSETTLED_CONTAINER_BLOCKS]);
const container = id => CONTAINER_TYPES.has(id) || id?.endsWith('_shulker_box');
const isHighValue = id => tiers.restricted.includes(id) || sources.isReward(id, classify(id));
const key = p => p.join(',');
function flag(value) {
  if (value === undefined) return undefined;
  assert(value === 'true' || value === 'false','invalid stored boolean');
  return value === 'true';
}
function offset(p, facing, sign = 1) {
  const dir = FACING_VEC[facing];
  assert(dir, 'missing or unknown direction');
  return p.map((v, i) => v + sign * dir[i]);
}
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

// 单模板块表：pos -> {name, properties, nbt}。
function blockMap(raw) {
  const map = new Map();
  for (const b of raw.blocks || []) {
    const st = raw.palette[b.state];
    assert(st, 'invalid palette index');
    assert(!map.has(key(b.pos)), 'duplicate block position');
    map.set(b.pos.join(','), { name: st.Name, properties: st.Properties || {}, nbt: b.nbt || {} });
  }
  return map;
}

// 沿漏斗朝向追踪物品输出链（只读）。返回链上每一步与终点结论。
// 只跟随推出方向。是否结算还要求匹配表、签名和账本。拼片缺失位置保留未知。
function traceHopperChain(map, startPos) {
  const chain = [];
  const seen = new Set();
  let pos = startPos;
  while (true) {
    const key = pos.join(',');
    if (seen.has(key)) { chain.push({ pos, loop: true }); break; }
    seen.add(key);
    const cell = map.get(key);
    if (!cell || cell.name==='minecraft:structure_void' || cell.name==='minecraft:jigsaw') { chain.push({ pos, terminal: 'absent' }); break; }
    if (cell.name === 'minecraft:hopper') {
      chain.push({ pos, type: 'hopper', facing: cell.properties.facing, enabled: flag(cell.properties.enabled) });
      assert.notEqual(cell.properties.facing, 'up', 'upward hopper');
      pos = offset(pos, cell.properties.facing);
      continue;
    }
    if (container(cell.name)) {
      chain.push({ pos, type: cell.name.replace('minecraft:', ''), facing: cell.properties.facing });
      break;
    }
    chain.push({ pos, type: cell.name.replace('minecraft:', ''), terminal: 'non-container' });
    break;
  }
  const last = chain[chain.length - 1];
  const hasBoxOnPushPath = chain.some(s => sources.TRACKED_BLOCKS.has('minecraft:' + s.type));
  const terminalKind = last && !last.loop
    ? (last.terminal === 'absent' ? 'unknown' : last.terminal === 'non-container' ? 'dead-end' : last.type)
    : 'loop';
  return { chain, hasBoxOnPushPath, terminalKind };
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
      lit: flag(cell.properties.lit), power: cell.properties.power, powered: flag(cell.properties.powered),
      mode: cell.properties.mode, facing: cell.properties.facing,
    });
  }
  return out;
}


// 记录候选通道，不模拟供电、冷却、Forge 物品能力或玩家改造。
// 推入、从正上方拉取、发射器抛出后的可能吸入分别记边，不把锁定误当作永久隔离。
function routes(map) {
  const edges = [];
  const edge = (from, to, kind) => edges.push({from, to, kind});
  for (const [k, cell] of map) {
    const p = k.split(',').map(Number);
    if (cell.name === 'minecraft:hopper') {
      const out = offset(p, cell.properties.facing);
      if (container(map.get(key(out))?.name)) edge(p, out, 'push');
      const up = offset(p, 'up');
      if (container(map.get(key(up))?.name)) edge(up, p, 'pull-from-above');
    }
    if (cell.name === 'minecraft:dispenser' || cell.name === 'minecraft:dropper') {
      const out = offset(p, cell.properties.facing);
      const target = map.get(key(out))?.name;
      if (cell.name === 'minecraft:dropper' && container(target)) edge(p, out, 'dropper-insert');
      else if (target === 'minecraft:hopper') edge(p, out, 'possible-item-entity');
    }
  }
  return edges;
}

// 弱连通分量把所有潜在输入也包含在内。连通不能证明物品实际可达。
function paths(edges, start) {
  const connected = new Set([key(start)]);
  let size;
  do {
    size = connected.size;
    for (const e of edges) {
      if (connected.has(key(e.from)) || connected.has(key(e.to))) {
        connected.add(key(e.from));
        connected.add(key(e.to));
      }
    }
  } while (size !== connected.size);
  return { connected, edges:edges.filter(e => connected.has(key(e.from))) };
}
function comparators(map, connected) {
  const out = [];
  for (const [k, c] of map) {
    if (c.name !== 'minecraft:comparator') continue;
    const pos = k.split(',').map(Number), { facing, mode, powered } = c.properties;
    const input = offset(pos, facing), output = offset(pos, facing, -1);
    if (!connected.has(key(input))) continue;
    const read = map.get(key(input));
    out.push({pos, facing, mode, powered:flag(powered), storedSignal:c.nbt.OutputSignal,
      input, inputType:read.name, inputSlots:read.nbt.Items?.filter(countOf).map(s=>s.Slot),
      output, outputType:map.get(key(output))?.name});
  }
  return out;
}
function examine(map, row) {
  const push = traceHopperChain(map, row.pos);
  const network = paths(routes(map), row.pos);
  const nodes = [...network.connected].sort().map(k => {
    const pos = k.split(',').map(Number), cell = map.get(k);
    const { facing, enabled, triggered } = cell.properties;
    return {pos, type:cell.name, facing, enabled:flag(enabled), triggered:flag(triggered), above:map.get(key(offset(pos,'up')))?.name,
      below:map.get(key(offset(pos,'down')))?.name,
      adjacentRedstone:adjacentRedstone(map,pos)};
  });
  return { ...row, outputChain:push.chain, terminalKind:push.terminalKind,
    hasBoxOnPushPath:push.hasBoxOnPushPath, nodes, transfers:network.edges,
    comparators:comparators(map,network.connected) };
}
function cluster(map, diamond) {
  const ironPos = [24,10,18];
  assert.equal(map.get(key(ironPos))?.name,'minecraft:iron_block');
  const edges = routes(map), network = paths(edges,diamond);
  const hoppers = ['north','south','west','east'].map(dir => {
    const pos = offset(ironPos,dir), cell = map.get(key(pos));
    assert.equal(cell?.name,'minecraft:hopper');
    const {facing,enabled} = cell.properties;
    return {pos, dir, facing, enabled:flag(enabled), above:map.get(key(offset(pos,'up')))?.name,
      outgoingOrIncoming:edges.filter(e=>key(e.from)===key(pos)||key(e.to)===key(pos))};
  });
  return {ironPos,hoppers,
    allFaceInward:hoppers.every(h=>key(offset(h.pos,h.facing))===key(ironPos)),
    diamondConnectedToIronHoppers:hoppers.some(h=>network.connected.has(key(h.pos)))};
}

function itemStack(it) {
  assert(countOf(it) && Number.isInteger(it.Slot) && it.Slot>=0, 'unexpected preloaded slot');
  const tag = it.tag || {};
  const effects = tag.CustomPotionEffects?.map(e=>({id:e.Id, duration:e.Duration, amplifier:e.Amplifier}));
  const rate = rates.items[it.id] ?? tiers.items[it.id];
  return {slot:it.Slot, id:it.id, count:it.Count, potion:tag.Potion, effects,
    extraKeys:Object.keys(tag).filter(k=>!['Potion','CustomPotionEffects'].includes(k)).sort(),
    rate36:rate?.group && rate.group!=='other' ? rate.cost : null};
}
function scanPreloadedContainers(jar, candidates) {
  const folders = new Set(candidates.map(c=>c.folder)), templates = new Map(), rows = [];
  let candidateTemplates=0;
  const names=jar.names.filter(n=>n.startsWith('data/dungeons_arise/structures/')&&n.endsWith('.nbt')).sort();
  for (const name of names) {
    const folder=name.split('/')[3], template=name.split('/').slice(4).join('/');
    const inside=folders.has(folder), raw=readNbt(jar.read(name));
    if (inside) candidateTemplates++;
    const id='dungeons_arise:'+folder+'/'+template.slice(0,-4);
    const jigsawPools=[];
    templates.set(id,{jigsawPools});
    for (const b of raw.blocks) {
      const st=raw.palette[b.state];
      assert(st,'unknown palette entry');
      if (st.Name==='minecraft:jigsaw') jigsawPools.push(b.nbt.pool);
      if (!b.nbt?.Items?.length) continue;
      // Inspect Items before testing the type so a new container cannot disappear from the audit.
      assert(container(st.Name),'review new preloaded block '+st.Name);
      const items=b.nbt.Items.map(itemStack);
      assert.equal(new Set(items.map(s=>s.slot)).size,items.length,'duplicate slot');
      rows.push({folder,template,type:st.Name,pos:b.pos,facing:st.Properties?.facing,
        enabled:flag(st.Properties?.enabled),lootTable:b.nbt.LootTable,items});
    }
  }
  const graph=sources.linkedTemplates(jar,candidates,templates);
  assert.deepEqual(graph.stats,prior.graph,'template pool drift');
  const containers=[],unlinked=[];
  for(const row of rows) {
    const linked = graph.byFile.get('dungeons_arise:'+row.folder+'/'+row.template.slice(0,-4))||[];
    (linked.length ? containers : unlinked).push({...row,linked});
  }
  return {totalTemplates:names.length,candidateTemplates,linkedTemplates:graph.byFile.size,
    totalPreloaded:rows.length,containers,unlinked};
}
function keyForReward(r) {
  return JSON.stringify([r.folder,r.template,r.type,r.pos,r.item,r.slot,r.count]);
}
function compareRewards(containers, baseline) {
  const highValue=[],needsReview=[];
  for(const c of containers)for(const it of c.items) {
    const row={folder:c.folder,template:c.template,type:c.type,pos:c.pos,item:it.id,slot:it.slot,count:it.count};
    if(isHighValue(it.id)) highValue.push(row);
    if(it.rate36==null || it.potion || it.effects || it.extraKeys.length)needsReview.push(row);
  }
  const known=new Set(baseline.map(keyForReward));
  return {highValue,needsReview,added:highValue.filter(row=>!known.has(keyForReward(row)))};
}

function compute() {
  const wda = pinnedJar('wda');
  assert.equal(wda.sha256,prior.sha256.wda);
  assert.equal(wda.sha256,substitutions.sha256.wda);
  sources.verifyBridge();
  const display = fs.readFileSync(path.join(__dirname,'../bridge/src/main/java/dev/expedition/bridge/content/wda/DisplayRewards.java'),'utf8');
  assert(display.replace(/\s+/g,'').includes('observations.stream().filter(e->e.origin()!=Origin.HOPPER)'),
    'revisit hopper settlement boundary');
  const candidates=loadCandidates(), scan=scanPreloadedContainers(wda,candidates);
  assert.equal(scan.totalTemplates,prior.templateTotals.candidateTemplates+prior.templateTotals.otherTemplates);
  assert.equal(scan.candidateTemplates,prior.templateTotals.candidateTemplates);
  assert.equal(scan.totalPreloaded,prior.templateTotals.withItems);
  const baseline=prior.rewards.filter(r=>r.kind==='blockContainer' && r.linked.length);
  const {highValue,added,needsReview}=compareRewards(scan.containers,baseline);
  assert.equal(scan.containers.filter(c=>c.lootTable!=null).length,0,'review mixed loot-table and Items containers');
  assert.deepEqual(highValue.map(keyForReward).sort(),baseline.map(keyForReward).sort(),'recheck reward locations, quantities and slots');
  const diamondTraces=[];
  let ironBlockCluster,piston;
  for(const name of FOCUS_TEMPLATES) {
    const folder=name.split('/')[3],template=name.split('/').at(-1);
    const map=blockMap(readNbt(wda.read(name)));
    const matches=highValue.filter(d=>d.folder===folder && d.template===template && d.type==='minecraft:hopper'
        && d.item==='minecraft:diamond');
    assert.equal(matches.length,1);
    const row=matches[0],cell=map.get(key(row.pos));
    const trace=examine(map,{...row,facing:cell.properties.facing,enabled:flag(cell.properties.enabled)});
    assert.equal(typeof trace.enabled,'boolean');
    assert(!trace.hasBoxOnPushPath);
    assert(tiers.targets['dungeons_arise:'+folder]);
    diamondTraces.push(trace);
    if(folder==='illager_windmill') {
      ironBlockCluster=cluster(map,row.pos);
      assert(ironBlockCluster.allFaceInward && !ironBlockCluster.diamondConnectedToIronHoppers);
      const adjacent=substitutions.adjacentCandidates.find(c=>c.folder===folder && c.template===template
        && c.block==='minecraft:iron_block' && key(c.pos)===key(ironBlockCluster.ironPos));
      assert.deepEqual(ironBlockCluster.hoppers.map(h=>key(h.pos)+h.facing).sort(),
        adjacent.adjacent.filter(a=>a.id==='minecraft:hopper').map(a=>key(a.pos)+a.properties.facing).sort());
      const pos=[21,2,9], base=map.get(key(pos));
      const current=offset(pos,base.properties.facing), next=offset(current,base.properties.facing);
      piston={pos,type:base.name,facing:base.properties.facing,extended:flag(base.properties.extended),current,currentBlock:map.get(key(current)).name,
        next,nextBlock:map.get(key(next)).name,belowNext:map.get(key(offset(next,'down'))).name};
    }
  }
  const counts={},review={};
  for(const c of scan.containers)for(const s of c.items)counts[s.id]=(counts[s.id]||0)+s.count;
  for(const s of needsReview)review[s.item]=(review[s.item]||0)+s.count;
  return JSON.parse(JSON.stringify({
    schema:2,date:'2026-12-20',base:'976825e',sha256:{wda:wda.sha256},candidates:candidates.length,
    coverage:{totalTemplates:scan.totalTemplates,candidateTemplates:scan.candidateTemplates,
      linkedTemplates:scan.linkedTemplates,allPreloaded:scan.totalPreloaded,unlinkedPreloaded:scan.unlinked.length},
    preloadedContainerCount:scan.containers.length,counts,manualReviewCounts:review,
    diamondTraces,ironBlockCluster,piston,preloadedContainers:scan.containers,
    highValuePreloadedItems:highValue,newHighValueLeaks:added,
    referenceOnly:{diamond36:rates.items['minecraft:diamond'].cost,scale:rates.scale,loose:rates.looseDiamondUnits},
    notes:{scope:'Template block Items only. Linked via jigsaw graph, not evidence of actual placement or extraction.',
      transfer:'Candidate paths only. No timing, world updates, entity pickup, cross-piece or Forge capability simulation.',
      ledger:'Optional material receipts observe indexed hopper diamonds once, with no debit. No runtime changes.'}
  }));
}
function main({write=false}={}) {
  const result=compute();
  if(write)fs.writeFileSync(OUT,JSON.stringify(result,null,2)+'\n');
  else assert.deepEqual(result,JSON.parse(fs.readFileSync(OUT,'utf8')),'Hopper audit drift');
  return result;
}
module.exports={FILES,PINS,pinnedJar,loadCandidates,blockMap,traceHopperChain,adjacentRedstone,scanPreloadedContainers,
  isHighValue,classify,compute,main,CONTAINER_TYPES,FACING_VEC,FOCUS_TEMPLATES,routes,paths,comparators,cluster,compareRewards,itemStack};
if(require.main===module) {
  const args=process.argv.slice(2);
  assert(!args.length||(args.length===1 && args[0]==='--write'),'Usage: node audit.cjs [--write]');
  const r=main({write:!!args.length});
  console.log(args.length?'Wrote results.json':'Verified results.json',r.coverage,r.counts,r.manualReviewCounts);
}
