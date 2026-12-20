'use strict';
// B4 · 高价值结构材料的替代方案与兼容性审查。
// 只读核对锁定原件（WDA 2.1.58、Minecraft 1.20.1 client、Forge 47.4.10 universal、
// Create 6.0.8、Immersive Engineering 10.2.0、Silent Gear 3.6.7），
// 逐类核查 100 个高价值材料方块位置，按颜色/纹理/用途/估计硬度/光照/完整方块/可回收价值
// 提出分级替代矩阵，并筛查替代方块的直接加工风险。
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

const vanilla=require('../loot-static-sources-review/audit.cjs');
const pins = {
  srg:vanilla.pins.vanilla,
  wda: 'f8f1254dbe7ed7c1d5403f20361a36f0d0587c82b71313e3f427c7f1ce7c8a90',
  client: '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f',
  forge: 'bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1',
  create: '6fbb910c367dbce8e4fc7e5bf64b6edd4de980906ed00af8e47e4af843c0d9b0',
  ie: '061dd0e8e066dc39277736d5607a47a18fee4aff428de3363882f96e5c405aaa',
  silentgear: '0f438b1919544e6ba0b4e44ee4496d7dfab878f90c9ab02cca46507217e0dc5a',
};
const files = {
  srg:vanilla.files.vanilla,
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
    hardness: 50, tool: 'diamond', light: 0, fullBlock: true,
    recoverable: 'netherite_block → 9 netherite ingots',
    substitutes: ['minecraft:polished_blackstone', 'minecraft:blackstone', 'minecraft:black_concrete', 'minecraft:polished_deepslate'],
  },
  'minecraft:ancient_debris': {
    group: 'apex', color: 'brown-gray', texture: 'rough ancient plating', use: 'decorative plating / ruin accent',
    hardness: 30, tool: 'diamond', light: 0, fullBlock: true,
    recoverable: 'ancient_debris → netherite_scrap → netherite_ingot',
    substitutes: ['minecraft:terracotta', 'minecraft:brown_concrete', 'minecraft:smooth_basalt', 'minecraft:tuff'],
  },
  'minecraft:diamond_block': {
    group: 'bulk', color: 'cyan / light blue', texture: 'crystalline block', use: 'treasure vault',
    hardness: 5, tool: 'iron', light: 0, fullBlock: true,
    recoverable: 'diamond_block → 9 diamonds',
    substitutes: ['minecraft:cyan_concrete', 'minecraft:light_blue_concrete', 'minecraft:prismarine'],
  },
  'minecraft:deepslate_diamond_ore': {
    group: 'bulk', color: 'dark gray + cyan flecks', texture: 'deepslate ore', use: 'mine wall decoration',
    hardness: 4.5, tool: 'iron', light: 0, fullBlock: true,
    recoverable: 'diamond (fortune; silk touch → ore block)',
    substitutes: ['minecraft:deepslate', 'minecraft:cobbled_deepslate', 'minecraft:polished_deepslate'],
  },
  'minecraft:diamond_ore': {
    group: 'bulk', color: 'gray + cyan flecks', texture: 'stone ore', use: 'mine wall decoration',
    hardness: 3, tool: 'iron', light: 0, fullBlock: true,
    recoverable: 'diamond (fortune; silk touch → ore block)',
    substitutes: ['minecraft:stone', 'minecraft:cobblestone', 'minecraft:polished_andesite'],
  },
  'minecraft:gold_block': {
    group: 'bulk', color: 'yellow', texture: 'metallic gold block', use: 'treasure / decoration',
    hardness: 3, tool: 'iron', light: 0, fullBlock: true,
    recoverable: 'gold_block → 9 gold ingots',
    substitutes: ['minecraft:yellow_concrete', 'minecraft:yellow_terracotta', 'minecraft:honeycomb_block'],
  },
  'minecraft:emerald_block': {
    group: 'bulk', color: 'green', texture: 'crystalline green block', use: 'treasure / decoration',
    hardness: 5, tool: 'iron', light: 0, fullBlock: true,
    recoverable: 'emerald_block → 9 emeralds',
    substitutes: ['minecraft:green_concrete', 'minecraft:lime_concrete', 'minecraft:green_terracotta'],
  },
  'minecraft:iron_block': {
    group: 'bulk', color: 'light gray', texture: 'metallic iron block', use: 'structural / decoration',
    hardness: 5, tool: 'stone', light: 0, fullBlock: true,
    recoverable: 'iron_block → 9 iron ingots',
    substitutes: ['minecraft:smooth_stone', 'minecraft:light_gray_concrete', 'minecraft:polished_andesite'],
  },
  'minecraft:raw_gold_block': {
    group: 'bulk', color: 'yellow-orange', texture: 'raw gold ore block', use: 'ore pile / decoration',
    hardness: 5, tool: 'iron', light: 0, fullBlock: true,
    recoverable: 'raw_gold_block → 9 raw gold → smelt to gold',
    substitutes: ['minecraft:orange_concrete', 'minecraft:yellow_concrete', 'minecraft:yellow_terracotta'],
  },
  'minecraft:raw_iron_block': {
    group: 'bulk', color: 'light brown-gray', texture: 'raw iron ore block', use: 'ore pile / decoration',
    hardness: 5, tool: 'stone', light: 0, fullBlock: true,
    recoverable: 'raw_iron_block → 9 raw iron → smelt to iron',
    substitutes: ['minecraft:light_gray_concrete', 'minecraft:smooth_stone', 'minecraft:polished_andesite'],
  },
  'minecraft:gilded_blackstone': {
    group: 'bulk', color: 'black + gold flecks', texture: 'gilded stone', use: 'decoration (bastion)',
    hardness: 1.5, tool: 'wood', light: 0, fullBlock: true,
    recoverable: 'gilded_blackstone → gold (convertible source)',
    substitutes: ['minecraft:blackstone', 'minecraft:polished_blackstone'],
  },
};

// Read the locked SRG registration call sites, independently from blockstates and loot tables.
let registrations;
function vanillaBlocks() {
  if (registrations) return registrations;
  pinnedJar('srg');
  const exe=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap'):'javap';
  const lines=require('node:child_process').execFileSync(exe,['-J-Duser.language=en','-p','-c',
    '-classpath',files.srg,'net.minecraft.world.level.block.Blocks'],{encoding:'utf8',maxBuffer:16*1024*1024}).split(/\r?\n/);
  const ids=new Set();
  let literal;
  for(const line of lines) {
    const key=/\bldc(?:_w)?\s+.*\/\/ String ([a-z0-9_]+)\s*$/.exec(line);
    if(key)literal=key[1];
    if(literal && line.includes('invokestatic') && line.includes('Method m_50795_:(Ljava/lang/String;Lnet/minecraft/world/level/block/Block;)')) {
      ids.add('minecraft:'+literal);
      literal=undefined;
    }
    if(line.includes('putstatic'))literal=undefined;
  }
  assert(ids.has('minecraft:diamond_block') && ids.has('minecraft:air'),'Unexpected SRG block registration path');
  return registrations=ids;
}

const limits=require('../bridge/src/main/resources/b4/settlement-v1.json');
const tiers=require('../bridge/src/main/resources/b4/tiers-v1.json');
const paletteFile=path.join(__dirname,'../bridge/src/main/java/dev/expedition/bridge/domain/StructureMaterials.java');
function palette() {
  const rows=fs.readFileSync(paletteFile,'utf8').replace(/\/\*[\s\S]*?\*\/|\/\/[^\n]*/g,'');
  const matches=[...rows.matchAll(/^\s*([A-Z_]+)\("([a-z_]+)","([a-z_]+)",(\d+)\)/gm)];
  const result={};
  for(const [,name,fill,unit,count] of matches) {
    const id='minecraft:'+name.toLowerCase();
    const value=limits.items['minecraft:'+unit]??tiers.items['minecraft:'+unit];
    assert(value && value.cost>0 && CATALOG[id].substitutes.includes('minecraft:'+fill),id);
    result[id]={substitute:'minecraft:'+fill,unit:'minecraft:'+unit,count:+count,
      value36:value.cost*count,apex:value.group==='apex'?+count:0,diamonds:unit==='diamond'?+count:0};
  }
  assert.deepEqual(Object.keys(result).sort(),Object.keys(CATALOG).sort());
  return result;
}
function constraints() {
  const rules=require('../loot-budget/materials/settle-pack/data/expedition_bridge/expedition_tech/material_settle.json');
  return {sharePercent:rules.max_percent, physicalApexChance:limits.ceilings.apex,apexUnits:limits.pieces.apex,
    diamondUnits:limits.looseDiamondUnits,diamondWithSalvage:limits.diamondWithSalvage};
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
  ...tiers.restricted, ...policy.apex, ...policy.growth, ...policy.artifact, ...policy.gear, ...MATERIAL_BYPASS_TARGETS,
]);
const BASIC_METALS = new Set([
  'minecraft:gold_ingot', 'minecraft:gold_nugget', 'minecraft:iron_ingot', 'minecraft:iron_nugget',
  'minecraft:copper_ingot', 'create:zinc_ingot', 'create:zinc_nugget',
  'minecraft:emerald', 'minecraft:raw_gold', 'minecraft:raw_iron', 'minecraft:raw_copper',
  'create:copper_nugget', 'minecraft:gold_block', 'minecraft:iron_block',
  'minecraft:emerald_block', 'minecraft:raw_gold_block', 'minecraft:raw_iron_block',
]);

const ID_RE = /^[a-z0-9_.-]+:[a-z0-9_/.-]+$/;
function isItemId(s) { return typeof s === 'string' && ID_RE.test(s); }

// Conservative one-step screen. There can be other required inputs or disabled branches.
// Expand vanilla/Forge item tags from the same five archives, including nested tag references.
function makeTags(jars) {
  const tags=new Map();
  for(const [,jar] of jars)for(const p of jar.names) {
    const m=/^data\/([^/]+)\/tags\/items\/(.+)\.json$/.exec(p);
    if(!m)continue;
    const id=m[1]+':'+m[2], body=JSON.parse(jar.read(p));
    const ids=body.replace?new Set():tags.get(id)||new Set();
    for(const v of body.values||[])ids.add(typeof v==='string'?v:v.id);
    for(const v of body.remove||[])ids.delete(typeof v==='string'?v:v.id);
    tags.set(id,ids);
  }
  return tags;
}
function expand(key,tags,out,seen=new Set()) {
  if(!key.startsWith('#')) {if(isItemId(key))out.add(key);return;}
  if(seen.has(key))return;
  seen.add(key);
  for(const value of tags.get(key.slice(1))||[])if(typeof value==='string')expand(value,tags,out,seen);
}
function recipeIO(json,tags=new Map()) {
  const inputs=new Set(),outputs=new Set();
  function collect(v,out) {
    if(Array.isArray(v)) {for(const entry of v)collect(entry,out);return;}
    if(typeof v==='string') {expand(v,tags,out);return;}
    if(!v||typeof v!=='object')return;
    if(v.tag && typeof v.tag==='string')expand('#'+v.tag,tags,out);
    for(const k of ['item','id','name','input','output','ingredient','base_ingredient','result','results','stack','items'])
      if(v[k])collect(v[k],out);
  }
  if(json.key)for(const v of Object.values(json.key))collect(v,inputs);
  for(const [k,v] of Object.entries(json)) {
    if(/^(ingredients?|inputs?\d*|additives?|base_ingredient|addition|template|base|material|catalyst|mold)$/.test(k))collect(v,inputs);
    if(/^(results?|outputs?\d*|secondary|secondaries|byproducts?|slag)$/.test(k))collect(v,outputs);
  }
  // Include possible nested recipes without assuming their runtime conditions.
  for(const branch of Array.isArray(json.recipes)?json.recipes:[])if(branch.recipe) {
    const inner=recipeIO(branch.recipe,tags);
    for(const input of inner.inputs)inputs.add(input);
    for(const output of inner.outputs)outputs.add(output);
  }
  return {inputs,outputs};
}
function loadRecipes() {
  const jars=['client','forge','create','ie','silentgear'].map(key=>[key,pinnedJar(key)]);
  const tags=makeTags(jars);
  const all=[];
  for (const [key,jar] of jars)for (const name of jar.names) {
    const m=/^data\/([^/]+)\/recipes\/(.+)\.json$/.exec(name);
    if(m)all.push({id:m[1]+':'+m[2],source:key,json:JSON.parse(jar.read(name)),tags});
  }
  return all;
}
function reverseIndex(recipes) {
  const byInput = new Map();
  for (const r of recipes) {
    const {inputs,outputs}=recipeIO(r.json,r.tags);
    const high=[...outputs].filter(o=>TIER_SKIP.has(o)||BASIC_METALS.has(o));
    if(!high.length)continue;
    for(const input of inputs) {
      if(!byInput.has(input))byInput.set(input,new Map());
      for(const h of high) {
        const links=byInput.get(input);
        if(!links.has(h))links.set(h,new Set());
        links.get(h).add(r.source+'/'+r.id);
      }
    }
  }
  return byInput;
}
function lootDrops(table) {
  const out=new Set();
  function walk(e) {
    if(e.type==='minecraft:item' && isItemId(e.name))out.add(e.name);
    else if(['minecraft:alternatives','minecraft:group','minecraft:sequence'].includes(e.type))
      for(const c of e.children||[])walk(c);
    else throw Error('Unresolved loot entry '+e.type);
  }
  for(const pool of table.pools||[])for(const e of pool.entries||[])walk(e);
  return out;
}
function verifySubstitute(client,byInput,substitute) {
  const [ns,name]=substitute.split(':');
  const registered=vanillaBlocks().has(substitute);
  const table='data/'+ns+'/loot_tables/blocks/'+name+'.json';
  const drops=client.names.includes(table)?[...lootDrops(JSON.parse(client.read(table)))]:[];
  const dropSafe=drops.length>0 && drops.every(d=>!TIER_SKIP.has(d)&&!BASIC_METALS.has(d));
  const links=new Map();
  for(const input of new Set([substitute,...drops]))for(const [id,recipes] of byInput.get(input)||[]) {
    if(!links.has(id))links.set(id,new Set());
    for(const recipe of recipes)links.get(id).add(recipe);
  }
  const outputs=[...links.keys()].sort();
  const processableToTierSkip=outputs.filter(o=>TIER_SKIP.has(o));
  const processableToBasic=outputs.filter(o=>BASIC_METALS.has(o));
  const cls=classify(substitute);
  return {
    substitute,registered,dropSafe,drops,class:cls,
    processableToTierSkip,processableToBasic,
    recipeHits:Object.fromEntries(outputs.map(id=>[id,[...links.get(id)].sort()])),
    passesScreen:registered && dropSafe && !TIER_SKIP.has(substitute) && !BASIC_METALS.has(substitute)
      && !processableToTierSkip.length && !processableToBasic.length
      && !['apex','growth','artifact','gear','restricted','late'].includes(cls),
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
    let local;
    for (const b of raw.blocks || []) {
      const state = raw.palette[b.state];
      if (!state) continue;
      if (Object.hasOwn(MATERIAL_BLOCKS, state.Name)) {
        local??=new Map(raw.blocks.map(b=>[b.pos.join(','),raw.palette[b.state]]));
        const adjacent=[];
        for(let axis=0;axis<3;axis++)for(const offset of [-1,1]) {
          const pos=b.pos.slice();pos[axis]+=offset;
          const neighbor=local.get(pos.join(','));
          const id=neighbor?.Name;
          if(id && /(?:redstone_|repeater|comparator|hopper|piston|observer|dispenser|dropper|lever|rail|pressure_plate|button|tripwire|note_block|target|daylight_detector)/.test(id))
            adjacent.push({pos,id,properties:{...neighbor.Properties}});
        }
        rows.push({folder,template,block:state.Name,group:MATERIAL_BLOCKS[state.Name],pos:b.pos,adjacent});
      }
    }
  }
  return rows;
}

// Match the six observations against the actual linked-source audit. No guarantee of placement or recovery.
function classifyPreloaded() {
  const rows=require('../loot-static-sources-review/results.json').rewards;
  assert.equal(rows.length,6);
  return rows.map(r=>{
    const hopper=r.kind==='blockContainer' && r.type==='minecraft:hopper';
    assert(hopper || r.kind==='itemFrame' || r.kind==='armorStand');
    assert(r.linked.includes('dungeons_arise:'+r.folder) && r.count===1);
    return {source:r.template.slice(0,-4),pos:r.pos,item:r.item,kind:hopper?'hopper':r.kind,
      role:hopper?'possibleMechanism':'display',obtainable:'unknown',class:classify(r.item),
      note:hopper?'不清空漏斗、不改机关，待实机核实流向。':'只观察接纳时的展示，未验证取走或掉落。'};
  });
}

let _cached = null;
function compute() {
  if (_cached) return _cached;
  const wda = pinnedJar('wda');
  const client = pinnedJar('client');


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

  const catalog = {},matrix=palette();
  for (const [block, meta] of Object.entries(CATALOG)) {
    const substitutes = meta.substitutes.map((s) => verifySubstitute(client, byInput, s));
    catalog[block] = {
      ...meta,
      positions: byBlock.get(block) || 0,
      substitutes,
      selected: matrix[block],
    };
    const selected=substitutes.find(s=>s.substitute===matrix[block].substitute);
    assert(selected?.passesScreen,'Review chosen fill '+block+': '+JSON.stringify(selected));
  }

  const result = {
    schema: 2,
    date: '2026-12-20',
    base: 'f401b5c',
    sha256: pins,
    candidates,
    positionsByBlock: Object.fromEntries([...byBlock].sort()),
    positionsByBuilding: Object.fromEntries([...byBuilding].sort()),
    catalog,
    constraints: constraints(),
    adjacentCandidates: positions.filter(p=>p.adjacent.length),
    recipeSources: [...new Set(recipes.map((r) => r.source))],
    recipeCount: recipes.length,
    highValueSetSize: TIER_SKIP.size,
    preloaded: classifyPreloaded(),
    notes: {
      diamondAlignedToGrowth: false,
      bulkUnlimited: false,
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
  files, pins, pinnedJar, CATALOG, MATERIAL_BLOCKS, TIER_SKIP, BASIC_METALS, palette, constraints, classify, recipeIO, lootDrops, loadRecipes, reverseIndex,
  makeTags, expand, verifySubstitute, scanBlocks, classifyPreloaded, compute, main,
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
    'max structure percent', result.constraints.sharePercent);
}
