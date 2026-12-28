'use strict';
// Read-only check of a halted line in two or three CLOSED copies of the same overworld.
// Do not print coordinates, inventory contents, seeds, recipe data or paths.
const {chunk}=require('../l13/loot-valuation/building/capture.cjs');
const path=require('node:path'),assert=require('node:assert/strict'),{isDeepStrictEqual:equal}=require('node:util');
const valid=(x,max)=>Number.isInteger(x)&&x>=0&&x<=max;
const key='expedition_exchange:mixer_energy';

function snapshot(be){
  assert(be&&typeof be.id==='string'&&be.id.startsWith('immersiveengineering:'),'wrong block entity');
  const kind=be.id.includes('arc_furnace')?'arc':be.id.includes('mixer')?'mixer':null;
  assert(kind&&typeof be.inventory==='object'&&Array.isArray(be.inventory.Items)&&
    Array.isArray(be.processor),'select the master block');
  const arc=kind==='arc',slots=arc?26:8;
  assert(be.inventory.Size===slots&&be.processor.length<=(arc?12:8),'unexpected machine layout');
  const inventory=Array(slots).fill(null),reserved=Array(slots).fill(0);
  for(const stack of be.inventory.Items){
    assert(valid(stack.Slot,slots-1)&&!inventory[stack.Slot]&&typeof stack.id==='string'&&
      valid(stack.Count,64)&&stack.Count>0,'unexpected inventory entry');
    inventory[stack.Slot]=stack;
  }
  const primary=new Set();
  for(const job of be.processor){
    assert(typeof job.recipe==='string'&&job.recipe.length&&valid(job.process_processTick,2147483647),'incomplete job');
    const used=job.process_inputSlots;
    assert(Array.isArray(used)&&used.length&&used.every(n=>valid(n,arc?15:7))&&
      new Set(used).size===used.length,'invalid feed positions');
    if(arc){
      assert(used[0]<12&&equal(used.slice(1),[12,13,14,15])&&typeof job.seed==='string'&&
        Array.isArray(job.process_inputAmounts)&&job.process_inputAmounts.length===5&&
        job.process_inputAmounts[0]>0&&job.process_inputAmounts.every(n=>valid(n,64)),'incomplete arc reservations');
      used.forEach((slot,i)=>{reserved[slot]+=job.process_inputAmounts[i];});
    }
    for(const slot of arc?[used[0]]:used){
      assert(!primary.has(slot),'duplicate active feed');
      primary.add(slot);
      if(!arc)reserved[slot]++;
    }
  }
  // Mixer slot IDs do not encode the required counts. Check presence only, not a full recipe match.
  assert(reserved.every((n,i)=>n<=(inventory[i]?.Count||0)),'reserved inputs missing');
  const power=be[arc?'energy':key];
  assert(valid(power?.energy,arc?64000:16000),'power missing or invalid');
  const fluids=arc?[]:be.tank?.fluids;
  assert(Array.isArray(fluids)&&fluids.every(f=>typeof f.FluidName==='string'&&valid(f.Amount,8000)&&f.Amount>0)
    &&fluids.reduce((n,f)=>n+f.Amount,0)<=8000,'fluid state missing or invalid');
  return {id:be.id,kind,energy:power.energy,inventory,fluids,queue:be.processor};
}

function compare(before,after){
  const a=snapshot(before),b=snapshot(after);
  assert(a.id===b.id&&a.kind===b.kind,'machine changed');
  // IE reads a missing int[] as empty and writes it on the next save. Only
  // the mixer falls back to recipe counts in both cases. Preserve the raw
  // observation and never relax the arc's per-slot reservation check.
  const explicit=queue=>queue.map(job=>({process_inputAmounts:[],...job}));
  const emptyMixerAmounts=a.kind==='mixer'&&!equal(a.queue,b.queue)&&equal(explicit(a.queue),explicit(b.queue));
  const changed=['energy','inventory','fluids','queue'].filter(k=>
    !(k==='queue'&&emptyMixerAmounts)&&!equal(a[k],b[k]));
  return {machine:a.kind,jobs:a.queue.length,chargeBefore:a.energy,chargeAfter:b.energy,changed,
    ...(emptyMixerAmounts?{emptyMixerAmounts:true}:{})};
}

// Fixed workshop fixture only, with no material input or output between
// captures. Supply energy separately. Balances cannot prove metered FE use.
function cycle(halted,reloaded,finished){
  const result=compare(halted,reloaded);
  assert(!result.changed.length,'halted state changed');
  const a=snapshot(halted),b=snapshot(finished);
  const ie='immersiveengineering:',mc='minecraft:';
  assert(a.id===b.id&&b.queue.length===0&&a.energy===b.energy,'unexpected completion state');
  const matches=(s,slot,id,n)=>s.inventory[slot]?.id===id&&s.inventory[slot].Count===n;
  const occupied=s=>s.inventory.filter(Boolean).length;
  if(a.kind==='arc'){
    assert(a.id===ie+'arc_furnace_master'&&a.energy===177&&a.queue.length===2&&
      a.queue.every(job=>job.recipe===ie+'arcfurnace/steel'&&job.process_processTick===40&&
        equal(job.process_inputAmounts,[1,1,0,0,0])&&matches(a,job.process_inputSlots[0],mc+'iron_ingot',1))&&
      matches(a,12,ie+'dust_coke',2)&&occupied(a)===6,'unexpected paired steel feed');
    for(const [s,wear] of [[a,40],[b,400]])for(const slot of [23,24,25])
      assert(matches(s,slot,ie+'graphite_electrode',1)&&s.inventory[slot].tag?.graphDmg===wear,'electrode mismatch');
    assert(occupied(b)===5&&matches(b,16,ie+'ingot_steel',2)&&matches(b,22,ie+'slag',2),'steel balance mismatch');
  }else{
    const job=a.queue[0];
    assert(a.id===ie+'mixer_master'&&a.energy===3&&a.queue.length===1&&
      job.recipe===ie+'mixer/concrete'&&job.process_processTick===100&&
      equal(job.process_inputSlots,[0,1,2])&&equal(job.process_inputTanks,[0])&&
      (!Object.hasOwn(job,'process_inputAmounts')||equal(job.process_inputAmounts,[]))&&
      occupied(a)===3&&matches(a,0,mc+'sand',2)&&matches(a,1,ie+'slag_gravel',1)&&
      matches(a,2,mc+'clay_ball',1),'unexpected concrete feed');
    const fluid=(s,slot,id,n)=>s.fluids[slot]?.FluidName===id&&s.fluids[slot].Amount===n;
    assert(a.fluids.length===2&&fluid(a,0,mc+'water',400)&&fluid(a,1,ie+'concrete',100)&&
      occupied(b)===0&&b.fluids.length===1&&fluid(b,0,ie+'concrete',500),'concrete balance mismatch');
  }
  return {...result,completed:true};
}

function read(world,x,y,z){
  const list=chunk(path.join(world,'region'),Math.floor(x/16),Math.floor(z/16));
  const found=list.filter(be=>be.x===x&&be.y===y&&be.z===z);
  assert(found.length===1,'master block not found');
  return found[0];
}
module.exports={compare,cycle,read,snapshot};
if(require.main===module){
  try{
    const args=process.argv.slice(2),full=args[0]==='--cycle';
    if(full)args.shift();
    const worlds=args.splice(0,full?3:2);
    assert(worlds.length===(full?3:2)&&args.length===3&&args.every(s=>/^-?\d+$/.test(s)&&Math.abs(Number(s))<30000000));
    const fs=require('node:fs'),regions=w=>fs.realpathSync(path.join(w,'region'));
    assert(new Set(worlds.map(regions)).size===worlds.length);
    const result=(full?cycle:compare)(...worlds.map(w=>read(w,...args.map(Number))));
    console.log(JSON.stringify(result));
    if(result.changed.length)process.exitCode=2;
  }catch{
    console.error('No valid comparison. Check closed copies, master location, charge, queued inputs and expected outputs.');
    process.exitCode=1;
  }
}
