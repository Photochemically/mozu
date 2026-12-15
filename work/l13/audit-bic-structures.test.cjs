'use strict';
const {test} = require('node:test');
const assert = require('node:assert/strict');
const {archive} = require('./audit-lib.cjs');
const {scan} = require('./audit-bic-structures.cjs');
const evidence = require('./audit/bic-structures.json');

test('BiC sets are not extra maps and unreferenced tombstones stay out',()=>{
  assert.equal(evidence.structures.length,31);
  assert.equal(new Set(evidence.structures.map(s=>s.set)).size,31);
  assert.equal(evidence.templates.length,26);
  const ids=new Set(evidence.templates.map(t=>t.id));
  assert.deepEqual(new Set(evidence.structures.map(s=>s.template)),ids);
  assert.equal(ids.size,26);
  assert.deepEqual(evidence.unreferenced,['data/born_in_chaos_v1/structures/tombstone_memesus.nbt']);
  assert.ok(ids.has('born_in_chaos_v1:grave_memesus'));
  assert.equal(evidence.structures.filter(s=>s.template==='born_in_chaos_v1:clown_caravan').length,3);
  assert.equal(evidence.templates.flatMap(t=>t.spawners).length,12);
});

test('refuse missing fingerprints before inspecting untrusted data',()=>{
  assert.throws(()=>scan({sha256:'wrong'}),/audited BiC jar/);
});

test('pinned BiC resources match and changed graphs cannot silently skip extra pieces', {
  skip:!process.env.MOZU_BIC_JAR
},()=>{
  const jar=archive(process.env.MOZU_BIC_JAR);
  assert.deepEqual(scan(jar),evidence);
  const file='data/born_in_chaos_v1/worldgen/template_pool/clown_caravan_plains.json';
  function changed(update) {
    const json=JSON.parse(jar.read(file));
    update(json);
    return {...jar,read:name=>name===file?Buffer.from(JSON.stringify(json)):jar.read(name)};
  }
  assert.throws(()=>scan(changed(p=>p.elements.push(p.elements[0]))),assert.AssertionError);
  assert.throws(()=>scan(changed(p=>p.elements[0].element.processors.processors[0].blocks[0].Name='minecraft:chest')),assert.AssertionError);
  assert.throws(()=>scan(changed(p=>p.elements[0].element.location='born_in_chaos_v1:missing')),/Missing ZIP entry/);
});
