'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),vm=require('node:vm');
const {overlay,check}=require('./growth-preflight.cjs');
test('only one generated material with the existing pixel texture, no recipe or gameplay scripts',()=>{
  const kit=overlay();assert.equal(kit.size,2);
  const [js,image]=[...kit.values()];
  const seen=[];
  const event={create(id){seen.push(id);return this},displayName(){return this},texture(){return this}};
  vm.runInNewContext(js.toString(),{StartupEvents:{registry(type,cb){assert.equal(type,'item');cb(event)}}});
  assert.deepEqual(seen,['expedition_steelwoven_fiber']);
  assert.equal(check([js.toString()],image,kit).status,'matches');
});
test('unknown, partial or duplicate registration never qualifies for a new overlay',()=>{
  const kit=overlay(),[js,image]=[...kit.values()],s=js.toString();
  assert.equal(check(['// unrelated'],null,kit).status,'missing');
  for(const [scripts,png] of [[[s,s],image],[[s],null],[[],image],[[s],Buffer.of(1)],[['// expedition_steelwoven_fiber'],null]])
    assert.equal(check(scripts,png,kit).status,'review');
});
