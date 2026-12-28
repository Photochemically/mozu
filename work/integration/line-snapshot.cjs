'use strict';
// Read-only check of a halted line in two CLOSED copies of the same overworld.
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
  const changed=['energy','inventory','fluids','queue'].filter(k=>!equal(a[k],b[k]));
  return {machine:a.kind,jobs:a.queue.length,chargeBefore:a.energy,chargeAfter:b.energy,changed};
}

function read(world,x,y,z){
  const list=chunk(path.join(world,'region'),Math.floor(x/16),Math.floor(z/16));
  const found=list.filter(be=>be.x===x&&be.y===y&&be.z===z);
  assert(found.length===1,'master block not found');
  return found[0];
}
module.exports={compare,read};
if(require.main===module){
  try{
    const [a,b,...xyz]=process.argv.slice(2);
    assert(a&&b&&xyz.length===3&&xyz.every(s=>/^-?\d+$/.test(s)&&Math.abs(Number(s))<30000000));
    const fs=require('node:fs'),regions=w=>fs.realpathSync(path.join(w,'region'));
    assert(regions(a)!==regions(b));
    const result=compare(...[a,b].map(w=>read(w,...xyz.map(Number))));
    console.log(JSON.stringify(result));
    if(result.changed.length)process.exitCode=2;
  }catch{
    console.error('No valid comparison. Check the two closed copies, master location, charge and queued inputs.');
    process.exitCode=1;
  }
}
