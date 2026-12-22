'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const catalog=require('./catalog.cjs').audit();
test('pinned urban asset references and all multi-chunk footprints resolve',()=>{
  assert.equal(catalog.buildings,37);assert.equal(catalog.multi,14);
  assert.deepEqual(catalog.layout,{'2x2':11,'2x1':1,'3x3':2});
  assert.equal(catalog.parts,207);assert.equal(catalog.references,276);assert.equal(catalog.distinctUsed,135);
});
test('do not assume every part is a six-block room, a full wall, or pre-furnished',()=>{
  assert.equal(catalog.large.length,9);assert.equal(Math.max(...catalog.large.map(x=>x.slices)),24);
  assert.equal(catalog.palettes,30);assert.equal(catalog.glassPane,10);assert.equal(catalog.ironBars,14);
  assert.equal(catalog.literalVanillaBedFiles,0);assert.equal(catalog.runtimeAcceptancePassed,false);
});
