'use strict';
// Pinned SRG instructions, not a runtime trace. Reuse the tower audit for GemRegistry,
// GemLootPoolEntry.findPlayer, rarity clamps and the Placebo predicate overload.
const assert = require('node:assert/strict');
const {inspect} = require('../pumpkin-review/audit-pumpkin-review.cjs');
const {ordered} = require('../pumpkin-review/verify-pumpkin-paths.cjs');
const {checkBytecode} = require('../apo-tower-review/audit-apo-tower.cjs');

const adventure = 'dev.shadowsoffire.apotheosis.adventure.';
const loot = adventure + 'loot.';
const source = 'net.minecraft.world.level.storage.loot.';
const names = {
  forge: 'net.minecraftforge.common.ForgeHooks',
  chest: 'net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity',
  table: source + 'LootTable', sub: source + 'entries.LootTableReference',
  context: source + 'LootContext', builder: source + 'LootContext$Builder',
  config: adventure + 'AdventureConfig', matcher: adventure + 'AdventureConfig$LootPatternMatcher',
  convert: loot + 'AffixConvertLootModifier', extra: loot + 'AffixLootModifier', gem: loot + 'GemLootModifier',
  category: loot + 'LootCategory', controller: loot + 'LootController', entry: loot + 'AffixLootEntry',
  pool: loot + 'AffixLootPoolEntry', hook: loot + 'AffixHookLootModifier',
  warden:'dev.shadowsoffire.apotheosis.ench.objects.WardenLootModifier',
};
const lists = ['Equipment Type Overrides', 'Affix Item Loot Rules', 'Affix Convert Loot Rules',
  'Gem Loot Rules', 'Affix Convert Rarities', 'Gem Dimensional Rarities'];

function methods(srg, apotheosis) {
  const classes = Object.values(names);
  const forge = inspect(srg,classes.filter(c => c.startsWith('net.')));
  const apo = inspect(apotheosis,classes.filter(c => !c.startsWith('net.')));
  return (key,method) => (names[key].startsWith('net.') ? forge : apo).code(names[key],method);
}

function defaults(load) {
  return Object.fromEntries(lists.map(label => {
    const start = load.findIndex(l => l.endsWith('// String ' + label));
    const end = load.findIndex((l,i) => i > start && l.includes('Configuration.getStringList:'));
    assert(start >= 0 && end > start, 'Missing config list ' + label);
    const body = load.slice(start,end);
    const values = body.flatMap(l => {
      const hit = l.match(/\/\/ String ([^ ]+\|[^ ]+)$/);
      return hit ? [hit[1]] : [];
    });
    assert(values.length && values.length === body.filter(l => l.endsWith('aastore')).length, 'Invalid list ' + label);
    return [label,values];
  }));
}

function paths(code, tower) {
  const checked = [];
  function expect(key,method,...markers) {
    const body = code(key,method);
    ordered(body,...markers);
    checked.push(key + '.' + method);
    return body;
  }
  expect('chest','m_59640_','LootDataManager.m_278676_', 'aconst_null','putfield',
    'LootContextParams.f_81460_', 'ifnull', 'Player.m_36336_', 'LootParams$Builder.m_287239_',
    'LootContextParams.f_81455_', 'LootContextParamSets.f_81411_', 'LootTable.m_287188_');
  expect('table','m_287188_','LootContext$Builder."<init>"','LootContext$Builder.m_287259_','m_230922_');
  expect('builder','m_287259_','queriedLootTableId','LootContext."<init>"');
  const top = expect('table','m_230922_', 'm_79131_', 'getLootTableId', 'ForgeHooks.modifyLoot');
  assert.equal(top.filter(l => l.includes('ForgeHooks.modifyLoot')).length,1);
  expect('forge','modifyLoot','LootContext.setQueriedLootTableId','LootModifierManager.getAllLootMods',
    'Iterator.hasNext','IGlobalLootModifier.apply','goto','areturn');
  expect('context','setQueriedLootTableId','queriedLootTableId','ifnonnull','ifnull',/putfield.*queriedLootTableId/);
  const sub = expect('sub','m_6948_', 'LootDataResolver.m_278676_', 'LootTable.m_79131_');
  const raw = expect('table','m_79131_', 'LootPool.m_79053_');
  assert(!sub.concat(raw).some(l => /ForgeHooks.modifyLoot|m_230922_|setQueriedLootTableId/.test(l)),
    'Unexpected subtable modifier pass');

  expect('matcher','parse','String.lastIndexOf','String.indexOf','Float.parseFloat','Pattern.compile');
  expect('matcher','matches','ResourceLocation.m_135827_','String.equals','ResourceLocation.m_135815_',
    'Pattern.matcher','Matcher.matches');
  const common = ['Apotheosis.enableAdventure','ifne','areturn'];
  const rules = ['List.iterator','Iterator.hasNext','LootContext.getQueriedLootTableId','LootPatternMatcher.matches'];
  // In these exact binaries the match exits the rule loop even when the probability check fails.
  const roll = ['RandomSource.m_188501_', 'LootPatternMatcher.chance','fcmpg'];
  const conversion = expect('convert','doApply', ...common, 'AFFIX_CONVERT_LOOT_RULES', ...rules, /ifeq\s+175$/,
    'AFFIX_CONVERT_RARITIES','ServerLevel.m_46472_','ResourceKey.m_135782_', 'Map.get',
    'LootContext.m_78945_', 'ObjectArrayList.iterator','Iterator.hasNext',/ifeq\s+172$/,
    'LootCategory.forItem','LootCategory.isNone',/ifne\s+169/,'AffixHelper.getAffixes','Map.isEmpty',
    /ifeq\s+169/, ...roll, /ifgt\s+169$/, 'LootRarity.random','LootController.createLootItem',
    /169: goto\s+90$/, /172: goto\s+178$/, /175: goto\s+17$/, 'areturn');
  assert(!conversion.some(l => /findPlayer|AffixLootRegistry|createRandomLootItem/.test(l)), 'conversion gate changed');
  expect('category','forItem','TYPE_OVERRIDES','Map.get','isValid','NONE');
  expect('controller','createLootItem','LootCategory.forItem','LootCategory.isNone','createLootItem:',
    'LootRarity.getRules','LootRarity$LootRule.execute');
  expect('extra','doApply', ...common, 'AFFIX_ITEM_LOOT_RULES', ...rules, /ifeq\s+128$/,
    ...roll,/ifgt\s+131$/,'GemLootPoolEntry.findPlayer','ifnonnull','areturn',
    'LootController.createRandomLootItem','ItemStack.m_41619_',/ifeq\s+107$/, /goto\s+131$/,
    'String apoth_rchest','ObjectArrayList.add',/125: goto\s+131$/, /128: goto\s+17$/, 'areturn');
  expect('controller','createRandomLootItem','AffixLootRegistry.INSTANCE','Player.m_36336_',
    'IDimensional.matches','IStaged.matches','AffixLootRegistry.getRandomItem','ifnonnull',
    'ItemStack.f_41583_','areturn','LootRarity.random','AffixLootEntry.getStack','createLootItem');
  expect('entry','lambda$static$5','PlaceboCodecs.setOf','String dimensions','Codec.fieldOf','String min_rarity','String max_rarity');
  expect('entry','AffixLootEntry',/putfield.*dimensions/);
  expect('entry','getDimensions','Field dimensions','areturn');
  expect('gem','doApply', ...common, 'GEM_LOOT_RULES', ...rules,/ifeq\s+133$/,
    ...roll,/ifgt\s+136$/,'GemLootPoolEntry.findPlayer','ifnonnull','areturn','LootContext.m_78945_',
    'IDimensional.matches','IStaged.matches','GemRegistry.createRandomGemStack','ObjectArrayList.add',
    /130: goto\s+136$/, /133: goto\s+17$/, 'areturn');
  expect('pool','m_6948_', 'Field entries','List.isEmpty',/ifeq\s+60$/,'GemLootPoolEntry.findPlayer',
    'ifnonnull','return','rarityLimit','LootRarity.random','LootController.createRandomLootItem',
    /goto\s+178$/, 'ItemStack.m_41619_',/ifne\s+192$/,'Consumer.accept');
  expect('hook','doApply','LootContextParams.f_81463_', 'LootContext.m_78936_', 'ifeq', 'SocketedGems.modifyLoot');
  expect('warden','<clinit>','String entities/warden','WARDEN_TABLE_ID');
  expect('warden','doApply','WARDEN_TABLE_ID','getQueriedLootTableId','ResourceLocation.equals','ifeq');
  const load = expect('config','load','String Affix Item Loot Rules','AFFIX_ITEM_LOOT_RULES',
    'String Gem Loot Rules','GEM_LOOT_RULES','String Affix Convert Loot Rules','AFFIX_CONVERT_LOOT_RULES',
    'String Affix Convert Rarities','AFFIX_CONVERT_RARITIES','String Gem Dimensional Rarities','GEM_DIM_RARITIES');
  return {checked, sharedTowerChecks:checkBytecode(tower.apo,tower.placebo).checked, defaultLists:defaults(load)};
}

module.exports = {methods, paths, lists};
