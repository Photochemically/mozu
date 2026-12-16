'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const {readNbt}=require('../audit-lib.cjs');
const {scan,sources,loadInputs,bridgeSources,checkBridge,checkTemplate,checkAttack,checkDeath,checkTick,checkLiving,
  classes,living,REPORT}=require('./audit-firewell.cjs');

function changed(lines,pattern,replacement){
  const copy=lines.map(l=>l.replace(pattern,replacement));
  assert.notDeepEqual(copy,lines,'mutation did not hit a real instruction');
  return copy;
}
test('both redirects, server target, pocket identity and two counters match the actual bridge',()=>checkBridge(bridgeSources()));
test('reject unregistered mixin',()=>{
  const src=bridgeSources();
  src.registry=src.registry.filter(n=>n!=='FirelightDeathFireGuardMixin');
  assert.throws(()=>checkBridge(src),assert.AssertionError);
});
for(const [key,before,after] of [
  ['mixin',';setBlock(',';setWrong('],['mixin',';m_7731_(',';m_other_('],
  ['events','!(worldinstanceofServerLevellevel)','(worldinstanceofServerLevellevel)'],
  ['events','!state.is(Blocks.FIRE)','state.is(Blocks.FIRE)'],
  ['events','!EnvironmentProtectionEvents','EnvironmentProtectionEvents'],
  ['events','if(portal!=null)','if(portal==null)'],
  ['events','SPECIAL_FIRE_KEPT','OTHER'],
  ['protection','!level.dimension','level.dimension'],
  ['protection','getPocketAt(pos)','getPocketAt(other)'],
  ['protection','&&pocket.hasAddon','||pocket.hasAddon']
]){
  test('reject guard mutation '+before,()=>{
    const src=bridgeSources(),original=src[key];
    src[key]=original.replaceAll(before,after);
    assert.notEqual(original,src[key]);
    assert.throws(()=>checkBridge(src),assert.AssertionError);
  });
}

const {file,forge}=sources();
const missing=!file||!fs.existsSync(file)||!fs.existsSync(forge);
test('locked originals and mutation controls',{skip:missing?'BiC or Forge SRG unavailable':false},async t=>{
  const input=loadInputs(),[death,attack,,,normal,resident]=classes;
  const {bic,minecraft,jar}=input;
  await t.test('rebuild matches complete evidence',()=>{
    assert.deepEqual(scan(input),JSON.parse(fs.readFileSync(REPORT,'utf8')));
  });
  for(const [label,mutate] of [
    ['flowing lava',n=>n.palette.find(b=>b.Name==='minecraft:lava').Properties.level='1'],
    ['different source position',n=>n.blocks.find(b=>n.palette[b.state].Name==='minecraft:lava').pos[0]=9],
    ['ordinary firelight',n=>n.entities[0].nbt.id='born_in_chaos_v1:firelight'],
    ['resident despawn flag',n=>n.entities[0].nbt.PersistenceRequired=0],
    ['prefilled chest',n=>n.blocks.find(b=>b.nbt?.LootTable).nbt.Items=[]]
  ])await t.test('reject template mutation '+label,()=>{
    const nbt=readNbt(jar.read('data/born_in_chaos_v1/structures/firewell.nbt'));
    checkTemplate(nbt);
    mutate(nbt);
    assert.throws(()=>checkTemplate(nbt),assert.AssertionError);
  });
  const event=bic.code(attack,'onEntityAttacked'),ignite=bic.code(attack,'execute'),write=bic.code(death,'execute');
  for(const [label,rx,to] of [
    ['igniting attacker',/63: aload_1$/,'63: aload_2'],['inverted shield',/ifne\s+68$/,'ifeq 68'],
    ['wrong duration',/iconst_2$/,'iconst_3'],['lost resident branch',/FirelightNotDespawnEntity/,'Other']
  ])await t.test('reject '+label,()=>{
    const mutant=changed(ignite,rx,to);
    assert.throws(()=>checkAttack(event,mutant),assert.AssertionError);
  });
  for(const [label,rx,to] of [
    ['server-only write branch',/ifeq\s+37$/,'ifeq 79'],['changed floor',/dsub$/,'dadd'],
    ['inverted occlusion',/ifeq\s+79$/,'ifne 79'],['wrong block',/f_50083_/,'lava'],
    ['lost particles',/f_123756_/,'smoke']
  ])await t.test('reject '+label,()=>{
    const mutant=changed(write,rx,to);
    assert.throws(()=>checkDeath(mutant),assert.AssertionError);
  });
  await t.test('reject second write even with original sequence intact',()=>{
    assert.throws(()=>checkDeath([...write,write.find(l=>l.includes('m_7731_:'))]),assert.AssertionError);
  });
  for(const name of [normal,resident])await t.test('reject repeated death threshold '+name,()=>{
    const mutant=changed(bic.code(name,'m_6153_'),/if_icmpne\s+49$/,'if_icmplt 49');
    assert.throws(()=>checkTick(mutant),assert.AssertionError);
  });
  const mc=m=>minecraft.code(living,m);
  const lifecycle={die:mc('m_6667_'),dead:mc('m_21224_'),base:mc('m_6075_'),save:mc('m_7380_'),load:mc('m_7378_')};
  for(const [key,rx,to] of [
    ['die',/ifeq\s+9$/,'ifne 9'],['dead',/ifgt\s+13$/,'ifle 13'],
    ['base',/m_21224_/,'wrongPredicate'],['load',/f_20919_/,'other'],['save',/DeathTime/,'Other']
  ])await t.test('reject altered living entity path '+key,()=>{
    const mutant=changed(lifecycle[key],rx,to);
    assert.throws(()=>checkLiving({...lifecycle,[key]:mutant}),assert.AssertionError);
  });
});
