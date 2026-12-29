'use strict';
const assert=require('node:assert/strict');
const test=require('node:test');
const path=require('node:path');
const {archive,readNbt}=require('../l13/audit-lib.cjs');
const {release}=require('./asset-history.cjs');
const s=require('./economy.cjs').sources();
const data=require('./exchange/src/main/resources/plant-costs.json');
const parts=require('./exchange/src/main/resources/plant-parts.json');
const equipment=require('./exchange/src/main/resources/machine-costs.json');
const IE='immersiveengineering:',V='minecraft:';
const ie=archive(path.join(process.env.MOZU_MODS_DIR,s.files.find(n=>n.startsWith('ImmersiveEngineering-'))));
const built=release(40),local=built.modules.find(m=>m.id==='plant_workshop').recipes;
const raw=id=>s.read('data/'+id.replace(':','/recipes/')+'.json');
const read=key=>raw(IE+key);
test('disabling the plant recipes restores 0.39 files, without overriding another route',()=>{
  const before=release(39);
  assert.deepEqual(release(40,{plant_workshop:false}).files,before.files);
  assert.equal(Object.keys(local).length,5);
  for(const [key,r] of Object.entries(local)){
    assert.equal(before.recipes[key],undefined);
    assert.deepEqual(built.recipes[key],r);
  }
});
test('every pinned plant palette, count, occupied position and dimension matches, with no exported geometry',()=>{
  const keys=ie.names.filter(n=>n.endsWith('.nbt')&&n.includes('/structures/multiblocks/'));
  assert.equal(keys.length,22);
  assert.equal(data.length,22);
  assert.equal(new Set(data.map(d=>d.id)).size,22);
  for(const name of keys){
    const id=path.basename(name,'.nbt');
    const row=data.find(d=>d.id===id);
    assert.deepEqual(Object.keys(row).sort(),['id','size','title','totals']);
    const nbt=readNbt(ie.read(name)),seen=new Set(),totals={};
    assert.deepEqual(nbt.size,row.size,id);
    assert(!nbt.palettes);
    for(const {pos,state} of nbt.blocks){
      const block=nbt.palette[state].Name;
      if(block===V+'air')continue;
      assert(pos.every((v,i)=>v>=0&&v<row.size[i]));
      assert(!seen.has(pos.join(',')));seen.add(pos.join(','));
      totals[block]=(totals[block]||0)+1;
    }
    assert.deepEqual(totals,row.totals,id);
  }
  const sum={};
  for(const id of ['excavator','bucket_wheel'])for(const [k,n]of Object.entries(data.find(x=>x.id===id).totals))
    sum[k]=(sum[k]||0)+n;
  assert.deepEqual(sum,data.find(x=>x.id==='excavator_full').totals);
});
test('seventeen workbench costs include actual Forge substitutions, water and the two quarter-turn recipes',()=>{
  assert.equal(new Set(parts.map(m=>m.id)).size,17);
  const known=new Set([...parts,...equipment].map(m=>m.id).concat([IE+'coil_lv',IE+'coil_hv']));
  for(const site of data)for(const id of Object.keys(site.totals))assert(known.has(id),id);
  for(const part of parts){
    const r=raw(part.recipe);
    const turn=[IE+'rs_engineering',IE+'radiator'].includes(part.id);
    assert.equal(r.type,turn?IE+'turn_and_copy':V+(part.width?'crafting_shaped':'crafting_shapeless'));
    if(turn)assert(r.quarter_turn&&!r.eighth_turn&&!r.copy_nbt);
    assert.equal(r.pattern?.length||0,part.height);
    for(const line of r.pattern||[])assert.equal(line.length,part.width);
    const count={};
    for(const cell of r.ingredients||[...r.pattern.join('')].filter(x=>x!==' ').map(x=>r.key[x])){
      if(cell.type)assert.deepEqual(cell,{type:IE+'fluid',amount:1000,tag:V+'water'});
      else assert.equal(Object.keys(cell).length,1);
      const name=cell.type?'@water':cell.item||'#'+cell.tag;
      count[name]=(count[name]||0)+1;
    }
    assert.deepEqual(count,part.inputs,part.recipe);
    assert.deepEqual({count:1,...r.result},{item:part.id,count:part.output});
  }
});
test('hammer loses the plate and each exclusive milling return is below the metal in one block',()=>{
  const reinforced=IE+'blastbrick_reinforced';
  const strip=local.strip_machine_blastbrick_reinforced;
  assert.deepEqual(strip.ingredients,[{type:'forge:nbt',item:reinforced},{item:IE+'hammer'}]);
  assert.deepEqual(strip.result,{item:IE+'blastbrick',count:1});
  const steel='#forge:plates/steel';
  const feed={blastbrick_reinforced:[steel,IE+'nugget_steel'],steel_fence:['#forge:ingots/steel',IE+'nugget_steel'],
    rs_engineering:['#forge:sheetmetals/iron',V+'iron_nugget'],radiator:['#forge:plates/constantan',IE+'nugget_constantan']};
  const sheet=equipment.find(m=>m.id===IE+'sheetmetal_iron');
  assert.equal(sheet.inputs['#forge:plates/iron'],sheet.output);
  for(const [k,[tag,item]] of Object.entries(feed)){
    const block=IE+k,part=parts.find(x=>x.id===block);
    const routes=Object.values(built.recipes).filter(r=>r.type==='create:crushing'&&r.ingredients.some(i=>i.item===block));
    assert.equal(routes.length,1);
    const [r]=routes;
    assert.deepEqual(r.ingredients,[{type:'forge:nbt',item:block}]);
    assert.equal(r.results.length,1);
    const out=r.results[0];
    assert.deepEqual(out,{item,count:out.count});
    assert(Number.isSafeInteger(out.count)&&out.count>0&&out.count*part.output<9*part.inputs[tag]);
  }
});
test('all forty oil and alcohol pairs have known products and one catalyst, with bottle return separate',()=>{
  for(const [type,items,fluid] of [
    ['squeezer',{hemp_seeds:120,wheat_seeds:80,beetroot_seeds:60,pumpkin_seeds:40,melon_seeds:20},'plantoil'],
    ['fermenter',{sugar_cane:80,apple:80,beetroot:40,potato:80,melon_slice:20,glow_berries:100,sweet_berries:50,honey:250},'ethanol']
  ])for(const [name,amount]of Object.entries(items)){
    const r=read(type+'/'+name);
    assert.deepEqual(r.fluid,{amount,fluid:IE+fluid});
    const input=name==='hemp_seeds'?IE+'seed':V+(name==='honey'?'honey_bottle':name);
    assert(r.input.item===input||r.input.tag==='forge:crops/'+name);
    assert.deepEqual(r.result,name==='honey'?{item:V+'glass_bottle'}:undefined);
    assert(r.energy>0);
  }
  const r=read('refinery/biodiesel');
  assert.deepEqual([r.input0,r.input1],[{amount:8,tag:'forge:plantoil'},{amount:8,tag:'forge:ethanol'}]);
  assert.deepEqual(r.catalyst,{tag:'forge:dusts/saltpeter'});
  assert.deepEqual(r.result,{amount:16,fluid:IE+'biodiesel'});
  assert.equal(read('generator_fuel/biodiesel').burnTime,250);
});
test('whole coal, packed coal and coke dust compete for the same raw coal',()=>{
  const singles=read('cokeoven/coke'),blocks=read('cokeoven/coke_block');
  assert.deepEqual([singles.time,singles.creosote,blocks.time,blocks.creosote],[1800,500,16200,5000]);
  assert.equal(read('blastfurnace/fuel_coke').time,1200);
  assert.equal(read('blastfurnace/fuel_coke_block').time,12000);
  assert.equal(read('blastfurnace/steel').time,1200);
  const grind=read('crusher/coke'),arc=read('arcfurnace/steel');
  assert.deepEqual(grind.result,arc.additives[0]);
  assert.deepEqual(arc.results,[{tag:'forge:ingots/steel'}]);
  assert.deepEqual([arc.time,arc.energy,grind.energy,read('metalpress/plate_steel').energy],[400,204800,2400,2400]);
});
