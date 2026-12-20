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
const { archive, readNbt, reachable } = require('../audit-lib.cjs');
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
const TRACKED_BLOCKS = new Set(['minecraft:chest', 'minecraft:barrel']);
// 其它方块容器：可预装物品，但桥接 setBlock 只追踪箱/桶，且 afterFill 也只认箱/桶。
const UNSETTLED_CONTAINER_BLOCKS = new Set([
  'minecraft:dispenser', 'minecraft:dropper', 'minecraft:hopper', 'minecraft:shulker_box', 'minecraft:trapped_chest',
  'minecraft:brewing_stand', 'minecraft:furnace', 'minecraft:blast_furnace', 'minecraft:smoker',
  'minecraft:campfire', 'minecraft:soul_campfire',
]);
const ENTITY_CONTAINERS = new Set(['minecraft:chest_minecart', 'minecraft:hopper_minecart', 'minecraft:chest_boat']);
const FRAME_ENTITIES = new Set(['minecraft:item_frame', 'minecraft:glow_item_frame']);
// 模板中的高价值材料方块。不能由模板推出实放次数或掉落。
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
  if (typeof item?.id !== 'string' || !ID_RE.test(item.id) || item.id==='minecraft:air') return 0;
  const c=item.Count;
  return Number.isInteger(c) && c>0 && c<=127 ? c : 0;
}

// 桥接源码核查：首填只覆盖箱/桶 + LootTable，结构位置另记。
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
  assert(gem.includes('if(saved.contains("LootTable")||!source.hasUUID("Portal"))return;'), 'GemFill requires cleared table + Portal marker');
  assert(gem.includes('TierCatalog.recognizes(id.toString())') && gem.includes('ledger(level).open(portal,site,seed,owner,cost)'));
  assert(tech.includes('gems.stamp(portal,site,saved.getLong("LootTableSeed")'));
  const job=stripped('WdaBuildJob.java');
  const capture=stripped('MaterialCapture.java');
  assert(region.includes('supplies.materials.wrote(pos,state.getBlock())'));
  assert(region.includes('supplies.materials.accepted(entity)') && region.includes('supplies.materials.accepted(part)'));
  assert(tech.includes('materials.placed(chunk)') && tech.includes('materials.index(chunk)'));
  assert(capture.includes('hopper.saveWithoutMetadata()') && !/hopper\.(getItem|setItem|clearContent)\(/.test(capture));
  assert(job.includes('supplies.prepareMaterials()') && job.includes('!supplies.materials.step(world,maxBlocks,started,budgetNanos)'));
  assert(job.includes('keepType=id->EncounterPolicy.keepsTemplateEntity(spec,tier,id)'));
  const policy=stripped('../../domain/EncounterPolicy.java');
  assert(policy.includes('return!NON_HOSTILE.contains(entityTypeId);'));
  const deny=policy.match(/NON_HOSTILE=Set\.of\((.*?)\);/)[1];
  for(const type of [...FRAME_ENTITIES,'minecraft:armor_stand'])assert(!deny.includes('"'+type+'"'));
  assert(region.includes('!entityFilter.test(entity)') && region.includes('target.addFreshEntity(entity)'));
  const repair = stripped('WdaLootRepair.java');
  assert(repair.includes('saved.contains("Items")'), 'loot repair skips preloaded-Items sites');
  return {
    placedTracking: 'First fill tracks Blocks.CHEST / Blocks.BARREL. The optional structure profile tracks separate block writes, accepted displays and read-only hopper observations.',
    indexing: 'TechSupplyPilot.observe/index reads LootTable string from chest/barrel RandomizableContainerBlockEntity',
    containerFilter: 'TechSupplyPilot.container() and afterFill() limit to chest/barrel',
    gemBefore: 'GemFill.before: RandomizableContainerBlockEntity + chest/barrel + recognized WDA root + cleared LootTable + signed Portal marker and first-fill ledger match',
    entities: 'The encounter denylist does not remove frames or armor stands. The placement and entity acceptance path remains conditional.',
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
  ordered(unpack, /getfield.*f_59605_/, /ifnull/, 'LootDataManager.m_278676_', 'aconst_null', /putfield.*f_59605_/, 'LootTable.m_287188_');
  return {
    tryLoadLootTable: 'm_59631_: only sets f_59605_ when "LootTable" tag present',
    unpackLootTable: 'm_59640_: getfield f_59605_ -> ifnull (return), otherwise clear f_59605_ before LootTable.m_287188_',
    conclusion: 'ordinary unpack of a preloaded container without LootTable returns without invoking fill; another mechanism could assign a table later',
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
  list.sort((a,b)=>cmp(a.folder,b.folder));
  assert.equal(list.length, 29, 'unexpected WDA candidate count');
  return list;
}

// 一个模板的扫描结果。kind: blockContainer / entityContainer / itemFrame / itemEntity / armorStand / materialBlock。
function scanTemplate(raw, folder, template) {
  const rows = [];
  const push = (kind, type, item, count, pos, extra) => rows.push({
    folder, template, kind, type, item, count, pos, ...(extra || {}),
  });
  // Record nested identities separately. Never add their contents to the direct-reward total.
  function nested(it,host,pos,depth) {
    const data=it.tag?.BlockEntityTag;
    const children=data?.Items??it.tag?.Items;
    if(!Array.isArray(children) && !data?.LootTable)return;
    const kids=(children??[]).filter(countOf);
    if(!kids.length && !data?.LootTable)return;
    push('nestedContainer',host,it.id,1,pos,{depth,contents:kids.map(x=>x.id),truncated:depth>=6});
    if(depth<6)for(const k of kids)nested(k,it.id,pos,depth+1);
  }
  function emit(kind,host,it,pos,extra) {
    if(!countOf(it))return;
    push(kind,host,it.id,it.Count,pos,extra);
    nested(it,host,pos,1);
  }
  let entityContainers=0;
  const blockSites=[];
  for(const b of raw.blocks??[]) {
    const name=raw.palette[b.state]?.Name;
    assert(name,'invalid palette in '+template);
    const nbt=b.nbt??{};
    if(isContainer(name) || Array.isArray(nbt.Items) || nbt.LootTable) {
      const contents=slots(nbt,name),hasLootTable=!!nbt.LootTable;
      blockSites.push({type:name,hasLootTable,withItems:contents.length>0});
      for(const it of contents)emit('blockContainer',name,it,b.pos,
        {trackedType:TRACKED_BLOCKS.has(name),hasLootTable,slot:it.Slot});
      if(hasLootTable && contents.length)push('both',name,null,0,b.pos);
    }
    if(Object.hasOwn(MATERIAL_BLOCKS,name))
      push('materialBlock',name,name,1,b.pos,{group:MATERIAL_BLOCKS[name]});
  }
  function passengers(parent,pos,depth) {
    for(const child of parent.Passengers??[]) {
      push('passenger',parent.id,child.id,1,pos,{depth,truncated:depth>=6,
        contents:[child.Item,...(child.Items??[]),...(child.ArmorItems??[]),...(child.HandItems??[])]
          .filter(countOf).map(i=>i.id)});
      if(depth<6)passengers(child,pos,depth+1);
    }
  }
  for(const {pos,nbt:e} of raw.entities??[]) {
    if(!e?.id)continue;
    const id=e.id;
    if(FRAME_ENTITIES.has(id)) {
      emit('itemFrame',id,e.Item,pos,{fixed:!!e.Fixed,invisible:!!e.Invisible,
        invulnerable:!!e.Invulnerable,dropChance:e.ItemDropChance??null});
    } else if(id==='minecraft:item')emit('itemEntity',id,e.Item,pos);
    else if(id==='minecraft:armor_stand') {
      for(const key of ['HandItems','ArmorItems'])
        for(const it of (e[key]??[]).slice(0,key==='HandItems'?2:4))
          emit('armorStand',id,it,pos,{slotGroup:key,disabled:e.DisabledSlots??0,
            marker:!!e.Marker,invulnerable:!!e.Invulnerable});
    } else if(ENTITY_CONTAINERS.has(id) || Array.isArray(e.Items) || e.LootTable) {
      entityContainers++;
      const contents=slots(e,id);
      for(const it of contents)emit('entityContainer',id,it,pos,{hasLootTable:!!e.LootTable,slot:it.Slot});
      if(e.LootTable && contents.length)push('both',id,null,0,pos);
    }
    passengers(e,pos,1);
  }
  return {folder,template,rows,blockSites,entityContainers};
}

function isContainer(name) {
  return TRACKED_BLOCKS.has(name) || UNSETTLED_CONTAINER_BLOCKS.has(name) || name.endsWith('_shulker_box');
}
function slots(data,type) {
  const list=data.Items??[];
  if(type==='minecraft:campfire' || type==='minecraft:soul_campfire')return list.slice(0,4).filter(countOf);
  const length=({hopper:5,hopper_minecart:5,brewing_stand:5,dispenser:9,dropper:9,
    furnace:3,blast_furnace:3,smoker:3})[type.slice(10)]??27;
  const seen=new Map();
  for(const it of list) {
    if(!Number.isInteger(it?.Slot) || it.Slot<0 || it.Slot>=length)continue;
    seen.set(it.Slot,it);
  }
  return [...seen.values()].filter(countOf);
}
function cmp(a,b){return a<b?-1:a>b?1:0;}
function aggregate(rows) {
  const groups=new Map();
  for(const r of rows) {
    const key=[r.kind,r.type,r.item].join('|');
    if(!groups.has(key))groups.set(key,{kind:r.kind,type:r.type,item:r.item,locations:new Set(),count:0});
    const entry=groups.get(key);
    if(['blockContainer','entityContainer'].includes(r.kind))
      entry.locations.add(JSON.stringify([r.folder,r.template,r.pos]));
    entry.count+=r.count;
  }
  return [...groups].sort(([a],[b])=>cmp(a,b)).map(([,r])=>({
    kind:r.kind,type:r.type,item:r.item,containers:r.locations.size,count:r.count
  }));
}

// Reachability here means a positive-weight reference, not a guaranteed placement.
function linkedTemplates(jar,candidates,templates) {
  const aliases=require('../audit/wda-alias-audit.json');
  assert.equal(aliases.wdaSha256,jar.sha256);
  const java=stripped('../../compat/WdaAliasData.java'),pools=new Map(),source=new Map();
  const id=p=>'dungeons_arise:'+p.replace(/^(worldgen\/template_pool|structures)\//,'').replace(/\.(json|nbt)$/,'');
  for(const name of jar.names)if(/^data\/dungeons_arise\/worldgen\/template_pool\/.*\.json$/.test(name))
    pools.set(id(name.slice('data/dungeons_arise/'.length)),JSON.parse(jar.read(name)));
  const all=[...aliases.aliases,...aliases.substitutions];
  assert.equal(all.length,6);
  assert.equal((java.match(/new(?:Alias|Substitute)\("/g)??[]).length,6);
  for(const a of all) {
    assert(java.includes('("'+a.missing+'","'+a.source+'"'));
    // Alias.pool is a boolean. Substitute.pool is the name of its owning pool.
    const map=a.pool===true?pools:templates,from=id(a.source),to=id(a.missing);
    assert(map.has(from)&&!map.has(to),a.missing);
    map.set(to,map.get(from));
    if(a.pool!==true)source.set(to,from);
  }
  const byFile=new Map(),stats=[];
  for(const c of candidates) {
    const raw=JSON.parse(jar.read('data/dungeons_arise/worldgen/structure/'+c.folder+'.json'));
    const graph=reachable(raw.start_pool,pools,templates);
    assert.deepEqual(graph.missing,[],c.id);assert.deepEqual(graph.unsupported,[],c.id);
    const files=new Set(graph.templates.map(k=>source.get(k)??k));
    for(const k of files) {
      if(!byFile.has(k))byFile.set(k,[]);
      byFile.get(k).push(c.id);
    }
    stats.push({id:c.id,templates:files.size});
  }
  return {byFile,stats};
}

let _cached = null;
function compute() {
  if (_cached) return _cached;
  const wda = pinnedJar('wda');
  const candidates = loadCandidates();
  const candidateFolders = new Set(candidates.map((c) => c.folder));
  const structureNames = wda.names.filter((n) => /^data\/dungeons_arise\/structures\/[^/]+\/.+\.nbt$/.test(n));

  assert.equal(structureNames.length,wda.names.filter(n=>n.startsWith('data/dungeons_arise/structures/') && n.endsWith('.nbt')).length);
  const templateTotals = { candidateTemplates: 0, otherTemplates: 0, blockContainers: 0, withLootTable: 0, withItems: 0, withBoth: 0 };
  const templates=new Map();
  templateTotals.entityContainers=0;
  const candidateRows = [];
  const otherRows = [];
  const otherFolders = new Set();
  const both = [];
  const nested = [];
  const passengers = [];

  for (const name of structureNames) {
    const folder = name.split('/')[3];
    const isCandidate = candidateFolders.has(folder);
    const template = name.split('/').slice(4).join('/');
    const raw = readNbt(wda.read(name));
    if (isCandidate) templateTotals.candidateTemplates++;
    else { templateTotals.otherTemplates++; otherFolders.add(folder); }
    assert(Array.isArray(raw.palette) && !raw.palettes,'unexpected palette layout');
    const joints=raw.blocks.filter(b=>raw.palette[b.state].Name==='minecraft:jigsaw');
    templates.set('dungeons_arise:'+folder+'/'+template.slice(0,-4),{jigsawPools:joints.map(b=>b.nbt.pool)});
    const scanned=scanTemplate(raw,folder,template);
    templateTotals.entityContainers+=scanned.entityContainers;
    for(const site of scanned.blockSites) {
      templateTotals.blockContainers++;
      if(site.withItems)templateTotals.withItems++;
      if(site.hasLootTable)templateTotals.withLootTable++;
      if(site.withItems && site.hasLootTable)templateTotals.withBoth++;
    }
    for(const r of scanned.rows) {
      if(r.kind==='both')both.push(r);
      else if(r.kind==='nestedContainer')nested.push(r);
      else if(r.kind==='passenger')passengers.push(r);
      else (isCandidate?candidateRows:otherRows).push(r);
    }
  }
  const graph=linkedTemplates(wda,candidates,templates);
  const owners=r=>graph.byFile.get('dungeons_arise:'+r.folder+'/'+r.template.slice(0,-4))??[];
  function high(rows) {
    return rows.filter(r=>r.kind!=='materialBlock' && !r.hasLootTable && isReward(r.item,classifyReward(r.item)))
      .map(r=>({...r,class:classifyReward(r.item),linked:owners(r)}))
      .sort((a,b)=>cmp(REWARD_RANK[a.class]??9,REWARD_RANK[b.class]??9)||cmp(a.folder,b.folder)
        ||cmp(a.item,b.item)||cmp(a.template,b.template)||cmp(String(a.pos),String(b.pos)));
  }
  function blocks(rows) {
    return rows.filter(r=>r.kind==='materialBlock').map(r=>({folder:r.folder,template:r.template,block:r.item,
      group:r.group,pos:r.pos,linked:owners(r)})).sort((a,b)=>cmp(BLOCK_RANK[a.group],BLOCK_RANK[b.group])
        ||cmp(a.folder,b.folder)||cmp(a.block,b.block)||cmp(a.template,b.template)||cmp(String(a.pos),String(b.pos)));
  }
  const rewards=high(candidateRows),recoverableBlocks=blocks(candidateRows);

  const findings = {
    candidate: { blockContainers: aggregate(candidateRows.filter((r) => r.kind === 'blockContainer')), entityContainers: aggregate(candidateRows.filter((r) => r.kind === 'entityContainer')), itemFrames: aggregate(candidateRows.filter((r) => r.kind === 'itemFrame')), itemEntities: aggregate(candidateRows.filter((r) => r.kind === 'itemEntity')), armorStands: aggregate(candidateRows.filter((r) => r.kind === 'armorStand')) },
    other: { blockContainers: aggregate(otherRows.filter((r) => r.kind === 'blockContainer')), entityContainers: aggregate(otherRows.filter((r) => r.kind === 'entityContainer')), itemFrames: aggregate(otherRows.filter((r) => r.kind === 'itemFrame')), itemEntities: aggregate(otherRows.filter((r) => r.kind === 'itemEntity')), armorStands: aggregate(otherRows.filter((r) => r.kind === 'armorStand')) },
  };

  const result = {
    schema: 2,
    date: '2026-12-20',
    sourceBase: 'a2949ba',
    graph:graph.stats,
    otherHigh:high(otherRows),otherBlocks:blocks(otherRows),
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

const REWARD_RANK = { apex: 0, growth: 1, artifact: 2, gear: 3, restricted: 4, late: 5, bulk: 6 };
const BLOCK_RANK = { apex: 0, bulk: 1 };

function main({ write = false } = {}) {
  const result = compute();
  if (write) fs.writeFileSync(OUT, JSON.stringify(result, null, 2) + '\n');
  return result;
}

module.exports = {
  files, pins, pinnedJar, loadCandidates, linkedTemplates, scanTemplate, classifyReward, isRewardClass, isReward,
  countOf, aggregate, verifyBridge, verifyVanilla, compute, main,
  TRACKED_BLOCKS, UNSETTLED_CONTAINER_BLOCKS, ENTITY_CONTAINERS, FRAME_ENTITIES, MATERIAL_BLOCKS, CONTAINER_ITEMS,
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
