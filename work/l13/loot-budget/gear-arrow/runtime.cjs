'use strict';
// Verify the version-specific factory paths. Do not load Minecraft classes into Node.
const assert=require('node:assert/strict');
const path=require('node:path');
const {archive}=require('../../audit-lib.cjs');
const {modsDir,openJar}=require('../../loot-valuation/sources.cjs');
const {inspect,forgeDefault}=require('../../pumpkin-review/audit-pumpkin-review.cjs');
const manifest=require('../../../mod-audit/manifest.json');
const forgeSha='957f5200408e803d94c9a71efcebc34148c433eb91b648e3e8b071f466651d1f';

function ordered(lines,...keys) {
  let i=0;
  for(const key of keys) {
    while(i<lines.length && !lines[i].replace(/\s+/g,' ').includes(key))i++;
    assert(i<lines.length,'Missing instruction or wrong order: '+key);
    i++;
  }
}

function defaults(lines) {
  const stats={};
  for(const key of ['ranged_damage','projectile_speed','projectile_accuracy']) {
    const start=lines.findIndex(s=>s.endsWith(' String '+key));
    const end=lines.findIndex(s=>s.endsWith(' '+key.toUpperCase()+':Lnet/silentchaos512/gear/api/stats/ItemStat;'));
    assert(start>=0 && end>start,key);
    const block=lines.slice(start,end);
    const value=block[2].trim().match(/^\d+: fconst_([01])$/);
    assert(value && block[1].includes('SilentGear.getId:'),key);
    ordered(block,'ItemStat."<init>":');
    stats[key]=Number(value[1]);
  }
  assert.deepEqual(stats,{ranged_damage:0,projectile_speed:1,projectile_accuracy:1});
  return stats;
}

function runtime() {
  const forge=process.env.MOZU_FORGE_SRG_JAR||forgeDefault('srg');
  assert.equal(archive(forge).sha256,forgeSha);
  const gear=openJar('silent-gear-');
  const file=path.join(modsDir(),manifest.find(p=>p.file.startsWith('silent-gear-')).file);
  const sg='net.silentchaos512.gear.',mc='net.minecraft.world.';
  const [arrow,core,helper,data,trait,stat,stats,setup,entity,salvage,tier]=[
    'item.gear.GearArrowItem','api.item.ICoreItem','util.GearHelper','util.GearData','util.TraitHelper',
    'api.stats.ItemStat','api.stats.ItemStats','setup.SgItems','entity.projectile.GearArrowEntity',
    'crafting.recipe.salvage.GearSalvagingRecipe','loot.function.SelectGearTierLootFunction'].map(k=>sg+k);
  const [tag,entry,stack,bow,crossbow,projectile]=['level.storage.loot.entries.TagEntry',
    'level.storage.loot.entries.TagEntry$1','item.ItemStack','item.BowItem','item.CrossbowItem',
    'entity.projectile.AbstractArrow'].map(k=>mc+k);
  const game=inspect(forge,[tag,entry,stack,bow,crossbow,projectile]);
  const mod=inspect(file,[arrow,core,helper,data,trait,stat,stats,setup,entity,salvage,tier]);
  const check=(cls,name,...keys)=>ordered((cls.startsWith(sg)?mod:game).code(cls,name),...keys);

  check(tag,'m_79845_','TagEntry$1."<init>"','Consumer.accept:');
  const create=game.code(entry,'m_6941_');
  ordered(create,'new ','ItemStack."<init>":(Lnet/minecraft/core/Holder;)V','Consumer.accept:','return');
  assert.equal(create.filter(s=>s.includes('invoke')).length,2);
  check(stack,'ItemStack','Holder.m_203334_','iconst_1','"<init>":(Lnet/minecraft/world/level/ItemLike;I)V');
  check(setup,'<clinit>','String arrow','Method register:','Field ARROW:');
  check(setup,'lambda$static$91','new ','unstackableProps:','GearArrowItem."<init>"');
  check(arrow,'<clinit>','PartType.MAIN:','PartType.ROD:','PartType.FLETCHING:','Field REQUIRED_PARTS:');
  check(arrow,'getMaxDamage','sipush 256','ireturn');
  check(arrow,'construct','ICoreItem.construct:','m_41776_','bipush 64','isub','m_41721_');
  check(core,'construct','GearData.writeConstructionParts:','GearData.recalculateStats:');
  check(tier,'m_7372_','GearGenerator.create:');
  check(helper,'isValidGear','ICoreItem.getRequiredParts:','GearData.hasPartOfType:','ifne','iconst_0','ireturn');
  check(data,'getData','String SGear_Data','ItemStack.m_41698_');
  check(data,'getConstructionParts','String Construction','String Parts','CompoundTag.m_128437_','PartData.read:');
  check(salvage,'getPossibleResults','GearData.getConstructionParts:','PartDataList.iterator:','Method salvage:');
  check(data,'tryRecalculateStats','PartDataList.isEmpty:','ifne 150','150: iconst_0','ifeq 673','Not recalculating stats');
  check(arrow,'m_6883_','GearHelper.inventoryTick:');
  check(helper,'inventoryTick','TraitHelper.tickTraits:');
  check(trait,'tickTraits','GearData.getPropertiesData:','ITrait.onUpdate:');
  for(const [cls,method] of [[helper,'inventoryTick'],[data,'tryRecalculateStats'],[trait,'tickTraits']])
    for(const name of ['GearGenerator.','writeConstructionParts:'])mod.in(cls,method,name,0);

  check(stat,'ItemStat','fload_2','Field defaultValue:F','fload_3');
  check(stat,'getDefaultValue','Field defaultValue:F','freturn');
  check(data,'getStat','String Properties','String Stats','GearHelper.isValidGear:','ifeq 146',
    '146: aload_1','IItemStat.getDefaultValue:','freturn');
  const fallback=defaults(mod.code(stats,'<clinit>'));
  check(arrow,'m_6394_','GearArrowEntity.setArrowStack:','ItemStats.RANGED_DAMAGE:','GearData.getStat:',
    'GearArrowEntity.m_36781_:','Abilities.f_35937_','ItemStack.m_41773_','iconst_1','iadd','ItemStack.m_41721_');
  check(entity,'m_37251_','ItemStats.PROJECTILE_SPEED:','GearData.getStat:','ItemStats.PROJECTILE_ACCURACY:',
    'GearData.getStat:','fmul','fdiv','Arrow.m_37251_');
  check(arrow,'isInfinite','GearHelper.isBroken:','ifne 11','iconst_1','11: iconst_0');
  check(bow,'m_5551_','ArrowItem.isInfinite:','istore 10','ArrowItem.m_6394_:','customArrow:',
    'AbstractArrow.m_36762_:','Enchantments.f_44988_','AbstractArrow.m_36789_:','double 0.5d','dmul',
    'double 0.5d','dadd','AbstractArrow.m_36781_:','iload 10','ifne 517','ItemStack.m_41774_');
  check(crossbow,'m_40862_','ItemStack.m_41620_:');
  check(crossbow,'m_40914_','ArrowItem.m_6394_:');
  check(projectile,'m_36781_','Field f_36698_:D');
  check(projectile,'m_5790_','Field f_36698_:D','dmul','Mth.m_14165_:','m_36792_:',
    'iconst_2','idiv','iconst_2','iadd','RandomSource.m_188503_:');
  check(entity,'addArrowToPlayerInventory','GearData.getUUID:','isSameArrowStack:','ItemStack.m_41773_',
    'iconst_1','isub','ItemStack.m_41721_');
  return {forgeSha,gearSha:gear.sha256,requiredParts:['main','rod','fletching'],maxDamage:256,
    constructedInitialDamage:256-64,expandedMemberCount:1,missingStats:fallback};
}
module.exports={runtime,defaults};
