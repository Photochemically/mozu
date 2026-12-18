'use strict';
// B4 未定价物品候选单价 · 自动化回归。
// 覆盖：漏项、重复 ID、与既有价格冲突、null 值、复算一致性、来源/期望/概率保留。
const test = require('node:test');
const assert = require('node:assert/strict');

const { extract, decisions, existingPrices, generate, report } = require('./prices.cjs');
const prices = require('./prices.json');

const ARROW_IDS = [
  'silentgear:arrow',
  'apotheosis:obsidian_arrow',
  'apotheosis:broadhead_arrow',
  'apotheosis:explosive_arrow',
  'apotheosis:iron_mining_arrow',
  'apotheosis:diamond_mining_arrow',
];

test('提取覆盖 23 项：堡垒 10 + 矿井 6 + 图书馆 1 + 地牢 6 箭', () => {
  const rows = extract();
  assert.equal(rows.length, 23);
  const byId = new Map(rows.map(r => [r.id, r]));
  assert.equal(byId.size, 23, 'no duplicate ids');
  const kindCount = {};
  for (const r of rows) kindCount[r.kind] = (kindCount[r.kind] || 0) + 1;
  assert.equal(kindCount.external, 17);
  assert.equal(kindCount.arrow, 6);
  for (const id of ARROW_IDS) assert(byId.has(id), 'missing arrow ' + id);
});

test('外部来源保留来源表、期望件数与概率（抽样核对）', () => {
  const byId = new Map(extract().map(r => [r.id, r]));
  const netherite = byId.get('minecraft:netherite_ingot');
  assert.equal(netherite.source, 'minecraft:chests/bastion_treasure');
  assert(Math.abs(netherite.expected - 0.45) < 1e-9);
  assert(Math.abs(netherite.atLeastOnce - 0.385875) < 1e-9);
  const torch = byId.get('minecraft:torch');
  assert.equal(torch.source, 'minecraft:chests/abandoned_mineshaft');
  assert(Math.abs(torch.expected - 7.65) < 1e-9);
  assert(Math.abs(torch.atLeastOnce - 0.657) < 1e-9);
  const eye = byId.get('minecraft:eye_armor_trim_smithing_template');
  assert.equal(eye.source, 'minecraft:chests/stronghold_library');
});

test('无重复 ID 且无与既有 158+99 项价格冲突', () => {
  const rows = extract();
  const existing = existingPrices();
  assert.equal(existing.size, 257);
  for (const r of rows) assert(!existing.has(r.id), 'conflict with existing price: ' + r.id);
  const raw=require('node:fs').readFileSync(require.resolve('./prices.json'),'utf8');
  assert.equal(raw.replaceAll('\r\n','\n'),JSON.stringify(generate(),null,2)+'\n');
});

test('value 为有限正数或 null，且每条都有 reason 与 sources', () => {
  for (const [id, d] of Object.entries(prices.items)) {
    assert(d.value === null || (Number.isFinite(d.value) && d.value > 0), 'bad value ' + id);
    assert(typeof d.reason === 'string' && d.reason.length > 0, 'missing reason ' + id);
    assert(Array.isArray(d.sources) && d.sources.length > 0, 'missing sources ' + id);
  }
});

test('无部件证据的标签箭保留 null，不按正常成品或零价计分', () => {
  assert.deepEqual(Object.keys(prices.items).filter(k=>prices.items[k].value===null),['silentgear:arrow']);
  for (const [id, d] of Object.entries(prices.items)) {
    assert.notEqual(d.value, 0, id + ' should not be zero (must be null if no basis)');
    if (d.value === null) assert(/无|依据|未知|待定/.test(d.reason), id + ' null needs reason');
  }
});

test('复算一致性：generate() 与 prices.json 逐字段一致', () => {
  assert.deepEqual(generate(), prices);
  assert.equal(prices.schema, 1);
});

test('决策表与提取集一一对应，无多余或缺失决策', () => {
  const dec = decisions();
  const ids = new Set(extract().map(r => r.id));
  const decIds = new Set(Object.keys(dec));
  for (const id of ids) assert(decIds.has(id), 'missing decision ' + id);
  for (const id of decIds) assert(ids.has(id), 'extra decision ' + id);
});

test('下界合金链与深红钢粉的加工关系一致', () => {
  const g = prices.items;
  // 4 残骸/碎片 + 4 金锭(可再生) → 1 锭；碎片贡献 = 4 × 10 = 40。
  assert.equal(g['minecraft:netherite_ingot'].value, 40);
  assert.equal(g['minecraft:netherite_scrap'].value, 10);
  assert.equal(g['minecraft:ancient_debris'].value, 10);
  // 深红钢粉与锭同档（1:1 锤击）。
  assert.equal(g['silentgear:crimson_steel_dust'].value, 20);
});

test('审查输出逐项复现，四种堡垒箱均可提供首张升级模板',()=>{
  const r=report();
  assert.deepEqual(r,require('./evidence.json'));
  assert.deepEqual(r.sources.templateSources,{
    'minecraft:chests/bastion_treasure':1,'minecraft:chests/bastion_bridge':0.1,
    'minecraft:chests/bastion_other':0.1,'minecraft:chests/bastion_hoglin_stable':0.1
  });
  assert.equal(r.sources.goldFromCrushing,12);
  assert.equal(r.sources.arc.perDebris,2);
  assert.equal(r.alternativeArcFurnace.extraBeforeEnergy,5.4);
  assert.equal(r.comparisons.nether_bastion_treasure.preview,363.036871);
  assert.equal(r.alternativeArcFurnace.bastionTreasure,368.436871);
});

test('拒绝重复、漏项、零价、负价、空证据及基准价冲突',()=>{
  const rows=extract(),bad=rows.slice();
  bad[1]=bad[0];
  assert.throws(()=>generate(bad),/Duplicate/);
  assert.throws(()=>generate(rows.slice(1)));
  const id=rows[0].id;
  for(const patch of [{value:NaN},{value:0},{value:-1},{reason:' '},{sources:['']}]) {
    const d=decisions();
    Object.assign(d[id],patch);
    assert.throws(()=>generate(rows,d));
  }
  const dec=decisions(),existing='minecraft:iron_ingot';
  dec[existing]=dec[id];delete dec[id];
  assert.throws(()=>generate(rows.map(r=>r.id===id?{...r,id:existing}:r),dec),/Existing price/);
  const samples=structuredClone(require('../external-loot-review/results.json').samples);
  samples.find(s=>s.id==='overworld_mineshaft').pending[0].expected++;
  assert.throws(()=>extract(undefined,samples));
});

test('箭按实际 WDA 根表保留概率和期望，必需与可选成员分列',()=>{
  const [required,optional]=report().arrows;
  assert.deepEqual(required.active,['silentgear:arrow']);
  assert.deepEqual(optional.active,ARROW_IDS);
  assert.equal(required.rows.length,7);
  assert.deepEqual(required.rows.map(x=>x.table),optional.rows.map(x=>x.table));
  assert(!optional.rows.some(x=>x.table.includes('/monastery/')));
  assert(optional.rows.some(x=>x.table.endsWith('shiraz_palace_towers')));
  const cells=s=>s.rows.find(x=>x.table.endsWith('plague_asylum_cells'));
  assert(cells(required).perMemberHit>cells(optional).perMemberHit);
  for(const r of extract().filter(x=>x.kind==='arrow')) {
    assert.equal(r.origins.length,r.id==='silentgear:arrow'?14:7);
    for(const x of r.origins)assert(x.atLeastOnce>0 && x.atLeastOnce<=1 && x.expected>=x.atLeastOnce);
  }
});

test('跨表预览保留两个箭标签情景和宫殿未定价项，不改原始字典',()=>{
  const trials=report().wholeBuildings;
  assert.deepEqual(trials.map(t=>t.includeOptional),[false,true]);
  for (const trial of trials) {
    const [asylum,palace]=trial.buildings;
    assert.deepEqual(asylum.pending,['silentgear:arrow']);
    assert.equal(palace.pending.length,14);
    assert(palace.pending.includes('minecraft:netherite_chestplate'));
    assert(palace.pending.includes('silentgear:arrow'));
    assert(!palace.pending.includes('minecraft:netherite_ingot'));
    assert(palace.unpricedGearArrowUnits[0]>0);
  }
  assert.equal(existingPrices().size,257);
  assert(!existingPrices().has('minecraft:netherite_ingot'));
});

test('深红钢粉与镶金黑石按转换产物分类，只扣一次，外部箱不套等级',()=>{
  const {measure,building,plan,classify}=require('../loot-budget/budget.cjs');
  const {additional}=require('../loot-budget/analyze.cjs');
  const dust='silentgear:crimson_steel_dust',stone='minecraft:gilded_blackstone';
  assert.equal(classify(dust),'growth');
  assert.equal(classify(stone),'bulk');
  const t={pools:[dust,stone].map(name=>({rolls:1,entries:[{type:'item',name}]}))};
  const input=building(measure(new Map([['box',t]]),additional(prices)),{box:1});
  assert.equal(input.managed,32);
  const scope={kind:'exploration',fresh:true,size:'M',tier:2};
  assert.equal(plan(input,scope).after.growth,0);
  assert.equal(plan(input,scope).retained,12);
  assert(Math.abs(plan(input,{...scope,tier:3}).after.growth-0.2)<1e-10);
  assert.equal(plan(input,{...scope,kind:'external'}),null);
  assert.equal(plan(input,{...scope,kind:'gold'}),null);
  const hits=report().crimsonDustWda;
  assert.deepEqual(Object.keys(hits),['dungeons_arise:chests/foundry/foundry_treasure']);
  assert.match(Object.values(hits)[0].origins[0],/bastion_treasure > silentgear$/);
});

test('原件字节码区分黑曜石命中加成、阔头流血、部件箭数据',()=>{
  const {execFileSync}=require('node:child_process');
  const path=require('node:path');
  const {modsDir}=require('../loot-valuation/sources.cjs');
  const pins=require('../../mod-audit/manifest.json');
  const arrows='dev.shadowsoffire.apotheosis.village.fletching.arrows.';
  function bytecode(prefix,classes) {
    const file=pins.find(p=>p.file.startsWith(prefix)).file;
    return execFileSync('javap',['-c','-p','-classpath',path.join(modsDir(),file),...classes],{encoding:'utf8'});
  }
  const text=bytecode('Apotheosis-',['ObsidianArrowEntity','BroadheadArrowItem','BroadheadArrowEntity'].map(c=>arrows+c));
  assert.match(text,/m_36789_:[\s\S]*?double 1\.2\d*d\s+\d+: dmul[\s\S]*?m_36781_:[\s\S]*?AbstractArrow\.m_5790_:[\s\S]*?m_36781_:/);
  assert.match(text,/BroadheadArrowEntity\.bleed:[\s\S]*?MobEffects\.BLEEDING/);
  const gear=bytecode('silent-gear-',['net.silentchaos512.gear.item.gear.GearArrowItem']);
  assert.match(gear,/getRequiredParts\(/);
  assert.match(gear,/GearArrowEntity\.setArrowStack/);
});
