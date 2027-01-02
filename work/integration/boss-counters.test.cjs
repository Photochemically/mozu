'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),cp=require('node:child_process');
const src=id=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',id+'.java'),'utf8');
const cache=process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache');
const v='1.20.1-47.4.10_mapped_official_1.20.1';
const jar=path.join(cache,'caches/forge_gradle/minecraft_user_repo/net/minecraftforge/forge',v,'forge-'+v+'.jar');
const code=cp.execFileSync('javap',['-p','-c','-classpath',jar,
  'net.minecraft.world.entity.monster.Guardian$GuardianAttackGoal',
  'net.minecraft.world.entity.monster.ElderGuardian','net.minecraft.world.entity.projectile.WitherSkull',
  'net.minecraft.world.level.Explosion','net.minecraft.world.damagesource.DamageSources',
  'net.minecraft.world.entity.player.Player','net.minecraft.world.entity.LivingEntity',
  'net.minecraftforge.common.ForgeHooks'],{encoding:'utf8',maxBuffer:6e6});
function method(cls,head){
  const body=code.split('Compiled from "'+cls+'.java"')[1];
  assert(body,cls);
  const start=body.indexOf(head);
  assert(start>=0,head);
  return body.slice(start).split(/\r?\n\r?\n/)[0];
}
test('actual elder beam sets the lock and issues both hits before clearing its target',()=>{
  assert.match(method('ElderGuardian','int getAttackDuration()'),/bipush\s+60/);
  assert.match(method('Guardian','void tick()'),/setActiveAttackTarget:[\s\S]*getAttackDuration:[\s\S]*indirectMagic:[\s\S]*LivingEntity.hurt:[\s\S]*mobAttack:[\s\S]*LivingEntity.hurt:[\s\S]*setTarget:/);
  assert.match(method('ForgeHooks','boolean onPlayerAttack('),/LivingAttackEvent[\s\S]*post:/);
  assert.match(method('Player','boolean hurt('),/ForgeHooks.onPlayerAttack:/);
});
test('live projectile supplies both identity and owner to the separate blast',()=>{
  assert.match(method('WitherSkull','void onHitEntity('),/DamageSources.witherSkull:[\s\S]*Entity.hurt:[\s\S]*ifeq[\s\S]*LivingEntity.addEffect:/);
  assert.match(method('WitherSkull','void onHit('),/Level.explode:[\s\S]*discard:/);
  assert.match(method('Explosion',' getIndirectSourceEntity()'),/Projectile.getOwner:/);
  assert.match(method('Explosion',' getDirectSourceEntity()'),/Field source:/);
  assert.match(method('DamageSources',' explosion(net.minecraft.world.level.Explosion)'),/getDirectSourceEntity:[\s\S]*getIndirectSourceEntity:/);
});
test('player intent can be checked before cooldown resets, final damage follows mitigation',()=>{
  assert.match(method('ForgeHooks','boolean onPlayerAttackTarget('),/AttackEntityEvent[\s\S]*post:/);
  assert.match(method('Player','void attack('),/onPlayerAttackTarget:[\s\S]*getAttackStrengthScale:[\s\S]*DamageSources.playerAttack:[\s\S]*Entity.hurt:[\s\S]*resetAttackStrengthTicker:/);
  assert.match(method('LivingEntity','boolean isBlocking('),/SHIELD_BLOCK[\s\S]*useItemRemaining[\s\S]*iconst_5/);
  assert.match(method('LivingEntity','void actuallyHurt('),/getDamageAfterArmorAbsorb:[\s\S]*getDamageAfterMagicAbsorb:[\s\S]*ForgeHooks.onLivingDamage:[\s\S]*setHealth:/);
});
test('the counter only follows an actual vanilla boss and its original living player',()=>{
  assert.match(src('Exchange'),/register\(new BossCounters\(\)\)/);
  const a=src('BossCounters');
  for(const key of ['EntityType.ELDER_GUARDIAN','EntityType.WITHER','Level.OVERWORLD','Level.END','Level.NETHER',
    'p.level()!=level','LightCourt.survival(p)','getInvulnerableTicks()','g.getActiveAttackTarget()==player',
    'boss.getTarget()==player','!beams.add(id)','cooling.containsKey(id)','d->d.player==p','d.player!=p',
    'd.boss!=boss','hit.getDirectEntity()!=boss','skull.getOwner()!=boss','DamageTypes.INDIRECT_MAGIC','DamageTypes.MOB_ATTACK',
    'DamageTypes.WITHER_SKULL','DamageTypeTags.IS_EXPLOSION','DamageTypes.PLAYER_ATTACK','projectile.getOwner()==p',
    'getAttackStrengthScale(.5f)','player.getOffhandItem().isEmpty()','beat.detach()','player.isBlocking()','player.getTicksUsingItem()','LivingEquipmentChangeEvent','ServerStoppedEvent','EntityLeaveLevelEvent'])assert(a.includes(key),key);
  assert.doesNotMatch(a,/\.hurt\(|setTarget|setHealth|setInvulnerable|addFreshEntity|getPlayers\(|getChunk\(|PersistentData|victory\(|setNoAi/);
  assert.match(a,/!d\.present\(\) \|\| !d\.locked\(\) \|\| !d\.beat\.guard\(\)/);
  assert.match(a,/beam\(tick,[\s\S]*skull\(tick,skull.getId\(\)\)[\s\S]*e.setCanceled\(true\)/);
});
test('only current armor contributes, with an optional, isolated Apotheosis query on a copy',()=>{
  const a=src('CounterKit');
  assert.match(a,/getItemBySlot[\s\S]*ArmorItem[\s\S]*getEquipmentSlot\(\)!=slot[\s\S]*ArmorTags.read/);
  assert.match(a,/enableAdventure[\s\S]*stack.copy\(\)[\s\S]*getSockets\(copy\)[\s\S]*getGems\(copy\).streamValidGems\(\)/);
  assert.match(a,/isLoaded\("apotheosis"\)[\s\S]*Socket.valid\(stack\)[\s\S]*LinkageError/);
  assert.doesNotMatch(a,/getInventory|setTag|putInt|getOrCreateTag|\.shrink|\.hurt/);
  assert.match(src('AdventureDesk'),/CounterTell.notes[\s\S]*SHOW_TEXT/);
  assert.match(src('CounterTell'),/displayClientMessage[\s\S]*LightCourt.sound/);
});
