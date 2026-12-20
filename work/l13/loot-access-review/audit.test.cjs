'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const A=require('./audit.cjs');
const committed=require('./results.json');
const result=A.main();

test('rebuild all five pinned sources and compare the read-only receipt',()=>{
  assert.deepEqual(result,committed);
  assert.equal(Object.keys(result.sha256).length,5);
});
test('missing and swapped fixtures cannot silently pass',()=>{
  assert.throws(()=>A.pinned('vanilla',__filename+'.missing'),/Missing/);
  assert.throws(()=>A.pinned('forge',A.files.apo),/fixture drift/);
});
test('vanilla and patched containers both check five null-player accessors and two real menu halves',()=>{
  assert.deepEqual(result.vanilla.accessors,{m_7983_:'isEmpty',m_8020_:'getItem',m_7407_:'removeItem',
    m_8016_:'removeItemNoUpdate',m_6836_:'setItem'});
  assert.equal(result.vanilla.menuCalls,2);
  assert.match(result.vanilla.dropsVia,/m_18986_ → Container\.m_8020_$/);
  assert.match(result.vanilla.signal,/m_38938_ → Container\.m_8020_$/);
});
test('capacity and zero-quantity reads are distinct from simulation and actual player menus',()=>{
  const ids=context=>result.accessMatrix.filter(row=>row.context===context).map(row=>row.id);
  assert.deepEqual(ids('none'),['capacity','zero']);
  assert.deepEqual(ids('null'),['read','simulate','hopper','comparator','break','create']);
  assert.deepEqual(ids('player'),['player','double']);
});
test('Forge hopper simulation, capacity and pre-shuffle ordering are checked on their own methods',()=>{
  const code=A.inspectClasses('forge',A.FORGE);
  for(const [name,method,needle] of [['hooks','lambda$extractHook$0','iconst_1'],
    ['wrapper','extractItem','Container.m_8020_'],['table','m_287188_','Logger.warn']]) {
    assert.throws(()=>A.verifyForge((n,m)=>code(n,m).filter(l=>n!==name || m!==method || !l.includes(needle))),
      /Missing or out-of-order instruction/);
  }
  assert.throws(()=>A.verifyForge((n,m)=>n==='wrapper' && m==='getSlots'?
    [...code(n,m),'invoke Container.m_8020_']:code(n,m)),assert.AssertionError);
});
test('Create probe flag, slot reads and funnel extraction cannot be inferred from class names',()=>{
  const code=A.inspectClasses('create',A.CREATE);
  for(const [name,method,needle] of [['arm','getDistributableAmount','iconst_1'],
    ['helper','extract','getStackInSlot'],['funnel','activateExtractor','InvManipulationBehaviour.extract']]) {
    assert.throws(()=>A.verifyCreate((n,m)=>code(n,m).filter(l=>n!==name || m!==method || !l.includes(needle))),
      assert.AssertionError);
  }
});
test('unrelated return or null check cannot stand in for the no-player branch',()=>{
  const code=A.inspectClasses('apo',A.APO);
  assert.equal(result.gem.playerFields.length,4);
  assert.throws(()=>A.verifyGemModifier((n,m)=>code(n,m).filter(l=>!l.includes('79: areturn'))),
    /Missing or out-of-order instruction/);
  assert.throws(()=>A.verifyGemModifier((n,m)=>code(n,m).filter(l=>!l.includes('f_81459_'))),
    /Missing or out-of-order instruction/);
});
test('mutations of the live bridge hooks and source checks must fail the audit',()=>{
  for(const needle of ['@At("RETURN")','GemFill.appended','implements GemFill.Scope','if(saved.contains("LootTable")',
    'new GoodsFill','gems.stamp','entries.putIfAbsent','supplies.placed','vacant.set(i)']) {
    assert.throws(()=>A.injectionPoints(file=>A.readSource(file).replaceAll(needle,'omitted')),/missing or reordered/,needle);
  }
});
test('WDA template counts are per file and mixed table halves are preserved',()=>{
  const {bandit_towers:t,shiraz_palace:p}=result.templates;
  assert.deepEqual([t.templates,p.templates,t.pairs.length,p.pairs.length,t.mixed],[26,42,7,0,4]);
  assert.equal(t.legacy,5);
  assert.equal(t.withoutTable+p.withoutTable,12);
  for(const pair of t.pairs.filter(v=>v.leftTable!==v.rightTable)) {
    assert.equal(pair.template,'bandit_towers_roof_terminator_0.nbt');
    assert.deepEqual([pair.leftTable,pair.rightTable].map(k=>k.split('_').pop()).sort(),['normal','treasure']);
  }
});
test('neighbour must be opposite half at the expected relative coordinate with matching facing',()=>{
  const left={pos:[15,7,8],side:'left',facing:'north',table:'a'};
  const right={pos:[16,7,8],side:'right',facing:'north',table:'b'};
  assert.equal(A.collectPairs('fixture',[right,left])[0].rightTable,'b');
  for(const invalid of [[right],[left],[left,{...right,facing:'east'}],[left,{...right,pos:[14,7,8]}],[left,right,right]])
    assert.throws(()=>A.collectPairs('fixture',invalid),/incomplete pair|unpaired half/);
});
