'use strict';
// Use the shared pinned loader and verify the additional paths used by this audit.
const assert=require('node:assert/strict');
const {inspect}=require('../pumpkin-review/audit-pumpkin-review.cjs');
const {inputs,buildEvidence,verifyInstance}=require('../loot-injection-review/audit-loot-injection.cjs');
const tower=require('../apo-tower-review/audit-apo-tower.cjs');
const {sha256}=require('../loot-injection-review/loot-injection-review.json');

function runtime({checkInstance=false}={}) {
  const src=inputs();
  assert.deepEqual(tower.main(src.shared),require('../apo-tower-review/apo-tower-review.json'));
  const injection=buildEvidence(src);
  assert.deepEqual(injection,require('../loot-injection-review/loot-injection-review.json'));
  if(checkInstance)assert.equal(verifyInstance(src.config,injection.bytecode.defaultLists),6);
  const file=process.env.MOZU_APO_JAR||'C:/mods/Apotheosis-1.20.1-7.4.8.jar';
  const forge=process.env.MOZU_FORGE_SRG_JAR||require('../pumpkin-review/audit-pumpkin-review.cjs').forgeDefault('srg');
  const prefix='dev.shadowsoffire.apotheosis.adventure.';
  const cut='socket.gem.cutting.GemCuttingMenu',upgrade=cut+'$RarityUpgrade';
  const types=[cut,upgrade,'socket.gem.GemInstance','socket.gem.Gem','socket.gem.bonus.AttributeBonus',
    'socket.SocketingRecipe','socket.AddSocketsRecipe','socket.WithdrawalRecipe','loot.GemLootModifier',
    'loot.GemLootPoolEntry','affix.salvaging.SalvagingMenu','compat.GameStagesCompat','compat.GameStagesCompat$Inner'];
  const ingredient='dev.shadowsoffire.apotheosis.util.GemIngredient';
  const jar=inspect(file,[...types.map(s=>prefix+s),ingredient]);
  const table='net.minecraft.world.level.storage.loot.LootTable';
  const vanilla=inspect(forge,[table,table.slice(0,-5)+'Pool']);
  const verified=[];
  function check(api,c,m,...tokens) {
    const lines=api.code(c,m).map(x=>x.replace(/\s+/g,' '));
    let i=0;
    for(const token of tokens) {
      while(i<lines.length && !lines[i].includes(token))i++;
      assert(i<lines.length,c+'.'+m+' missing step '+token);
      i++;
    }
    verified.push(c.split('.').pop()+'.'+m);
    return lines;
  }
  const read=(c,m,...tokens)=>check(jar,prefix+c,m,...tokens);
  read(cut,'<clinit>','GemCuttingMenu$RarityUpgrade','List.add');
  read(cut,'m_6366_','Recipe.matches','Recipe.getResult','Recipe.decrementInputs','setStackInSlot');
  read(cut,'getDustCost','iconst_1','LootRarity.ordinal','iconst_2','imul','iadd','ireturn');
  read(cut,'isValidMaterial','RarityRegistry.getMaterialRarity','ordinal','ordinal','isub','Math.abs','iconst_1','if_icmpgt');
  read(upgrade,'matches','isValidUnsocketed','isValidUnsocketed','GemInstance.gem','GemInstance.gem','if_acmpne',
    'GemInstance.rarity','GemInstance.rarity','if_acmpeq','isMaxRarity','iconst_0','ireturn','GEM_DUST','getDustCost','if_icmpge',
    'RarityRegistry.isMaterial','getMaterialRarity','if_acmpne','iconst_3','if_icmplt',
    'RarityRegistry.next','if_acmpne','iconst_1','if_icmplt','RarityRegistry.prev','if_acmpne','bipush 9','if_icmplt');
  read(upgrade,'getResult','ItemStack.m_41777_','AffixHelper.getRarity','RarityRegistry.next','AffixHelper.setRarity');
  read(upgrade,'decrementInputs','iconst_1','m_41774_','getDustCost','m_41774_','iconst_1','m_41774_',
    'iconst_3','RarityRegistry.next','iconst_1','bipush 9','m_41774_');
  read('socket.gem.GemInstance','isMaxRarity','Gem.getMaxRarity','if_acmpne');
  read('socket.gem.Gem','Gem','aconst_null','Optional.orElse','stages:',
    'RarityRegistry.getValues','iconst_0','List.get','Stream.filter','Stream.min',
    'RarityRegistry.getValues','iconst_0','List.get','Stream.filter','Stream.max');
  read('socket.gem.bonus.AttributeBonus','supports','values:','Map.containsKey');
  read('compat.GameStagesCompat','hasStage','STAGES_LOADED','ifeq','ifnull','Inner.hasStage','iconst_1');
  read('compat.GameStagesCompat$Inner','hasStage','GameStageHelper.hasAnyOf');
  read('socket.gem.Gem','canApplyTo','isUnique','SocketHelper.getGems','streamValidGems','List.contains','iconst_0','isValidIn');
  read('socket.AddSocketsRecipe','m_5818_','LootCategory.isNone','SocketHelper.getSockets','getMaxSockets','if_icmpge','Ingredient.test');
  read('socket.AddSocketsRecipe','m_5874_','SocketHelper.getSockets','iconst_1','iadd','SocketHelper.setSockets');
  read('socket.SocketingRecipe','m_5818_','isValidUnsocketed','hasEmptySockets','CanSocket','IEventBus.post','canApplyTo');
  read('socket.SocketingRecipe','m_5874_','getFirstEmptySocket','GemInstance.socketed','SocketHelper.setGems','ModifyResult','IEventBus.post');
  read('socket.WithdrawalRecipe','onCraft','GemInstance.gemStack','Player.m_36356_','ifne','Block.m_49840_','SocketHelper.setGems');
  check(jar,ingredient,'test','AffixHelper.getRarity','Adventure$Items.GEM','isBound','rarity:','if_acmpne');
  const menu='affix.salvaging.SalvagingMenu';
  read(menu,'getSalvageCounts','OutputData.min','OutputData.max','ItemStack.m_41763_','ifeq');
  read(menu,'getSalvageCount','getSalvageCounts','iconst_1','iconst_1','iadd','RandomSource.m_216339_');
  read(menu,'salvageItem','findMatch','getOutputs','getSalvageCount','m_41764_');
  read('loot.GemLootModifier','doApply','getQueriedLootTableId','chance:','fcmpg','ifgt','findPlayer','ifnonnull','areturn',
    'LootContext.m_78945_','IDimensional.matches','IStaged.matches','createRandomGemStack','ObjectArrayList.add');
  const entry=read('loot.GemLootPoolEntry','m_6948_','findPlayer','ifnonnull','return','IDimensional.matches',
    'IStaged.matches','GemRegistry.getRandomItem','LootRarity.random','Gem.clamp','createGemStack','Consumer.accept');
  // Empty pool is a risk for this native branch, unlike the guarded frame/GLM helper.
  const body=entry.slice(entry.findIndex(l=>l.includes('GemRegistry.getRandomItem')),entry.findIndex(l=>l.includes('Gem.clamp')));
  // The only null check selects an entry-specific rarity limit, not the selected gem.
  const guards=body.flatMap((line,i)=>/if(non)?null/.test(line)?[body[i-1]]:[]);
  assert.equal(guards.length,1);
  assert.match(guards[0],/Field rarityLimit:/);
  check(vanilla,table.slice(0,-5)+'Pool','m_79053_','NumberProvider.m_142683_','NumberProvider.m_142688_','fmul','Mth.m_14143_','iadd');
  check(vanilla,table,'m_287188_','List.isEmpty','Tried to over-fill a container','Logger.warn','return','Container.m_6836_');
  return {jar:src.shared.jar,evidence:{sha256,verified}};
}
module.exports={runtime};
