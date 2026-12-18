'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {execFileSync}=require('node:child_process');
const path=require('node:path');
const {pricing}=require('./pricing.cjs');
const {sampler,random}=require('./draw.cjs');
const {category,prepare,treatment,distribute,retained}=require('./allocate.cjs');
const {calculate}=require('./analyze.cjs');
const {measure,building,policy,odds}=require('../budget.cjs');
const {readPrice,additional}=require('../analyze.cjs');
const rules=require('./policy.json'),proposal=require('./palace-prices.json'),report=require('./results.json');
const p=pricing(),mc=id=>'minecraft:'+id;
const item=(name,count=1)=>({id:mc(name),count});
const site=(key,stacks,main=false)=>({key,table:main?rules.priorityTables[0]:'ordinary',stacks});
const scope=tier=>({kind:'exploration',tier,fresh:true,size:'X'});
const gate=(tier,units=720)=>({index:tier-1,gates:Object.fromEntries(odds.map(k=>[k,1])),units:units*36});
const source=report.scenarios[0];
const palace=source.buildings.find(x=>x.name.endsWith('shiraz_palace'));
const close=(x,y,tol=1e-6)=>assert(Math.abs(x-y)<=tol,x+' != '+y);

test('13 new positive proposals neither replace old values nor hide the unidentified gear arrow',()=>{
  const prev=require('../../loot-price-review/prices.json');
  assert.equal(Object.keys(proposal.items).length,13);
  assert.deepEqual(p.spec,proposal);
  const extra=additional(proposal);
  for(const [id,r] of Object.entries(proposal.items)) {
    assert(!Object.hasOwn(prev.items,id) && readPrice(id)==null);
    assert(r.value>0 && extra(id)===r.value);
  }
  assert.deepEqual(palace.missing,['silentgear:arrow']);
  assert.equal(p.economic('silentgear:arrow'),undefined);
  assert.equal(readPrice(mc('blaze_powder')),4);
  assert.equal(readPrice(mc('slime_ball')),2);
});

test('blocks, ingots, nuggets, dry sponge and salvage cannot be charged twice',()=>{
  assert.equal(p.value(mc('gold_nugget'))*9,6);
  assert.equal(readPrice(mc('gold_nugget')),1);
  assert.equal(p.value(mc('emerald_block')),54);
  assert.equal(p.value(mc('diamond_block')),90);
  assert(!Object.hasOwn(proposal.items,mc('diamond_block')));
  assert.equal(p.value(mc('sponge')),p.value(mc('wet_sponge')));
  for(const [kind,n] of Object.entries({sword:60.25,boots:80,helmet:90,chestplate:120})) {
    assert.equal(p.economic(mc('netherite_'+kind)),n);
    assert.equal(p.equipment[mc('netherite_'+kind)].full,n);
  }
  assert.equal(p.replacement(mc('netherite_chestplate')),60);
  assert.equal(p.economic(mc('diamond_chestplate')),80);
  assert.equal(category(mc('iron_chestplate'),p),'bulk');
});

test('recoverable tools and navigation items share the envelope, maps stay protected',()=>{
  for(const [key,n] of Object.entries({clock:27,compass:19,bow:6.75,crossbow:11,leather_chestplate:8,stone_sword:1})) {
    assert.equal(p.economic(mc(key)),n);
    assert.equal(category(mc(key),p),'bulk');
  }
  const s=prepare([site('one',[item('map'),item('clock'),item('compass')])],p,'devices');
  assert.deepEqual(distribute(s,gate(1,19)).kept,[[1,0,1]]);
});

test('pinned salvage implementation uses durability and per-result loss rolls',()=>{
  const pin=require('../../../mod-audit/manifest.json').find(x=>x.file.startsWith('silent-gear-'));
  const jar=path.join(require('../../loot-valuation/sources.cjs').modsDir(),pin.file);
  const code=execFileSync('javap',['-classpath',jar,'-p','-c','net.silentchaos512.gear.block.salvager.SalvagerTileEntity'],{encoding:'utf8'});
  assert.match(code,/getSalvagedPartsWithChance[\s\S]*getPossibleResults[\s\S]*getSalvageLossRate[\s\S]*tryPercentage[\s\S]*m_41774_/);
  assert.match(code,/double getLossRate[\s\S]*salvagerMinLossRate[\s\S]*ddiv[\s\S]*salvagerMaxLossRate[\s\S]*dmul[\s\S]*dadd/);
});

test('palace projection counts ordinary armor, supply swords and head metadata',()=>{
  const d=source.palace.data;
  assert.equal(Object.keys(d).length,13);
  const origins=k=>d[mc(k)].origins.map(x=>x.table.split('_').at(-1)).sort();
  for(const k of ['helmet','boots','chestplate'])assert.deepEqual(origins('netherite_'+k),['elite','normal']);
  assert.deepEqual(origins('netherite_sword'),['gardens','supply','treasure']);
  assert.deepEqual(d[mc('player_head')].origins[0].flags,['set_nbt']);
  close(d[mc('netherite_chestplate')].any,0.978017);
  close(d[mc('netherite_sword')].units,4.35);
  close(Object.values(d).reduce((n,r)=>n+r.points,0),palace.newPrices[0],1e-5);
  close(palace.oldKnown[0]+palace.newPrices[0]+palace.goldAdjustment[0]+palace.equipmentAdjustment[0],palace.known[0],1e-5);
  assert.deepEqual(source.palace.data,report.scenarios[1].palace.data);
});

test('conditional roll can miss, repeated nested rolls do not multiply by players',()=>{
  const one={type:'item',name:mc('book'),conditions:[{condition:'random_chance',chance:0.25}],
    functions:[{function:'set_count',count:2}]};
  const tables=new Map([['child',{pools:[{entries:[one],rolls:1}]}],
    ['root',{pools:[{entries:[{type:'loot_table',name:'child'}],rolls:2}]}]]);
  const draw=sampler(tables)('root'),rng=random('check');
  assert.deepEqual(draw(()=>0.99),[]);
  assert.deepEqual(draw(()=>0),[item('book',2),item('book',2)]);
  let count=0,hits=0;
  for(let i=0;i<10000;i++){
    const rows=draw(rng);
    count+=rows.length*2;
    if(rows.length)hits++;
  }
  close(count/10000,1,0.04);
  close(hits/10000,1-0.75**2,0.02);
});

test('missing tables, recursion and unsupported count functions fail before sampling',()=>{
  const root=e=>new Map([['box',{pools:[{rolls:1,entries:[e]}]}]]);
  for(const name of ['box','missing'])assert.throws(()=>sampler(root({type:'loot_table',name}))('box'));
  assert.throws(()=>sampler(root({type:'item',name:mc('bread'),functions:[{function:'unknown'}]}))('box'));
});

test('only a new managed instance can spend, charges shared once, no spending at overrun',()=>{
  const get=measure(new Map([['a',{pools:[{rolls:1,entries:[{type:'item',name:mc('iron_ingot')}]}]}]]),p.economic);
  const b=building(get,{a:3});
  const s=prepare([site('one',[item('iron_ingot',20),item('map')])],p,'case');
  for(const f of [{fresh:false},...['gold','private','public','external'].map(kind=>({kind}))])
    assert.equal(distribute(s,treatment(b,{...scope(1),...f})),null);
  assert.throws(()=>treatment(b,scope(0)));
  const cost=treatment(b,scope(1),{tech:21,gem:10,boss:55});
  assert.equal(distribute(s,cost).spent,4);
  const over=treatment(b,scope(1),{affixGain:91});
  assert.equal(over.overrun,1);
  assert.deepEqual(distribute(s,over).kept,[[0,1]]);
});

test('a single building gate preserves a naturally rarer event and limits duplicated sources',()=>{
  const get=measure(new Map([['a',{pools:[{rolls:1,entries:[{type:'item',name:mc('netherite_sword')},{type:'empty',weight:99}]}]}]]),p.economic);
  const b=building(get,{a:1});
  close(treatment(b,scope(5)).gates.apex,1);
  close(treatment(b,scope(3)).gates.apex,1);
  const large=building(get,{a:100});
  close(treatment(large,scope(5)).gates.apex,0.12/(1-0.99**100));
  assert.equal(treatment(large,scope(2)).gates.apex,0);
});

test('one apex item across all containers, in original reward slot with metadata intact',()=>{
  const sword={...item('netherite_sword'),tag:{enchantments:['a']}};
  const sites=[site('z',[item('netherite_ingot',8)]),site('a',[item('map'),sword],true)];
  const before=structuredClone(sites);
  const s=prepare(sites,p,'order'),r=distribute(s,gate(5));
  assert.equal(r.counts.apex,1);
  assert.equal(r.spent,60.25);
  assert.deepEqual(retained(s,r).map(x=>x.stacks),[[item('map'),sword],[null]]);
  const reversed=prepare(sites.slice().reverse(),p,'order');
  assert.deepEqual(retained(reversed,distribute(reversed,gate(5))),retained(s,r));
  assert.deepEqual(sites,before);
  assert.throws(()=>prepare([...sites,sites[0]],p,'order'));
});

test('diamond block and dismantled gear draw from the same potential, no block splitting',()=>{
  const s=prepare([site('a',[item('netherite_chestplate'),item('diamond_chestplate',2),item('diamond_block'),item('diamond',9)])],p,'units');
  const r=distribute(s,gate(5));
  assert.deepEqual(r.kept,[[1,1,0,4]]);
  assert.equal(r.diamonds,4);
  assert.equal(r.diamondPotential,20);
  const blocks=prepare([site('a',[item('diamond_block',2)])],p,'units');
  assert.equal(distribute(blocks,gate(4)).diamonds,0);
  assert.equal(distribute(blocks,gate(5)).diamonds,9);
});

test('I and II exclude growth including convertible dust, without removing ordinary supplies',()=>{
  const s=prepare([site('x',[{id:'silentgear:crimson_steel_dust',count:8},item('bread'),item('torch'),item('map'),item('netherite_ingot')])],p,'basic');
  for(const tier of [1,2])assert.deepEqual(distribute(s,gate(tier)).kept,[[0,1,1,1,0]]);
  assert.deepEqual(distribute(s,gate(5)).kept,[[3,1,1,1,1]]);
});

test('prioritize otherwise empty storage without creating items or moving stacks',()=>{
  const s=prepare([site('a',[item('gold_ingot'),item('bread')],true),site('b',[item('string')]),site('c',[item('string')]),site('d',[])],p,'coverage');
  const r=distribute(s,gate(1,9));
  assert.deepEqual(r.kept,[[0,1],[1],[1],[]]);
  assert.equal(r.spent,4);
  assert(distribute(s,gate(1,9),false).filled.filter(Boolean).length<r.filled.filter(Boolean).length);
  assert.throws(()=>prepare([site('x',[item('book')])],{...p,economic:()=>undefined},'coverage'));
});

test('whole-building caps, both tag sets and the repaired tower alternative stay separate',()=>{
  assert.equal(report.layouts,43);
  assert.equal(report.trials,128);
  const bandit=source.buildings.filter(b=>b.name.endsWith('bandit_towers'));
  assert.deepEqual(bandit.map(b=>b.repair),[false,true]);
  for(const b of bandit) {
    const tier=b.tiers[0];
    assert(tier.priorMaxMeanEmptiedFraction>0.12 && tier.maxMeanEmptiedFraction<0.005);
  }
  for(const sc of report.scenarios)for(const b of sc.buildings) {
    assert.equal(b.tiers.length,5);
    for(const t of b.tiers) {
      assert(t.peak<=t.cap && t.peakDiamondPotential<=rules.diamondWithSalvage[t.tier-1]);
      assert(t.meanSitesWithManagedLoot[1]<=b.refs[1]);
      for(const k of odds)assert(t.upper[k]<=policy.anyHitCeiling[k][t.tier-1]);
    }
  }
});

test('locked inputs reproduce the full report without writes',()=>{
  assert.deepEqual(calculate(),{prices:proposal,report});
});
