'use strict';
// B4 外部世界战利品基线 · 自动化回归测试。
// 用锁定原件重算全部样本与失落城市挂接事实，断言关键估值、注入拆分与叠加关系。
// 依赖 MOZU_MODS / MOZU_MC_JAR（见 DEPENDENCIES.md）。
const test = require('node:test');
const assert = require('node:assert/strict');

const { report, analyzeSample, crossSample, profiles } = require('./analyze.cjs');
const { effectiveTables, valueOf, shipScenario, ship } = require('./sources.cjs');
const { analyze: analyzeHooks, readDefaultChestLoot, inspect, floorAt, choices } = require('./hooks.cjs');
const { analyzeTable } = require('../loot-valuation/loot-table.cjs');
const { build } = require('../loot-valuation/build-injections.cjs');

const injections = build();
const tables = effectiveTables(injections);
const result = report(injections);
const sample = id => result.samples.find(s => s.id === id);

function near(a, b, eps = 1e-5) { assert.ok(Math.abs(a - b) < eps, `${a} != ${b}`); }

test('重算结果与 results.json 一致，13 个样本全部完整', () => {
  assert.deepEqual(result, require('./results.json'));
  assert.equal(result.samples.length, 13);
  assert(result.samples.every(s => s.complete && !s.warnings.length && !s.missing.length && !s.cycles.length));
});

test('外部结构已知分与第一阶段共享样本一致', () => {
  near(sample('overworld_dungeon').knownValue, 51.391085);
  near(sample('nether_fortress').knownValue, 59.519815);
  near(sample('end_city').knownValue, 98.90913);
});

test('新增外部结构单箱估值（废弃矿井 / 沙漠神殿 / 要塞图书馆 / 堡垒宝藏）', () => {
  near(sample('overworld_mineshaft').knownValue, 37.800604);
  near(sample('overworld_desert_pyramid').phaseOneKnown,54.761524);
  near(sample('overworld_desert_pyramid').knownValue,58.59379);
  near(sample('overworld_stronghold_library').phaseOneKnown,39.416667);
  near(sample('overworld_stronghold_library').knownValue,49.801282);
  near(sample('nether_bastion_treasure').phaseOneKnown,125.145602);
  near(sample('nether_bastion_treasure').knownValue,205.840046);
});

test('神秘遗物主世界 epic 池有两条高分候选，不叠加考古替换', () => {
  for (const id of ['overworld_dungeon', 'overworld_mineshaft', 'overworld_desert_pyramid']) {
    const s = sample(id);
    const earth = s.watch.find(r => r.item === 'enigmaticlegacy:earth_heart');
    const grail = s.watch.find(r => r.item === 'enigmaticlegacy:unholy_grail');
    assert.ok(earth && earth.value === 40, id + ' earth_heart');
    assert.ok(grail && grail.value === 40, id + ' unholy_grail');
    near(earth.atLeastOnce, 0.044995, 1e-4);
    near(grail.atLeastOnce, 0.006484, 1e-4);
  }
});

test('要塞图书馆、下界要塞、堡垒宝藏与末地城的注入贡献分列', () => {
  near(sample('overworld_stronghold_library').bySource.enigmaticlegacy.knownValue, 33.416667);
  assert(sample('nether_fortress').bySource.silentgear.knownValue > 20);
  assert(sample('nether_bastion_treasure').bySource.silentgear.knownValue > 45);
  assert(sample('end_city').bySource.enigmaticlegacy.knownValue > 30);
});

test('末地城 astral_dust 来自 EL end epic，约 29.1%', () => {
  const a = sample('end_city').watch.find(r => r.item === 'enigmaticlegacy:astral_dust');
  assert.ok(a && a.value === 20);
  near(a.atLeastOnce, 0.29146, 1e-4);
});

test('堡垒宝藏未定价的高价值条目不按零计（下界合金等）', () => {
  const s = sample('nether_bastion_treasure');
  for (const id of ['minecraft:netherite_ingot', 'minecraft:netherite_scrap', 'minecraft:ancient_debris', 'minecraft:netherite_upgrade_smithing_template']) {
    assert(s.unpriced.includes(id), id + ' should be unpriced');
  }
  assert.equal(s.unpriced.length,10);
  near(s.unknownCount,11.472063);
  const upgrade=s.pending.find(x=>x.item==='minecraft:netherite_upgrade_smithing_template');
  assert.equal(upgrade.atLeastOnce,1);
  assert(!s.unpriced.includes('minecraft:gold_block'));
  assert(!s.unpriced.includes('minecraft:spectral_arrow'));
});

test('失落城市包装 = 基础表 + 补给池，加法叠加且基础表保留', () => {
  near(sample('lostcity_wrapper').knownValue, sample('lostcity_base').knownValue + sample('lostcity_bonus').knownValue, 1e-6);
  near(sample('raildungeon_wrapper').knownValue, sample('raildungeon_base').knownValue + sample('raildungeon_bonus').knownValue, 1e-6);
  near(sample('lostcity_bonus').knownValue, 5.808);
  near(sample('raildungeon_bonus').knownValue, 11.125);
});

test('失落城市挂接条件与原件默认一致，仅替换为包装表', () => {
  const h = analyzeHooks();
  assert.equal(h.defaultCount, 37);
  assert.equal(h.moduleCount, 37);
  assert.equal(h.wrappers,35);
  assert.deepEqual(h.railPartMarkers,{rail_dungeon1:4,rail_dungeon2:0});
  assert.deepEqual(h.kinds, { city: 2, rail: 2, vanilla: 33 });
  assert.equal(h.bonusPools.city_bonus.chance, 0.6);
  assert.equal(h.bonusPools.rail_bonus.chance, 0.75);
});

test('跨来源重复获取清单覆盖越级与成长条目', () => {
  const dup = new Map(crossSample(result.samples).map(d => [d.item, d]));
  assert.equal(dup.get('enigmaticlegacy:earth_heart').samples.length, 3);
  assert(dup.get('minecraft:enchanted_golden_apple').samples.length >= 4);
  assert.equal(dup.get('silentgear:crimson_steel_ingot').samples.length, 2);
  assert(dup.get('minecraft:diamond_chestplate').samples.includes('nether_bastion_treasure'));
});

test('引擎只读复用：未知条目不按零计，且不完整的来源拒绝给分', () => {
  const r = analyzeTable(new Map([['t', { pools: [{ rolls: 1, entries: [{ type: 'item', name: 'mod:unknown' }] }] }]]), 't');
  assert(r.complete);
  assert.equal(analyzeSample(new Map(), { id: 'x', table: 'ghost' }).knownValue, null);
  assert.equal(valueOf('minecraft:netherite_ingot'), null);
});

test('丢失包装、改条件、基础表错挂和补给串线均会失败',()=>{
  const city=require('../../integration/modules/city_supplies.json'),original=readDefaultChestLoot();
  const wrapper='kubejs/data/expedition/loot_tables/city_wrappers/minecraft/chests/end_city_treasure.json';
  for(const mutate of [
    r=>delete r[wrapper],
    r=>r['kubejs/data/lostcities/lostcities/conditions/chestloot.json'].values[1].range='3,100',
    r=>r['kubejs/data/lostcities/lostcities/conditions/chestloot.json'].values[4].unexpected=true,
    r=>r[wrapper].pools[0].entries[0].name='minecraft:chests/buried_treasure',
    r=>r[wrapper].pools[1].entries[0].name='expedition:rail_bonus',
    r=>r[wrapper].pools.push(r[wrapper].pools[0])
  ]) {
    const resources=structuredClone(city.resources);
    mutate(resources);
    assert.throws(()=>inspect(original,resources));
  }
});
test('相对城市地面每六格一层，按 Java 负数向零截断，区间含边界',()=>{
  const hook=result.lostCitiesHook;
  assert.equal(floorAt(47,64),-2);
  assert.equal(floorAt(46,64),-3);
  assert.equal(floorAt(59,64),0);
  assert.equal(floorAt(88,64),4);
  for(const floor of [-101,-2,0,3,101])assert.equal(choices(hook,floor,'other').total,62);
  for(const floor of [-100,-3,4,100])assert.equal(choices(hook,floor,'other').total,70);
  for(const part of ['rail_dungeon1','rail_dungeon2']) {
    assert.equal(choices(hook,0,part).total,82);
    assert.equal(choices(hook,4,part).total,90);
  }
  assert.equal(choices(hook,4,'rail_dungeon12').total,70);
});
test('铁路补给有两次选择，普通与铁路补给不能对同一张包装表重复发放',()=>{
  const [a,b,c,d]=result.cityProfiles.weighted;
  near(a.simpleDungeon,30/62);
  near(a.endCity,1/62);
  near(b.endCity,1/70);
  near(c.railPoolHit,20/82*0.75);
  near(d.railPoolHit,20/90*0.75);
  near(d.anyBonusHit,(20*0.75+70*0.6)/90);
  near(a.scenarios[0].watch['enigmaticlegacy:astral_dust'],0.29146/62);
  assert.equal(result.cityProfiles.wrappers.length,35);
  assert.equal(sample('lostcity_wrapper').bySource['expedition:city_bonus'].knownValue,5.808);
  assert.equal(sample('raildungeon_wrapper').bySource['expedition:rail_bonus'].knownValue,11.125);
});
test('沉船文献保持两种情形，其他未解析子表不得悄悄降低基线',()=>{
  assert(!analyzeTable(tables,ship).complete);
  assert(!analyzeTable(shipScenario(tables,false),ship).items.has('enigmaticlegacy:tattered_tome'));
  const yes=analyzeTable(shipScenario(tables,true),ship);
  near(yes.items.get('enigmaticlegacy:tattered_tome').expected,0.3);
  for(const row of result.cityProfiles.weighted)
    near(row.scenarios[1].known-row.scenarios[0].known,1.2/row.totalWeight,0.000002);
  const broken=new Map(tables);
  broken.delete('minecraft:chests/village/village_tannery');
  assert.throws(()=>profiles(result.lostCitiesHook,broken),/Missing table/);
  const extra={tables:{'minecraft:chests/nonexistent':{pools:[]}}};
  assert.throws(()=>effectiveTables(extra),/Missing injection target/);
});
test('新增原版子表保留药水、号角与地图元数据，嵌套末地城不复制全局首开',()=>{
  for(const [id,item,tag] of [['buried_treasure','potion','set_potion'],
    ['pillager_outpost','goat_horn','set_instrument'],['underwater_ruin_big','map','set_name'],
    ['underwater_ruin_small','map','set_name']]){
    const r=analyzeTable(tables,'minecraft:chests/'+id);
    assert(r.complete && r.items.get('minecraft:'+item).flags.has(tag));
  }
  const wrapper='expedition:city_wrappers/minecraft/chests/end_city_treasure';
  const x=analyzeSample(tables,{table:wrapper,role:'wrapper',dimension:'host'});
  near(x.watch.find(i=>i.item==='enigmaticlegacy:astral_dust').atLeastOnce,0.29146);
  assert.equal(x.context.elEndCityFirstFlag,false);
  assert.equal(x.context.elVanillaChestPrefix,false);
  assert.equal(sample('end_city').context.elEndCityFirstFlag,true);
  assert(result.samples.every(x=>!x.context.elArchaeologyReplacement));
});
test('神化按查询 ID 与实际宿主分别审核，价值筛查和材料限制分开',()=>{
  const c=result.dimensionCandidates;
  assert.deepEqual(Object.values(c).map(x=>[x.equipment,x.gems]),[[17,15],[28,15],[20,15],[0,13],[0,13]]);
  assert.equal(sample('lostcity_base').context.scope,'component_only');
  assert.equal(sample('lostcity_wrapper').context.host,'profile_dependent');
  assert.equal(sample('lostcity_wrapper').context.extraEquipmentRequest,0.30);
  assert.equal(sample('lostcity_wrapper').context.gemRequest,0.20);
  assert.equal(sample('end_city').context.extraEquipmentRequest,0.35);
  assert.equal(sample('end_city').context.gemRequest,0.25);
  assert(result.crossSampleWatch.every(x=>x.samples.every(id=>sample(id).role==='full')));
  assert(sample('end_city').watch.some(x=>x.item==='minecraft:diamond_chestplate' && !x.restricted));
});

test('默认构建包含全部 38 份城市资源，关模块不残留包装或条件覆盖',()=>{
  const {assemble}=require('../../integration/build.cjs');
  const config=require('../../integration/config.json');
  const city=require('../../integration/modules/city_supplies.json');
  const on=assemble(config),off=assemble({...config,modules:{...config.modules,city_supplies:false}});
  assert.equal(Object.keys(city.resources).length,38);
  for(const [name,expected] of Object.entries(city.resources)) {
    assert.deepEqual(JSON.parse(on.files.get(name).content),expected);
    assert(!off.files.has(name));
  }
});

test('真实 Lost Cities 7.5.7 加载顺序、楼层字段、部件名与加权路径',()=>{
  const path=require('node:path'),{execFileSync}=require('node:child_process');
  const {modsDir}=require('../loot-valuation/sources.cjs');
  const jar=path.join(modsDir(),'lostcities-1.20-7.5.7.jar');
  const prefix='mcjty.lostcities.worldgen.',assets=prefix+'lost.cityassets.';
  const output=execFileSync('javap',['-J-Duser.language=en','-p','-c','-classpath',jar,
    prefix+'LostCityTerrainFeature',prefix+'LostCityTerrainFeature$2',
    assets+'ConditionContext',assets+'Condition',assets+'BuildingPart',
    prefix+'lost.regassets.data.DataTools','mcjty.lostcities.varia.Tools'],
    {encoding:'utf8',maxBuffer:8*1024*1024});
  function method(signature) {
    const begin=output.indexOf(signature);
    assert(begin>=0,signature);
    return output.slice(begin).split(/\r?\n\s*\r?\n/)[0];
  }
  assert(/GENERATE_LOOT:Z[\s\S]*createLoot:/.test(method('private void generateLoot(')));
  const create=method('public static void createLoot(');
  assert(/CHEST_WITHOUT_LOOT_CHANCE:F[\s\S]*getCityGroundLevel:[\s\S]*isub\s+\d+: bipush\s+6\s+\d+: idiv\s+\d+: istore\s+9/.test(create));
  assert(/iload\s+8\s+\d+: iload\s+9[\s\S]*ConditionTodo.getPart:[\s\S]*Condition.getRandomValue:/.test(create));
  assert(/iload_2\s+\d+: putfield\s+.*floor:I/.test(method('public '+assets+'ConditionContext(')));
  assert(/floor:I[\s\S]*if_icmplt[\s\S]*floor:I[\s\S]*if_icmpgt/.test(method('public boolean isRange(')));
  assert(/getPart:.*\s+.*Set.contains:/.test(output));
  assert(/String lostcities[\s\S]*m_135815_/.test(method('public static java.lang.String toName(')));
  assert(/Predicate.test:[\s\S]*List.add:[\s\S]*getRandomFromList:/.test(method('public java.lang.String getRandomValue(')));
  assert(/fadd[\s\S]*m_188501_[\s\S]*fmul[\s\S]*fsub/.test(method('getRandomFromList(net.minecraft.util.RandomSource,')));
});
