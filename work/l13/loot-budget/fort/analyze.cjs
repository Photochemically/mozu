'use strict';
// Prices are conditional on the original barrel table and its exact item data.
const assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path');
const {createHash}=require('node:crypto');
const {archive,readNbt}=require('../../audit-lib.cjs');
const {inspect,forgeDefault}=require('../../pumpkin-review/audit-pumpkin-review.cjs');
const {openMc,openJar}=require('../../loot-valuation/sources.cjs');
const {measure}=require('../budget.cjs');
const {pricing}=require('../large/pricing.cjs');
const {preview,sources}=require('../gear-arrow/analyze.cjs');
const prior=require('../gear-arrow/results.json');
const {inputs}=require('../stages.cjs');
const {encode}=require('../analyze.cjs');
const table='dungeons_arise:chests/illager_fort/illager_fort_barrels';
const cocoa='minecraft:cocoa_beans', rocket='minecraft:firework_rocket';
const cap=[0,1,2,4,8]; // proposed number of four-star rockets per shared structure
const round=n=>{assert(Number.isFinite(n));return +n.toFixed(8);};
const near=(a,b)=>assert(Math.abs(a-b)<1e-7,a+' != '+b);

function verifyRecipe() {
  const mc=openMc(),recipe=id=>JSON.parse(mc.read('data/minecraft/recipes/'+id+'.json'));
  const cookie=recipe('cookie'),dye=recipe('brown_dye');
  assert.deepEqual(cookie.pattern,['#X#']);
  assert.deepEqual(cookie.key,{'#':{item:'minecraft:wheat'},X:{item:cocoa}});
  assert.deepEqual(cookie.result,{item:'minecraft:cookie',count:8});
  assert.deepEqual(dye.ingredients,[{item:cocoa}]);
  assert.deepEqual(dye.result,{item:'minecraft:brown_dye'});
  for(const k of ['firework_rocket','firework_star'])
    assert.equal(recipe(k).type,'minecraft:crafting_special_'+k);
  const forge=process.env.MOZU_FORGE_SRG_JAR||forgeDefault('srg');
  assert.equal(archive(forge).sha256,require('../../loot-injection-review/loot-injection-review.json').sha256.forge);
  const [craft,star,entity]=['item.crafting.FireworkRocketRecipe','item.crafting.FireworkStarRecipe',
    'entity.projectile.FireworkRocketEntity'].map(n=>'net.minecraft.world.'+n);
  const api=inspect(forge,[craft,star,entity]);
  function check(c,m,...keys) {
    const lines=api.code(c,m).map(x=>x.replace(/\s+/g,' '));
    let i=0;
    for(const k of keys) {
      while(i<lines.length && !lines[i].includes(k))i++;
      assert(i++<lines.length,'Changed '+c+' '+m+' '+k);
    }
  }
  check(craft,'<clinit>','Items.f_42516_','f_43837_','Items.f_42403_','f_43838_','Items.f_42689_','f_43839_');
  check(craft,'m_5818_','f_43837_','f_43838_','iinc 4, 1','iconst_3','if_icmple','f_43839_');
  check(craft,'m_5874_','Items.f_42688_','iconst_3','"<init>"','f_43838_','iinc 6, 1','f_43839_',
    'String Explosion','String Flight','String Explosions');
  check(star,'<clinit>','Items.f_42403_','f_43880_');
  check(star,'m_5818_','f_43880_');
  check(entity,'m_37087_','String Explosions','ListTag.isEmpty','float 5.0f','ListTag.size',
    'iconst_2','imul','i2f','fadd','Math.sqrt','fmul','m_6469_');
}

function inventory(wda) {
  const prefix='data/dungeons_arise/structures/illager_fort/illager_fort_';
  const pool='fortified/illager_fort/illager_fort_rooms';
  const rooms=JSON.parse(wda.read('data/dungeons_arise/worldgen/template_pool/'+pool+'.json'));
  assert.equal(rooms.fallback,'minecraft:empty');
  const files=wda.names.filter(n=>n.startsWith(prefix)&&n.endsWith('.nbt'));
  assert.equal(files.length,21);
  const main=[],repairs=[],roomBarrels={},slots=[];
  for(const file of files) {
    const name=file.slice(prefix.length,-4),part=/^part_[0-7]$/.test(name);
    const blocks=readNbt(wda.read(file)).blocks;
    let n=0;
    if(part)slots.push(blocks.filter(b=>b.nbt?.pool==='dungeons_arise:'+pool).length);
    for(const {nbt:b,pos} of blocks) {
      if(b?.LootTable===table) {
        assert.equal(b.id,'minecraft:barrel');
        n++;
      }
      if(b?.LootTable==='dungeons_arise:chests/illager_fortress_small') {
        assert(part && b.id==='minecraft:barrel');
        repairs.push(name+'@'+pos.join(','));
      }
    }
    if(part)main.push(n);
    else if(name.startsWith('room_'))roomBarrels['dungeons_arise:illager_fort/illager_fort_'+name]=n;
    else assert.equal(n,0);
  }
  const sum=xs=>xs.reduce((a,b)=>a+b,0);
  assert.equal(main.length,8);
  assert.equal(sum(main),29);
  assert.equal(sum(slots),15);
  assert.deepEqual(Object.keys(roomBarrels).sort(),rooms.elements.map(x=>x.element.location).sort());
  assert(rooms.elements.length===9 && rooms.elements.every(x=>x.weight===1 && x.element.processors==='minecraft:empty'));
  assert.deepEqual(Object.values(roomBarrels).sort(),[0,0,0,0,0,0,0,0,1]);
  assert.equal(repairs.length,2);
  return {body:sum(main),repairs:repairs.sort(),sockets:sum(slots),roomBarrels};
}

function validate(tableBytes) {
  const pools=JSON.parse(tableBytes).pools;
  const find=(n,id)=>pools[n].entries.find(e=>e.name===id).functions;
  const count=max=>({function:'minecraft:set_count',count:{min:1,max}});
  assert.deepEqual(find(0,cocoa),[count(4)]);
  const [quantity,data]=find(1,rocket);
  assert.deepEqual(quantity,count(16));
  assert.equal(data.function,'minecraft:set_nbt');
  assert(data.tag.startsWith('{Fireworks:{Flight:3b,Explosions:['));
  assert.deepEqual([...data.tag.matchAll(/\{Type:(\d+)/g)].map(x=>+x[1]),[0,2,4,4]);
  // Same complete table hash as the bridge's FORT_BARREL repair. A different
  // rocket, including a different explosion payload, must be reviewed separately.
  const sha256=createHash('sha256').update(tableBytes).digest('hex');
  assert.equal(sha256,'e26d4127677e236c22668482118b965d93ea939b9591104b7c4c15d93d2a76db');
  return {sha256,flight:3,stars:4,explosionParameter:5+2*4};
}

// Exact convolution of independent container rolls, saturating only at the
// largest proposed allowance. Means before capping come from the full count.
function pressure(n,p,extra,q,unit) {
  assert([n,extra].every(x=>Number.isInteger(x)&&x>=0 && x<=512));
  assert([p,q].every(x=>Number.isFinite(x)&&x>=0&&x<=1));
  const top=cap.at(-1);
  let pmf=[1,...Array(top).fill(0)];
  for(let i=0;i<n+extra;i++) {
    const hit=i<n?p:p*q;
    const next=pmf.map(x=>x*(1-hit));
    pmf.forEach((v,j)=>{for(let k=1;k<=16;k++)next[Math.min(top,j+k)]+=v*hit/16;});
    pmf=next;
  }
  near(pmf.reduce((a,b)=>a+b,0),1);
  const expected=(n+q*extra)*p*8.5;
  const kept=cap.map(k=>pmf.reduce((a,b,i)=>a+b*Math.min(i,k),0));
  return {fixed:n,extraTrials:extra,extraProbability:q,any:round(1-pmf[0]),expected:round(expected),
    points:round(expected*unit),meanAfterCap:kept.map(round),pointsAfterCap:kept.map(x=>round(x*unit))};
}

function calculate() {
  verifyRecipe();
  const wda=openJar('DungeonsArise-'),sites=inventory(wda);
  const payload=validate(wda.read('data/dungeons_arise/loot_tables/'+table.split(':')[1]+'.json'));
  const prices=pricing(),root=sources().filter(x=>x.table===table);
  assert.equal(root.length,1);
  for(const id of [cocoa,rocket])assert.equal(prices.economic(id),undefined);
  // One paper, three propulsion powder and one powder per star per batch of three.
  // Dye and decoration are excluded. A trail is not a recoverable diamond.
  const units={[cocoa]:prices.value('minecraft:potato'),
    [rocket]:(prices.value('minecraft:paper')+(payload.flight+payload.stars)*prices.value('minecraft:gunpowder'))/3};
  assert.deepEqual(units,{[cocoa]:.5,[rocket]:5});
  const scenarios=inputs().map((map,i)=>{
    const base=measure(map,prices.economic)(table);
    assert.deepEqual(Object.keys(base.pending).sort(),[cocoa,rocket,'silentgear:arrow']);
    const price=id=>units[id]??prices.economic(id);
    const before=measure(map,price)(table);
    const after=measure(preview(map,root),price)(table);
    assert.deepEqual(Object.keys(before.pending),['silentgear:arrow']);
    assert.deepEqual(after.pending,{});
    assert.deepEqual(before.items,base.items);
    const sum=r=>Object.values(r.points).reduce((a,b)=>a+b,0);
    const old=prior.scenarios[i].byTable.find(x=>x.table===table);
    near(sum(base),old.knownBefore);
    const items=Object.entries(units).map(([id,value])=>{
      const {expected,atLeastOnce}=before.items.get(id);
      near(expected,atLeastOnce*(id===cocoa?2.5:8.5));
      return {id,value,expected:round(expected),hit:round(atLeastOnce),points:round(value*expected)};
    });
    const gain=items.reduce((n,x)=>n+x.points,0);
    near(sum(before),old.knownBefore+gain);
    near(sum(after),old.knownAfter+gain);
    const p=before.items.get(rocket).atLeastOnce,n=sites.body+sites.repairs.length;
    return {includeOptional:!!i,items,known:round(sum(before)),unpriced:before.pending,
      withOrdinaryArrowPreview:round(sum(after)),rockets:{
        body:pressure(sites.body,p,0,0,units[rocket]),withRepairs:pressure(n,p,0,0,units[rocket]),
        fullIndependentRooms:pressure(n,p,sites.sockets,1/9,units[rocket]),
        allBarrelRooms:pressure(n,p,sites.sockets,1,units[rocket])}};
  });
  return {schema:1,mode:'offline-proposal',table,payload,sites,proposedRocketCap:cap,scenarios};
}
if(require.main===module) {
  const args=process.argv.slice(2),out=path.join(__dirname,'results.json');
  assert(!args.length || (args.length===1 && args[0]==='--write'));
  const data=calculate();
  if(args.length)fs.writeFileSync(out,encode(data));
  else assert.deepEqual(data,JSON.parse(fs.readFileSync(out)));
  for(const s of data.scenarios)console.log(s.includeOptional,s.known,s.rockets.withRepairs);
}
module.exports={calculate,pressure,validate};
