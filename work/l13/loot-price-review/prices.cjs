'use strict';
// Advisory prices. All evidence is rebuilt offline and kept outside the two price dictionaries.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {analyzeTable}=require('../loot-valuation/loot-table.cjs');
const {prices}=require('../loot-valuation/building/estimate.cjs');
const {additional,readPrice,summarize}=require('../loot-budget/analyze.cjs');
const {measure}=require('../loot-budget/budget.cjs');
const {gather}=require('./evidence.cjs');
const external=require('../external-loot-review/results.json');
const supplement=require('../loot-valuation/building/supplement.json');
const values=require('../loot-valuation/values.json').items;
const targets={nether_bastion_treasure:10,overworld_mineshaft:6,overworld_stronghold_library:1};
const round=n=>Number(n.toFixed(6));
let cache;
const evidence=()=>cache??=gather();

function existingPrices() {
  return new Set([...Object.keys(values),...prices(supplement).keys()]);
}

function extract(data=evidence(),samples=external.samples) {
  const rows=[];
  for(const [name,count] of Object.entries(targets)) {
    const matches=samples.filter(s=>s.id===name);
    assert.equal(matches.length,1,name);
    const [sample]=matches,r=analyzeTable(data.tables,sample.table);
    assert(r.complete,sample.table);
    const pending=[...r.items].filter(([id])=>readPrice(id)===undefined);
    assert.equal(pending.length,count,name);
    assert.deepEqual(sample.unpriced.slice().sort(),pending.map(([id])=>id).sort());
    assert.equal(sample.pending.length,count);
    for (const [id,item] of pending) {
      const expected=round(item.expected),atLeastOnce=round(item.atLeastOnce);
      assert.deepEqual(sample.pending.find(p=>p.item===id),{item:id,expected,atLeastOnce},id);
      rows.push({id,source:sample.table,expected,atLeastOnce,kind:'external'});
    }
  }
  for(const id of supplement.pending) {
    const origins=data.paths.filter(s=>s.active.includes(id)).flatMap(s=>s.rows.map(r=>({
      optional:s.includeOptional,table:r.table,expected:r.perMemberExpected,atLeastOnce:r.perMemberHit
    })));
    assert(origins.length,id);
    rows.push({id,kind:'arrow',origins});
  }
  assert.equal(rows.length,23);
  assert.equal(new Set(rows.map(r=>r.id)).size,rows.length,'Duplicate extracted item');
  return rows;
}

function decisions() {
  return {
    'minecraft:gilded_blackstone': {
      value:12,reason:'机械动力粉碎保底 18 金粒，可合为 2 金锭。按两锭计，忽略概率副产物。神化附魔模块也用作二级装置材料。',
      sources:["create:crushing/gilded_blackstone","minecraft:gold_ingot_from_nuggets","apotheosis:rectifier_t2"]
    },
    'minecraft:magma_cream': {
      value:4,reason:'烈焰粉和黏液球各一份，补充字典和基础字典分别估 4、2 分。按酿造用途暂估 4 分，不重复累加原料。',
      sources:["minecraft:magma_cream"]
    },
    'minecraft:crying_obsidian': {
      value:4,reason:'重生锚需 6 哭泣黑曜石和 3 萤石块。亦见猪灵以物易物，按建材用途暂估。',
      sources:["minecraft:respawn_anchor","minecraft:gameplay/piglin_bartering"]
    },
    'minecraft:iron_block': {
      value:36,reason:'9 铁锭按每锭 4 分折算。',
      sources:["minecraft:iron_block"]
    },
    'minecraft:netherite_upgrade_smithing_template': {
      value:16,reason:'功能性升级材料。原版四类堡垒箱均有路径。已有模板加 7 钻石和 1 下界岩可复制，净增一张。16 为用途估值，不累计首获和复制成本。',
      sources:["minecraft:netherite_upgrade_smithing_template","minecraft:netherite_chestplate_smithing","silentgear:coating_smithing_template"]
    },
    'minecraft:ancient_debris': {
      value:10,reason:'原版熔炼或高炉产 1 碎片。沉浸工程电弧炉可得 2 碎片，另作高阶工艺对照，不叠加两条路线。',
      sources:["minecraft:netherite_scrap","minecraft:netherite_scrap_from_blasting","immersiveengineering:arcfurnace/netherite_scrap"]
    },
    'minecraft:netherite_ingot': {
      value:40,reason:'4 碎片和 4 金锭合成。这里只按碎片稀缺度计 40，完整投入按基准价另算为 64。',
      sources:["minecraft:netherite_ingot"]
    },
    'minecraft:netherite_scrap': {
      value:10,reason:'每锭使用 4 份碎片，暂按稀缺投入分摊，每份 10 分。',
      sources:["minecraft:netherite_ingot"]
    },
    'silentgear:crimson_steel_dust': {
      value:20,reason:'由深红钢锭锤制并消耗工具耐久，粉可经熔炉或高炉回到锭，按一份材料计价。',
      sources:["silentgear:crimson_steel_dust","silentgear:crimson_steel_dust_smelting","silentgear:crimson_steel_dust_blasting"]
    },
    'minecraft:snout_armor_trim_smithing_template': {
      value:8,reason:'猪鼻纹饰按同类外观估价。已有模板加 7 钻石和 1 黑石复制，净增一张。',
      sources:["minecraft:snout_armor_trim_smithing_template"]
    },
    'minecraft:torch': {
      value:0.5,reason:'基础照明，1 煤+1 木棍→4 火把，可再生。按普通消耗计价。',
      sources:["minecraft:torch"]
    },
    'minecraft:rail': {
      value:1,reason:'基础铁轨，6 铁锭+1 木棍→16 铁轨，可再生。按基础交通计价。',
      sources:["minecraft:rail"]
    },
    'minecraft:glow_berries': {
      value:0.5,reason:'食物兼光源，洞穴藤蔓可再生。按普通消耗计价。',
      sources:["原版洞穴藤蔓"]
    },
    'minecraft:powered_rail': {
      value:6,reason:'充能铁轨，6 金锭+1 红石+1 木棍→6。中级红石/交通。',
      sources:["minecraft:powered_rail"]
    },
    'minecraft:detector_rail': {
      value:5,reason:'探测铁轨，6 铁锭+1 石压力板+1 红石→6。中级红石/交通。',
      sources:["minecraft:detector_rail"]
    },
    'minecraft:activator_rail': {
      value:5,reason:'激活铁轨，6 铁锭+2 木棍+1 红石火把→6。中级红石/交通。',
      sources:["minecraft:activator_rail"]
    },
    'minecraft:eye_armor_trim_smithing_template': {
      value:8,reason:'眼睛纹饰按同类外观估价。已有模板加 7 钻石和 1 末地石复制，净增一张。',
      sources:["minecraft:eye_armor_trim_smithing_template"]
    },
    'silentgear:arrow': {
      value:null,reason:'人工制作需箭头、杆与尾羽。WDA 标签直接创建的箭缺少部件有效性证据，实际效用待定。',
      sources:["minecraft:arrows","silentgear:gear/arrow"]
    },
    'apotheosis:obsidian_arrow': {
      value:1,reason:'黑曜石、木棍、羽毛制 6 支。命中实体时基础伤害参数临时乘约 1.2。村庄模块配方。',
      sources:["minecraft:arrows","apotheosis:fletching/obsidian_arrow"]
    },
    'apotheosis:broadhead_arrow': {
      value:1,reason:'铁锭、木棍、羽毛制 6 支。创建投射物时附带流血效果。村庄模块配方。',
      sources:["minecraft:arrows","apotheosis:fletching/broadhead_arrow"]
    },
    'apotheosis:explosive_arrow': {
      value:4,reason:'火焰弹、火药和箭制 1 支。村庄模块配方，按单支消耗暂估。',
      sources:["minecraft:arrows","apotheosis:fletching/explosive_arrow"]
    },
    'apotheosis:iron_mining_arrow': {
      value:1,reason:'铁镐、木棍、羽毛制 12 支。村庄模块配方，采矿效果待实测。',
      sources:["minecraft:arrows","apotheosis:fletching/iron_mining_arrow"]
    },
    'apotheosis:diamond_mining_arrow': {
      value:2,reason:'钻石镐、木棍、羽毛制 24 支。村庄模块配方，采矿效果待实测。',
      sources:["minecraft:arrows","apotheosis:fletching/diamond_mining_arrow"]
    }
  };
}

function generate(rows=extract(),dec=decisions()) {
  const existing=existingPrices();
  assert.equal(existing.size,257);
  assert.equal(rows.length,23);
  assert.equal(new Set(rows.map(r=>r.id)).size,rows.length,'Duplicate extracted item');
  assert.deepEqual(Object.keys(dec).sort(),rows.map(r=>r.id).sort());
  const items={};
  for(const row of rows) {
    const d=dec[row.id];
    assert(!existing.has(row.id),'Existing price '+row.id);
    assert(d.value===null || Number.isFinite(d.value) && d.value>0,row.id);
    assert(typeof d.reason==='string' && d.reason.trim() && Array.isArray(d.sources) &&
      d.sources.length && d.sources.every(s=>typeof s==='string' && s.trim()),row.id);
    items[row.id]={...d,sources:[...new Set([...(row.source?[row.source]:[]),...d.sources])]};
  }
  const result={schema:1,items};
  additional(result); // Same input rules used by the whole-building preview.
  return result;
}

function preview(maps,price) {
  const baseline=require('../loot-budget/results.json').scenarios;
  const layouts=[...require('../loot-valuation/building/layouts.json'),require('../loot-budget/palace.json')];
  return maps.map((tables,i)=>{
    const get=measure(tables,price);
    return {includeOptional:!!i,buildings:['plague_asylum','shiraz_palace'].map(name=>{
      const key='dungeons_arise:'+name;
      const result=summarize(layouts.filter(r=>r.structure===key),get,price);
      const old=baseline[i].buildings.find(b=>b.structure===key);
      assert.deepEqual(result.before,old.before,'Pricing must not alter raw probabilities');
      assert.deepEqual(result.references,old.references);
      return {structure:key,known:result.known,pending:result.pending,
        unpricedGearArrowUnits:result.unpricedUnits['silentgear:arrow']};
    })};
  });
}

function report() {
  const {sources,paths,dustPaths,tables,maps}=evidence();
  const rows=extract(),spec=generate(rows),price=additional(spec);
  const comparisons={};
  for(const sample of external.samples.filter(s=>Object.hasOwn(targets,s.id))) {
    const {items,complete}=analyzeTable(tables,sample.table);
    assert(complete);
    let known=0,delta=0;
    for(const [id,item] of items) {
      const v=price(id);
      assert(Number.isFinite(v),id);
      if(readPrice(id)===undefined)delta+=item.expected*v;
      else known+=item.expected*v;
    }
    assert.equal(round(known),sample.knownValue);
    comparisons[sample.id]={baseline:round(known),candidateAdded:round(delta),preview:round(known+delta)};
  }
  const original=analyzeTable(tables,'minecraft:chests/bastion_treasure').items;
  const arcExtra=original.get('minecraft:ancient_debris').expected*(sources.arc.perDebris-1)*price('minecraft:netherite_scrap');
  const assumed={ironBlock:9*price('minecraft:iron_ingot'),gilded:sources.goldFromCrushing,
    debris:price('minecraft:netherite_scrap'),ingot:4*price('minecraft:netherite_scrap'),
    crimsonDust:price('silentgear:crimson_steel_ingot')};
  assert.deepEqual(Object.values(assumed),['minecraft:iron_block','minecraft:gilded_blackstone',
    'minecraft:ancient_debris','minecraft:netherite_ingot','silentgear:crimson_steel_dust'].map(price));
  return {schema:1,sources,external:rows.filter(r=>r.kind==='external'),arrows:paths,crimsonDustWda:dustPaths,
    comparisons,wholeBuildings:preview(maps,price),alternativeArcFurnace:{extraBeforeEnergy:round(arcExtra),
      bastionTreasure:round(comparisons.nether_bastion_treasure.preview+arcExtra)}};
}

if(require.main===module) {
  const args=process.argv.slice(2);
  assert(args.length===0 || (args.length===1 && args[0]==='--write'));
  const results={'prices.json':generate(),'evidence.json':report()};
  for(const [name,obj] of Object.entries(results)) {
    const text=JSON.stringify(obj,null,2)+'\n';
    const file=path.join(__dirname,name);
    if(args.length)fs.writeFileSync(file,text);
    else assert.equal(fs.readFileSync(file,'utf8').replaceAll('\r\n','\n'),text,'Outdated '+name);
  }
  console.log(results['evidence.json'].comparisons);
}
module.exports={extract,decisions,existingPrices,generate,report};
