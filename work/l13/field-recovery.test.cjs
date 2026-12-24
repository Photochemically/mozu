'use strict';
const {test}=require('node:test');
const assert=require('node:assert/strict');
const {archive,readNbt}=require('./audit-lib.cjs');
const {inspectSurvey,replay}=require('./field-survey.cjs');
const path=require('node:path');
const pins=require('../mod-audit/manifest.json');

test('the two suspect pub anchors belong to upward frames with intact food',()=>{
  const pin=pins.find(r=>r.file.startsWith('DungeonsArise-'));
  const jar=archive(process.env.MOZU_WDA_JAR||path.join(process.env.MOZU_MODS,pin.file));
  assert.equal(jar.sha256.toLowerCase(),pin.sha256.toLowerCase());
  const pub=readNbt(jar.read('data/dungeons_arise/structures/greenwood_pub/greenwood_pub_0.nbt'));
  const frames=pub.entities.filter(e=>e.nbt.id==='minecraft:item_frame');
  assert.equal(frames.length,2);
  assert.deepEqual(frames.map(({nbt:t,pos,blockPos})=>{
    assert.deepEqual(pos.map(Math.floor),blockPos);
    assert.equal(t.Facing,1);
    return [t.TileX,t.TileY,t.TileZ,t.Item.id];
  }).sort((a,b)=>a[0]-b[0]),[[-106,-32,-216,'minecraft:cooked_chicken'],[-99,-32,-208,'minecraft:cookie']]);
});

// Synthetic conservative perimeter, not a recorded build or an acceptance verdict.
function sample(seed='20261104',cold=false){
  const bytes=Buffer.alloc(Math.ceil(79*103/8));
  let available=0;
  for(let x=0;x<79;x++)for(let z=0;z<103;z++){
    if(Math.hypot(Math.max(0,Math.abs(x-39)-34),Math.max(0,Math.abs(z-51)-46))>6)continue;
    if(x>=10&&x<69&&z>=10&&z<93)continue;
    if(cold&&!(x<4&&z<24))continue;
    const n=z*79+x;bytes[n>>3]|=1<<(n&7);available++;
  }
  let len=bytes.length;while(len&&bytes[len-1]===0)len--;
  const window={x:721,y:62,z:209,width:79,depth:103,open:bytes.subarray(0,len).toString('base64')};
  const unfunded=['grave_2_dling'],result=replay(window,2,seed,unfunded,8125);
  const placed=result.plots.map(p=>p.id);
  return {seed,field:{window,unfunded,ground:8125,usable:result.usable,chancePerTenThousand:result.chance,
    planned:placed,placed,trace:{plots:result.plots},exhausted:[],obstructed:[],
    survey:{coldAtRequest:33,requestedChunks:35+placed.length*2,waitSteps:2,clearBeforeExclusions:available,
      excludedColumns:{height:8125-available}}}};
}
test('separate a healthy miss, a narrow strip and a zero-roll positive control',()=>{
  const miss=inspectSurvey(sample(),2);
  assert.equal(miss.outcome,'miss');
  assert.equal(miss.usable,3228);
  assert.deepEqual(miss.draws,[{roll:7876,threshold:3972}]);
  assert.equal(inspectSurvey(sample('20263778',true),2).outcome,'no-funded-fit');
  const hit=sample('20263778');
  assert.equal(inspectSurvey(hit,2).outcome,'placed');
  assert.deepEqual(hit.field.placed,['grave_somfunambulist']);
});
test('reject missing columns, missing requests, changed coordinates or forged rejection counts',()=>{
  for(const edit of [f=>f.survey.clearBeforeExclusions--,f=>f.survey.requestedChunks=1,
    f=>f.trace.plots[0].origin.x++,f=>f.survey.excludedColumns.unloaded=0,f=>f.survey.waitSteps=-1,f=>f.survey.coldAtRequest=200]){
    const report=sample('20263778');edit(report.field);assert.throws(()=>inspectSurvey(report,2));
  }
});
