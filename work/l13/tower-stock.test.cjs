'use strict';
const {test}=require('node:test'),fs=require('node:fs'),assert=require('node:assert/strict');
const {compile,output,signature}=require('./tower-stock.cjs');

test('21 original stocked barrels match their individual debits and slot digests',()=>{
  const result=compile();
  assert.equal(result.text,fs.readFileSync(output,'utf8').replaceAll('\r\n','\n'));
  assert.deepEqual(result.summary,{
    lookout_tower:{barrels:8,slots:115,items:116,estimate36:528},
    dark_tower:{barrels:13,slots:87,items:87,estimate36:3564}
  });
});

test('inventory load ordering is irrelevant, slot substitution and unpriced stacks are not',()=>{
  const a={Slot:3,id:'minecraft:bone',Count:1},b={Slot:1,id:'minecraft:apple',Count:2};
  assert.deepEqual(signature([a,b]),signature([b,a]));
  assert.notEqual(signature([a,b])[3],signature([a,{...b,Slot:4}])[3]);
  assert.throws(()=>signature([a,{...b,Slot:3}]));
  assert.throws(()=>signature([{...a,id:'other:missing'}]));
});
