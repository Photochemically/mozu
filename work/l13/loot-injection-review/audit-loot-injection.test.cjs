'use strict';
// No green skip on missing binaries. Every negative mutates the actual reader inputs or method body.
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const A = require('./audit-loot-injection.cjs');
const P = require('./verify-loot-paths.cjs');
const input = A.inputs();
const evidence = A.buildEvidence(input);
const config = evidence.bytecode.defaultLists;
const mapId = 'dungeons_arise:chests/merchant_campsite/merchant_campsite_map';
const smith = 'minecraft:chests/village/village_weaponsmith';
const map = evidence.tables[mapId];
const loot = config['Affix Item Loot Rules'].map(A.parseRule);

function omit(key, method, marker) {
  let hits = 0;
  const code = (k,m) => input.code(k,m).filter(line => {
    if (key!==k || method!==m || !line.includes(marker)) return true;
    hits++;
    return false;
  });
  assert.throws(()=>P.paths(code,input.shared), /out-of-order|conversion gate|Invalid list/);
  assert(hits>0);
}

test('重算证据，实际检查 Forge、Apotheosis 和 Placebo',()=>{
  assert.deepEqual(evidence,JSON.parse(fs.readFileSync(path.join(__dirname,'loot-injection-review.json'),'utf8')));
  assert.equal(evidence.bytecode.checked.length,24);
  assert.equal(evidence.bytecode.sharedTowerChecks.length,13);
});
test('原件默认值按真实配置块读取，缺失、重复和顺序漂移可被发现',()=>{
  const raw=P.lists.map(k=>' S:"'+k+'" <\r\n'+config[k].join('\r\n')+'\r\n >').join('\r\n');
  assert.deepEqual(A.configuredLists(raw), config);
  assert.throws(()=>A.configuredLists(raw+'\n'+raw),/Expected one/);
  assert.throws(()=>A.configuredLists(raw.replace('Gem Loot Rules','other')), /Expected one/);
  assert.notDeepEqual(A.configuredLists(raw.replace('0.35','0.17')),config);
  omit('config','load','|common|mythic');
});
test('命名空间和路径都须完整匹配，不能按子串命中',()=>{
  const rule=A.parseRule('minecraft:chests.*|0.35');
  assert(A.matchesRule(rule,A.VANILLA));
  assert(!A.matchesRule(rule,'minecraft:some_chests/a'));
  assert(!A.matchesRule(rule,'dungeons_arise:chests/a'));
  assert(!A.matchesRule(A.parseRule('chests|1'),'minecraft:chests/a'));
  assert(A.matchesRule(A.parseRule('.*chests.*|0.3'),mapId));
  assert.throws(()=>A.parseRule('.*|0.35x'));
  assert.throws(()=>A.parseRule('.*'));
  omit('matcher','matches','Matcher.matches');
});
test('只取首个命中，原版与 WDA 分别用各自的顶层规则',()=>{
  assert.equal(A.firstMatch(loot,mapId).chance,0.3);
  assert.equal(A.firstMatch(loot,A.VANILLA).chance,0.35);
  assert.equal(A.firstMatch(loot,'minecraft:blocks/stone'),null);
  assert.deepEqual(map.whenTopLevel,{conversionThreshold:0.35,extraThreshold:0.3,gemThreshold:0.20});
  assert.equal(evidence.tables[A.VANILLA].whenTopLevel.gemThreshold,0.25);
  assert.equal(evidence.tables[smith].whenTopLevel,undefined);
  omit('extra','doApply','125: goto');
});
test('方块规则阈值为零，比较边界包含浮点零',()=>{
  const rule=A.firstMatch(config['Affix Convert Loot Rules'].map(A.parseRule),'minecraft:blocks/stone');
  assert.equal(rule.chance,0);
  assert(!A.passesRoll(rule,2**-24));
  assert(A.passesRoll(rule,0));
  assert(A.passesRoll({chance:0.35},Math.fround(0.35)));
  assert(!A.passesRoll(null,0));
  omit('convert','doApply','ifgt');
});
test('顶层清单修改、原始子表调用和只写一次的表 ID 均核对指令',()=>{
  omit('table','m_230922_','ForgeHooks.modifyLoot');
  omit('context','setQueriedLootTableId','ifnonnull');
  omit('sub','m_6948_','m_79131_');
  omit('forge','modifyLoot','IGlobalLootModifier.apply');
  assert.throws(()=>P.paths((k,m)=>k==='sub'?[...input.code(k,m),'99: ForgeHooks.modifyLoot']:input.code(k,m),
    input.shared),/Unexpected subtable/);
});
test('三路径顺序和 JSON 条件均来自原件',()=>{
  assert.deepEqual(evidence.modifierList.entries.slice(0,3),
    ['apotheosis:affix_conversion','apotheosis:affix_loot','apotheosis:gems']);
  for (const target of ['global_loot_modifiers','affix_loot']) {
    assert.throws(()=>A.globalModifiers({read(file) {
      const obj=JSON.parse(input.shared.jar.read(file));
      if (file.endsWith('/'+target+'.json')) {
        if (obj.entries) obj.entries.reverse();
        else obj.conditions.push({condition:'test'});
      }
      return Buffer.from(JSON.stringify(obj));
    }}),/Modifier type|modifier order/);
  }
});
test('转换按候选栈循环，必须检查已有词缀和类别',()=>{
  for (const op of ['ObjectArrayList.iterator','LootCategory.isNone','AffixHelper.getAffixes','Map.isEmpty'])
    omit('convert','doApply',op);
  assert.throws(()=>P.paths((k,m)=>k==='convert'?[...input.code(k,m),'99: findPlayer']:input.code(k,m),
    input.shared),/conversion gate/);
});
test('额外装备与宝石各检查玩家，运气来源和空栈分支不能互换',()=>{
  for (const k of ['gem','extra']) omit(k,'doApply','findPlayer');
  for (const op of ['Player.m_36336_','ItemStack.f_41583_','IDimensional.matches','IStaged.matches'])
    omit('controller','createRandomLootItem',op);
  omit('gem','doApply','LootContext.m_78945_');
  omit('chest','m_59640_','LootContextParams.f_81455_');
});
test('检查实际候选库，反例增加空维度定义和口袋限定项',()=>{
  assert.equal(evidence.affixEntries.total,100);
  omit('entry','lambda$static$5','String dimensions');
  assert.equal(evidence.affixEntries.unrestricted,0);
  assert.equal(evidence.affixEntries.pocket,0);
  assert(evidence.affixEntries.overworld>0);
  assert.equal(evidence.gems.pocket,13);
  assert(A.dimMatches(null,A.POCKET_DIM));
  assert(A.dimMatches(['overworld'],'minecraft:overworld'));
  for (const dimensions of [[],[A.POCKET_DIM]]) {
    const fake={names:['data/apotheosis/affix_loot_entries/extra.json'],
      read:()=>Buffer.from(JSON.stringify({dimensions,weight:1}))};
    assert.equal(A.candidates(fake,'affix_loot_entries').pocket,1);
  }
});
test('缺失必填维度字段不能静默按全维度处理',()=>{
  const fake={names:['data/apotheosis/affix_loot_entries/malformed.json'],
    read:()=>Buffer.from(JSON.stringify({weight:1}))};
  assert.throws(()=>A.candidates(fake,'affix_loot_entries'),/invalid dimensions/);
});
test('维度钳制键只随维度变化，口袋与主世界分开',()=>{
  assert.equal(evidence.conversionClamp,null);
  assert.equal(evidence.gemClamp,null);
  const ranges=config['Affix Convert Rarities'];
  assert.deepEqual(A.clamp(ranges,'minecraft:overworld'),['common','rare']);
  assert.deepEqual(A.clamp([...ranges,A.POCKET_DIM+'|common|rare'],A.POCKET_DIM),['common','rare']);
  omit('convert','doApply','AFFIX_CONVERT_RARITIES');
});
test('真实模板按物理箱位计数，预装与未绑定表另计',()=>{
  const rows=Object.values(evidence.templates);
  assert.deepEqual(rows.map(t=>[t.templates,t.chests,t.barrels,t.withLootTable,t.withItemsField]),
    [[12,4,5,9,0],[20,3,3,6,0],[34,6,19,25,0]]);
  const sample={palette:[{Name:'minecraft:barrel'}],blocks:[{state:0},{state:0,nbt:{Items:[{Count:1}]}}]};
  const stats=A.inventory([sample]);
  assert.equal(stats.withoutTable,2);
  assert.equal(stats.withPresetItems,1);
  assert.equal(stats.withLootTable,0);
});
test('商人营地必须跟进原版子表，荆棘塔和修道院均有真实对照',()=>{
  assert.deepEqual(map.subTables,[smith]);
  assert(!map.items.includes('minecraft:iron_sword'));
  assert(map.equipmentHintsIncludingChildren.includes('minecraft:iron_sword'));
  assert(map.equipmentHintsIncludingChildren.includes('minecraft:leather_boots'));
  assert.deepEqual(evidence.tables[A.VANILLA].equipmentHintsIncludingChildren,[]);
  assert.deepEqual(evidence.tables['dungeons_arise:chests/monastery/monastery_barrels'].tags,['minecraft:fishes']);
  assert(evidence.tables['dungeons_arise:chests/thornborn_towers/thornborn_towers_top_treasure'].subTables.includes(A.VANILLA));
});
test('拒绝引用环，嵌套子表不能被忽略',()=>{
  const table={pools:[{entries:[{type:'minecraft:group',children:[{type:'minecraft:loot_table',name:mapId}]}]}]};
  assert.throws(()=>A.graph([mapId],()=>table,config),/Cyclic table/);
});
test('候选提示服从配置覆盖，不能凭名称后缀认定运行时类别',()=>{
  assert.equal(A.equipmentHint('minecraft:iron_sword',{'minecraft:iron_sword':'none'}),false);
  assert.equal(A.equipmentHint('foreign:rainbow',{}),false);
  assert.equal(A.equipmentHint('minecraft:iron_ingot',{}),false);
  assert.equal(A.equipmentHint('minecraft:iron_horse_armor',{}),false);
  omit('category','forItem','TYPE_OVERRIDES');
});
test('神化塔原表、展示框和外部注入分开；原表空候选不发词缀装备',()=>{
  const t=evidence.tables[A.TOWER];
  assert.equal(t.whenTopLevel.gemThreshold,0.20);
  assert(t.items.includes('minecraft:diamond'));
  assert.deepEqual(t.nativeEntries.map(x=>x.type),['apotheosis:random_gem','apotheosis:random_affix_item']);
  assert.equal(t.nativeEntries[1].max_rarity,'rare');
  assert(!Object.hasOwn(t.nativeEntries[1],'entries'));
  omit('pool','m_6948_','LootController.createRandomLootItem');
  omit('pool','m_6948_','ItemStack.m_41619_');
});
