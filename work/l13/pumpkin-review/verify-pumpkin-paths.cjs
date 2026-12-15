'use strict';
// SRG names below were checked against the project's 1.20.1 official-to-SRG map.
// Compare method bodies in order. Never treat a missing method as evidence of a negative.
const assert = require('node:assert/strict');

function ordered(lines, ...needles) {
  let i = 0;
  for (const needle of needles) {
    while (i < lines.length && !(typeof needle === 'string' ? lines[i].includes(needle) : needle.test(lines[i]))) i++;
    assert.ok(i < lines.length, 'Missing or out-of-order instruction: ' + needle);
    i++;
  }
}

function checkSeason(lines) {
  // 113 is the optional Halloween fallback. Both seasonal switches are mandatory.
  ordered(lines, 'SERPUMPKINHEADSPAWN:', /if_icmpne\s+393/, 'SEASONAL_EVENTS:', /if_icmpne\s+393/,
    /bipush\s+9$/, /if_icmpne\s+78/, /bipush\s+25$/, /if_icmplt\s+78/, /bipush\s+31$/, /if_icmple\s+134/,
    /bipush\s+10$/, /if_icmpne\s+113/, 'iconst_1', /if_icmplt\s+113/, /bipush\s+7$/, /if_icmple\s+134/,
    'HALLOWEEN_EVENT:', /if_icmpne\s+393/, 'm_46861_:', 'm_46803_:', 'iconst_4', 'm_46861_:', 'm_46803_:',
    'String deep_dark', 'String mushroom_fields', 'String minecraft:is_overworld', 'String terralith:all_terralith_biomes',
    'Level.m_46472_:', 'Level.f_46428_:', /if_acmpne\s+393/);
  return { required: ['SERPUMPKINHEADSPAWN','SEASONAL_EVENTS'], calendarInclusive: ['10-25','11-07'],
    fallbackOutsideWindow: 'HALLOWEEN_EVENT', dimension: 'minecraft:overworld', skyLimit: 4, coveredLimit: 0 };
}

function checkLoot(lines, id, loot) {
  ordered(lines, 'DefaultedRegistry.m_7981_:', 'String entities/', 'ResourceLocation.m_246208_:');
  assert.equal(id, 'born_in_chaos_v1:pumpkinhead');
  assert.equal(loot.type, 'minecraft:entity');
  assert.deepEqual(loot.pools.map(p => [p.rolls,p.entries.length]), [[1,1],[1,3],[1,1],[1,1],[1,1]]);
  return { defaultTable: id.replace(':', ':entities/'), pools: loot.pools.map(p => ({
    rolls: p.rolls, entries: p.entries.map(e => ({ item:e.name, weight:e.weight }))
  })), finalDropsVerified: false };
}

function checkResident(api, cls, expected) {
  // Constructor call and actual removeWhenFarAway override are independent of superclass NBT.
  const ctor = cls.split('.').at(-1);
  api.in(cls, ctor, 'm_21530_:', expected ? 1 : 0);
  if (expected) ordered(api.code(cls, 'm_6785_'), 'iconst_0', 'ireturn');
  else api.definesNone(cls, /^m_6785_$/);
  api.definesNone(cls, /^(m_6043_|m_8023_|m_21532_|m_7582_|m_5743_)$/);
  api.in(cls, 'm_7380_', 'Monster.m_7380_:', 1);
  api.in(cls, 'm_7378_', 'Monster.m_7378_:', 1);
  return { constructorPersistence: expected, refusesDistanceRemoval: expected, delegatesSaveAndLoad: true };
}

function checkTrigger(lines) {
  ordered(lines, 'Block.onDestroyedByPlayer:', /istore\s+7/, 'RazrushienIghrokomProcedure.execute:', /iload\s+7/, 'ireturn');
  assert.ok(!lines.some(l => /:\s+(if\w*|goto\w*)\b/.test(l)), 'Removal result now gates the trigger');
}

function checkTransition(lines, threshold, first, second) {
  ordered(lines, 'LivingEntity.m_21223_:', 'float '+threshold+'.0f', 'fcmpg', 'ifge', 'Entity.m_146870_:',
    'ModEntities.'+first+':', 'EntityType.m_262496_:', 'ModEntities.'+second+':', 'EntityType.m_262496_:');
}

function verifyPaths(inspect, files, loot) {
  const ns = 'net.mcreator.borninchaosv.';
  const en = name => ns+'entity.'+name+'Entity';
  const proc = name => ns+'procedures.'+name+'Procedure';
  const mc = name => 'net.minecraft.'+name;
  const reg = ns+'init.BornInChaosV1ModEntities';
  const resident = {SirPumpkinhead:false, SirPumpkinheadWithoutHorse:true, SirTheHeadless:true,
    Pumpkinhead:true, Felsteed:true, MrPumpkin:false};
  const soil = ns+'block.FelSoilDestructibleBlock';
  const elixir = ns+'item.TransmutingElixirItem';
  const elixirProc = proc('TransmutingElixirPriShchielchkiePKMPoBloku');
  const init = proc('FelSoilDestructiblePriDobavlieniiBloka');
  const tick = proc('FelSoilDestructibleObnovlieniieTika');
  const proj = en('PumpkinStaff2Projectile');
  const updates = { SirPumpkinhead:'SerPumpkinheadG', SirPumpkinheadWithoutHorse:'WithoutHorseP',
    SirTheHeadless:'HeadlesP', Pumpkinhead:'PumpkinheadPriObnovlieniiTaktaSushchnosti', Felsteed:'FelsteedPar' };
  const hurt = {SirPumpkinhead:'SerPumpkinheadPi', SirPumpkinheadWithoutHorse:'SerPumpkinheadWTel', Pumpkinhead:'PumpkinheadTel'};
  const api=inspect(files.bic,[reg, ...Object.keys(resident).map(en), soil, elixir, elixirProc, init, tick, proj,
    ...[...Object.values(updates),...Object.values(hurt),'SerPumpkinheadSpavn','PumpkinStaffSirHit',
        'PumpkinheadKoghdaSushchnostUmiraiet'].map(proc)]);
  const persistence={};
  for(const [name,flag] of Object.entries(resident)) persistence[name]=checkResident(api,en(name),flag);
  const execute = name => api.code(proc(name),'execute');
  ordered(api.code(reg,'<clinit>'), 'String sir_pumpkinhead', 'Field SIR_PUMPKINHEAD:',
    'String felsteed','Field FELSTEED:', 'String sir_pumpkinhead_without_horse','Field SIR_PUMPKINHEAD_WITHOUT_HORSE:',
    'String sir_the_headless','Field SIR_THE_HEADLESS:', 'String pumpkinhead','Field PUMPKINHEAD:');
  ordered(api.code(en('SirPumpkinhead'),'createAttributes'), 'Attributes.f_22276_:', 'double 160.0d',
    'Attributes.f_22284_:', 'double 9.0d', 'Attributes.f_22281_:', 'double 6.0d');
  checkTransition(execute(updates.SirPumpkinhead),30,'FELSTEED','SIR_PUMPKINHEAD_WITHOUT_HORSE');
  checkTransition(execute(updates.SirPumpkinheadWithoutHorse),20,'SIR_THE_HEADLESS','PUMPKINHEAD');
  ordered(execute(updates.SirPumpkinhead),'EntityType.f_20465_:', 'ServerLevel.m_7967_:', 'iconst_1','LevelData.m_5565_:');
  api.in(proc(updates.SirPumpkinhead),'execute','m_20874_:',0); // no visualOnly
  for(const [name,update] of Object.entries(updates)) {
    api.in(en(name),'m_6075_',update+'Procedure.execute:',1);
    const l=execute(update);
    ordered(l,'Blocks.f_49990_:','Blocks.f_49991_:','Blocks.f_50576_:','Blocks.f_50037_:','Blocks.f_50038_:',
      name==='SirTheHeadless'?'.FEL_SOIL:':'.FEL_SOIL_DESTRUCTIBLE:','LevelAccessor.m_7731_:');
    ordered(l,'Entity.m_5830_:', 'Entity.m_20077_:', 'Math.random:', 'double 0.5d', 'double 3.0d',
      'Entity.m_6021_:', 'Math.random:', 'double 0.5d', 'double 3.0d','Entity.m_6021_:');
  }
  for(const [name,callback] of Object.entries(hurt)) {
    ordered(api.code(en(name),'m_6469_'),callback+'Procedure.execute:', 'Monster.m_6469_:');
    api.in(proc(callback),'execute','Entity.m_6021_:',4);
    ordered(execute(callback), 'double 8.0d', 'Entity.m_6021_:');
  }
  ordered(execute(hurt.SirPumpkinhead), 'Entity.m_6060_:', 'MAGIC_DEPLETION:', /sipush\s+200/,
    'MR_PUMPKIN:', 'MR_PUMPKIN:', 'class net/minecraft/world/entity/vehicle/Boat',
    'class net/minecraft/world/entity/vehicle/ChestBoat','Entity.m_146870_:');
  ordered(execute(hurt.SirPumpkinheadWithoutHorse),'MAGIC_DEPLETION:','Entity.m_6060_:','LivingEntity.m_21223_:',
    'LivingEntity.m_21233_:', 'float 5.0f','fsub','ifge',/sipush\s+200/,'MR_PUMPKIN:');
  ordered(execute(hurt.Pumpkinhead),'float 30.0f','iflt','Math.random:', 'double 0.9d');
  for(const name of ['SirPumpkinheadWithoutHorse','Pumpkinhead'])
    api.in(en(name),'m_6504_','PumpkinStaff2ProjectileEntity.shoot:',1);
  api.in(proj,'m_5790_','PumpkinStaffSirHitProcedure.execute:',1);
  ordered(execute('PumpkinStaffSirHit'),'double 2.5d','DamageTypes.f_268565_:', 'Entity.m_6469_:');
  assert.ok(!execute('PumpkinStaffSirHit').some(l=>/m_(254849|254877|254951|255278|255391|46061)_[:(]|world\/level\/Explosion[.;]/.test(l)));
  ordered(api.code(soil,'m_6807_'),'iconst_1','m_186460_:', 'FelSoilDestructiblePriDobavlieniiBlokaProcedure.execute:');
  ordered(api.code(init,'execute'),'String destructible','double 200.0d');
  ordered(api.code(soil,'m_213897_'),'FelSoilDestructibleObnovlieniieTikaProcedure.execute:','iconst_1','m_186460_:');
  ordered(api.code(tick,'execute'),'String destructible','dconst_1','dsub','String destructible','dconst_0','dcmpl',
    'ifne','iconst_0','LevelAccessor.m_46961_:');
  api.in(elixir,'m_6225_','TransmutingElixirPriShchielchkiePKMPoBlokuProcedure.execute:',1);
  ordered(api.code(elixirProc,'execute'),'INFERNAL_EVIL_PUMPKIN:', 'if_acmpeq','INFERNAL_EVIL_PUMPKIN_S:',
    'if_acmpne','ItemStack.m_41774_:','Blocks.f_50016_:', 'LevelAccessor.m_7731_:', 'LORD_PUMPKINHEAD:', 'EntityType.m_262496_:');
  for(const name of ['SirPumpkinhead','MrPumpkin'])
    api.in(en(name),'lambda$init$0','SerPumpkinheadSpavnProcedure.execute:',1);
  const season=checkSeason(execute('SerPumpkinheadSpavn'));
  ordered(api.code(en('Pumpkinhead'),'m_6667_'),'Monster.m_6667_:', 'DamageSource.m_7639_:',
    'PumpkinheadKoghdaSushchnostUmiraietProcedure.execute:');
  ordered(execute('PumpkinheadKoghdaSushchnostUmiraiet'),'ifnonnull','return','iconst_0','LevelData.m_5565_:',
    'class net/minecraft/server/level/ServerPlayer','String born_in_chaos_v1:pumpkin_sir','m_8193_:', 'ifne', 'm_135988_:');

  const names=['world.entity.EntityType','world.entity.LivingEntity','world.entity.Mob','world.entity.monster.Monster',
    'world.entity.player.Player','world.level.block.Block','world.level.block.state.BlockBehaviour',
    'world.level.block.state.BlockBehaviour$BlockStateBase','world.level.Explosion','server.MinecraftServer',
    'world.level.storage.DerivedLevelData','world.damagesource.DamageSource','world.damagesource.DamageSources',
    'world.entity.projectile.AbstractArrow','world.level.block.piston.PistonBaseBlock','world.level.material.WaterFluid'];
  const upstream=inspect(files.srg,names.map(mc));
  const body=(type,method)=>upstream.code(mc(names.find(n=>n.endsWith('.'+type))),method);
  ordered(body('Player','m_36187_'),'GameType.', 'm_204128_:', /ifne\s+75/,'iconst_1',/goto\s+76/,'iconst_0','ireturn');
  ordered(body('Explosion','m_46075_'),'BlockState.onBlockExploded:');
  ordered(body('PistonBaseBlock','m_60181_'),'Level.m_7731_:');
  ordered(body('WaterFluid','m_7456_'),/Block\.m_(49881|49892|49950)_:/);
  ordered(body('EntityType','m_262496_'),'m_262455_:');
  ordered(body('EntityType','m_262455_'),'ServerLevel.m_47205_:');
  ordered(body('Block','m_6240_'),'dropResources:');
  ordered(body('Block','m_49874_'),'BlockState.m_287290_:');
  ordered(body('BlockBehaviour$BlockStateBase','m_287290_'),'Block.m_49635_:');
  ordered(body('BlockBehaviour','m_49635_'),'m_60589_:', 'LootDataManager.m_278676_:', 'LootTable.m_287195_:');
  ordered(body('Mob','m_6043_'),'m_21532_:', 'm_8023_:', 'm_6785_:');
  for(const m of ['m_7378_','m_7380_'])ordered(body('Mob',m),'String PersistenceRequired');
  upstream.definesNone(mc('world.entity.monster.Monster'), /^(m_7582_|m_5743_|m_6667_)$/);
  ordered(body('LivingEntity','m_6667_'),'ForgeHooks.onLivingDeath:','return','m_6668_:');
  ordered(body('LivingEntity','m_6668_'),'m_7625_:');
  ordered(body('LivingEntity','m_7625_'),'m_5743_:', 'LootDataManager.m_278676_:', 'LootTable.m_287276_:');
  ordered(body('Mob','m_5743_'),'m_7582_:');
  ordered(body('Mob','m_7582_'),'LivingEntity.m_5743_:');
  ordered(body('LivingEntity','m_5743_'),'EntityType.m_20677_:');
  const normalLoot=checkLoot(body('EntityType','m_20677_'),'born_in_chaos_v1:pumpkinhead',loot);
  ordered(body('DamageSource','m_7639_'),'f_268569_:');
  ordered(body('DamageSource','m_7640_'),'f_268595_:');
  ordered(body('AbstractArrow','m_5790_'),'m_19749_:', 'ifnonnull','m_269418_:',/aload\s+5/,'m_269418_:');
  ordered(body('DamageSources','m_269418_'),'aload_1','aload_2','m_268998_:');
  ordered(body('MinecraftServer','m_129815_'),'DerivedLevelData."<init>":');
  assert.deepEqual(body('DerivedLevelData','m_5565_').map(l=>l.trim()),['0: return']);

  const createRoot = 'com.simibubi.create.';
  const [deploy,contraption,breaking,helper]=['content.kinetics.deployer.DeployerHandler',
    'content.contraptions.Contraption','content.kinetics.base.BlockBreakingMovementBehaviour',
    'foundation.utility.BlockHelper'].map(n=>createRoot+n);
  const create=inspect(files.create,[deploy,contraption,breaking,helper]);
  ordered(create.code(deploy,'activateInner'),'tryHarvestBlock:');
  ordered(create.code(deploy,'tryHarvestBlock'),'ForgeHooks.onBlockBreakEvent:','BlockState.onDestroyedByPlayer:','Block.m_49874_:');
  ordered(create.code(breaking,'destroyBlock'),'BlockHelper.destroyBlock:');
  ordered(create.code(helper,'destroyBlockAs'),'Level.m_46597_:');
  for(const fn of ['removeBlocksFromWorld','addBlocksToWorld'])ordered(create.code(contraption,fn),'Level.m_7731_:');
  for(const cls of [breaking,contraption,helper])create.in(cls,null,'onDestroyedByPlayer:',0);
  return {persistence,season,normalLoot};
}

module.exports={verifyPaths,ordered,checkTrigger,checkSeason,checkLoot,checkResident,checkTransition};
