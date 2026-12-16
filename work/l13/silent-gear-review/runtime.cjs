'use strict';
const assert=require('node:assert/strict');
const {inspect}=require('../pumpkin-review/audit-pumpkin-review.cjs');

function ordered(lines,...needles) {
  let from=0;
  for(const needle of needles) {
    const i=lines.findIndex((line,n)=>n>=from && line.includes(needle));
    assert(i>=0,'Missing or out of order: '+needle);
    from=i+1;
  }
}

function checkFactoryGate(deser,load) {
  // 47.4.10. Verify the actual branch destinations, not just a call somewhere in the method.
  ordered(deser,'ifnull        43','Resource.m_247137_','ifne          47','43: iconst_1',
    'goto          48','47: iconst_0','48: istore','iload         6','Method loadLootTable:');
  ordered(load,'iload_3','ifne          105','100: invokestatic','105: aload');
  assert(load.some(l=>l.includes('100: invokestatic') && l.includes('ForgeEventFactory.loadLootTable')));
}

function forgeChain(jar,file) {
  const hooks='net.minecraftforge.common.ForgeHooks';
  const factory='net.minecraftforge.event.ForgeEventFactory';
  const resource='net.minecraft.server.packs.resources.Resource';
  const vanilla='net.minecraft.server.packs.VanillaPackResources';
  const ref='net.minecraft.world.level.storage.loot.entries.LootTableReference';
  const params='net.minecraft.world.level.storage.loot.parameters.LootContextParams';
  const builtins='net.minecraft.world.level.storage.loot.BuiltInLootTables';
  const entity='net.minecraft.world.entity.EntityType';
  const api=inspect(file,[hooks,factory,resource,vanilla,ref,params,builtins,entity]);
  assert(jar.read('net/minecraft/world/level/storage/loot/LootDataType.class').includes('getLootTableDeserializer'));
  checkFactoryGate(api.code(hooks,'lambda$getLootTableDeserializer$3'),api.code(hooks,'loadLootTable'));
  api.in(resource,'m_247137_','PackResources.m_246538_',1);
  ordered(api.code(vanilla,'m_246538_'),'iconst_1','ireturn');
  ordered(api.code(factory,'loadLootTable'),'LootTableLoadEvent','MinecraftForge.EVENT_BUS','IEventBus.post',
    'LootTable.f_79105_','LootTableLoadEvent.getTable');
  ordered(api.code(ref,'m_6948_'),'LootDataResolver.m_278676_','LootTable.m_79131_');
  const context=api.code(params,'<clinit>');
  ordered(context,'String tool','Field f_81463_');
  ordered(context,'String killer_entity','Field f_81458_');
  const ids={'78760':'chests/nether_bridge','78697':'chests/bastion_treasure','78698':'chests/bastion_other',
    '78699':'chests/bastion_bridge','78701':'chests/ruined_portal','20554':'cave_spider','20479':'spider','20530':'zombie_villager'};
  for(const [field,id] of Object.entries(ids)) {
    const body=api.code(id.includes('/')?builtins:entity,'<clinit>');
    const at=body.findIndex(l=>l.includes('putstatic') && l.includes('Field f_'+field+'_:'));
    assert(at>0 && body.slice(0,at).filter(l=>l.includes('// String ')).at(-1)?.endsWith('// String '+id),id);
  }
  return {firedAtLoad:true,requiresBuiltinResource:true,canCancelEvent:true,
    subtableResolvesLoadedTable:true,childCallsRawLoot:true};
}

function gearChain(file) {
  const base='net.silentchaos512.gear.';
  const command=base+'command.RandomGearCommand',registry=base+'setup.SgCommands';
  const gen=base+'util.GearGenerator',select=base+'loot.function.SelectGearTierLootFunction';
  const bonus=base+'loot.modifier.BonusDropsTraitLootModifier',mag=base+'loot.modifier.MagmaticTraitLootModifier';
  const gear=base+'loot.condition.GearLootCondition',trait=base+'loot.condition.HasTraitCondition';
  const drops=base+'event.DropsHandler';
  const api=inspect(file,[command,registry,gen,select,bonus,mag,gear,trait,drops]);
  api.in(registry,'registerAll','RandomGearCommand.register',1);
  ordered(api.code(command,'register'),'String sgear_random_gear','LiteralArgumentBuilder.requires');
  ordered(api.code(command,'lambda$register$2'),'iconst_2','CommandSourceStack.m_6761_');
  ordered(api.code(command,'run'),'ICoreItem','GearGenerator.create','PlayerUtils.giveItem');
  ordered(api.code(gen,'create'),'ItemStack."<init>"','randomizeParts:');
  api.in(select,'m_7372_','GearGenerator.create',1);
  for(const cls of [command,gen]) {
    assert.equal(api.has(cls,'random_gear/'),0);
    assert.equal(api.has(cls,'/LootTable.'),0);
  }
  ordered(api.code(bonus,'doApply'),'LootContextParams.f_81463_','GearHelper.isGear','TraitHelper.activateTraits');
  api.in(bonus,null,'ITrait.addLootDrops',1);
  ordered(api.code(gear,'getItemUsed'),'LootContextParams.f_81463_','LootContextParams.f_81458_','Player.m_21205_');
  ordered(api.code(trait,'test'),'getItemUsed:','GearHelper.isGear','TraitHelper.getTraitLevel');
  api.in(mag,'smelt','RecipeManager.m_44015_',1);
  ordered(api.code(drops,'onEntityDrops'),'isSinewAnimal','sinewDropRate','double 0.2d',
    'LivingDropsEvent.getLootingLevel','MathUtils.tryPercentage','CraftingItems.SINEW','LivingDropsEvent.getDrops');
  return {commandPermission:2,commandUsesGenerator:true,selectTierUsesGenerator:true,
    bonusContext:'tool',magmaticContext:['tool','killer_entity.player.mainhand'],sinewEvent:'LivingDropsEvent'};
}
module.exports={checkFactoryGate,forgeChain,gearChain};
