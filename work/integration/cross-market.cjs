'use strict';
// Compare material throughput, not a conversion between stress, fuel, time and emeralds.
const assert=require('node:assert/strict');
const {batch,sources}=require('./economy.cjs');
const {offers}=require('./circular.cjs');
const {assemble}=require('./build.cjs');
const ie='immersiveengineering:',mc='minecraft:',cr='create:';
const forms={
  [ie+'stick_iron']:'iron','silentgear:iron_rod':'iron',[ie+'stick_steel']:'steel',
  [ie+'stick_aluminum']:'aluminum',[ie+'wire_steel']:'steel',[ie+'wire_aluminum']:'aluminum',
  [ie+'wire_copper']:'copper',[ie+'wire_electrum']:'electrum'
};

// Primary metal, lowest base price and ingots in the ordinary recipe (empty bucket after use).
const sales={
  [mc+'bucket']:['iron',3,3],[mc+'iron_pickaxe']:['iron',8,3],
  [mc+'iron_helmet']:['iron',5,5],[mc+'iron_chestplate']:['iron',9,8],[mc+'iron_leggings']:['iron',7,7],
  [mc+'iron_boots']:['iron',4,4],[mc+'iron_axe']:['iron',3,3],
  [ie+'drillhead_iron']:['iron',20,13],[ie+'drillhead_steel']:['steel',32,13],[ie+'sawblade']:['steel',20,8]
};
const additional=[...Object.keys(forms),...Object.keys(sales)];
const ingot=m=>['iron','copper'].includes(m)?mc+m+'_ingot':ie+'ingot_'+m;
const grain=m=>m==='iron'?mc+'iron_nugget':ie+'nugget_'+m;
function compareRoutes(src,built){
  const read=(ns,k)=>src.read('data/'+ns.slice(0,-1)+'/recipes/'+k+'.json');
  const rows=[];
  function record(metal,path,recipe,inputs,output,n,options={}){
    const r=batch(recipe);
    assert.deepEqual(r.components.sort(),inputs.slice().sort(),path);
    assert.deepEqual(r.result,n===1?{item:output}:{item:output,count:n},path);
    assert.equal(recipe.results?.length??1,1);
    rows.push({metal,path,inputs,output,n,...options});
  }
  function stamp(m,path,r,mold,inputs,output,n){
    assert.equal(r.type,ie+'metal_press');
    assert.equal(r.mold,ie+'mold_'+mold);
    assert.equal(r.energy,2400);
    let o=r.result;
    if(o.base_ingredient)o={...o.base_ingredient,count:o.count};
    if(o.tag){
      assert.deepEqual(o,{tag:'forge:'+mold+'s/'+m,...(n===1?{}:{count:n})});
      assert(src.tags[o.tag].includes(output),path);
      o={item:output,...(n===1?{}:{count:n})};
    }
    record(m,path,{...r,result:o},inputs,output,n,{fe:r.energy});
  }
  for(const m of ['iron','copper','aluminum','steel','electrum']){
    const i='#forge:ingots/'+m,p='#forge:plates/'+m,plate=ie+'plate_'+m;
    const paired=m==='iron'||m==='copper';
    const sheet=paired?cr+m+'_sheet':plate;
    assert.deepEqual(src.tags[i.slice(1)],[ingot(m)]);
    assert.deepEqual([...src.tags[p.slice(1)]].sort(),[...new Set([sheet,plate])].sort());
    const make=k=>read(ie,'crafting/'+k);
    const press=kind=>read(ie,'metalpress/'+kind+'_'+m);
    const kinetic=read(cr,'pressing/'+(paired?m+'_ingot':'compat/immersiveengineering/plate_'+m));
    assert.equal(kinetic.type,cr+'pressing');
    record(m,'kinetic-plate',kinetic,[i],sheet,1,{power:'rotation'});
    record(m,'hammer',make('plate_'+m+'_hammering'),[i,ie+'hammer'],plate,1,{tool:'hammer'});
    stamp(m,'metal-plate',press('plate'),'plate',[i],plate,1);
    if(paired){
      stamp(m,'finish',built.recipes['finish_plate_'+m],'plate',[sheet],plate,1);
      stamp(m,'scrap-plate',built.recipes['press_scrap_'+m],'plate',Array(9).fill(m==='iron'?grain(m):'#forge:nuggets/copper'),plate,1);
    }
    if(m!=='iron'){
      const wire=ie+'wire_'+m;
      const saw=read(cr,'cutting/compat/immersiveengineering/wire_'+m);
      assert.equal(saw.type,cr+'cutting');
      assert.equal(saw.processingTime,50);
      record(m,'saw',saw,[p],wire,2,{power:'rotation',recipeTime:saw.processingTime});
      record(m,'cut',make('wire_'+m),[p,ie+'wirecutter'],wire,1,{tool:'wirecutter'});
      stamp(m,'metal-wire',press('wire'),'wire',[i],wire,2);
      stamp(m,'scrap-wire',built.recipes['press_wire_'+m],'wire',Array(9).fill(m==='copper'?'#forge:nuggets/copper':grain(m)),wire,2);
    }
    if(['iron','steel','aluminum'].includes(m)){
      record(m,'hand-rod',make('stick_'+m),[i,i],ie+'stick_'+m,4);
      stamp(m,'press-rod',press('rod'),'rod',[i],ie+'stick_'+m,2);
      if(m==='iron')record(m,'second-rod',read('silentgear:','iron_rod'),[i,i],'silentgear:iron_rod',4);
    }
    // Both directions; distinguish the fixed centre from eight alternatives.
    if(paired){
      record(m,'pack-block',read(mc,m+'_block'),Array(9).fill(ingot(m)),mc+m+'_block',1);
      record(m,'unpack-block',read(mc,m==='iron'?'iron_ingot_from_iron_block':'copper_ingot'),[mc+m+'_block'],ingot(m),9);
      if(m==='iron'){
        record(m,'pack',read(mc,'iron_ingot_from_nuggets'),Array(9).fill(grain(m)),ingot(m),1);
        record(m,'unpack',read(mc,'iron_nugget'),[ingot(m)],grain(m),9);
      }else{
        record(m,'pack',read(cr,'crafting/materials/copper_ingot'),Array(9).fill('#forge:nuggets/copper'),ingot(m),1);
        record(m,'unpack',read(cr,'crafting/materials/copper_nugget'),[i],cr+'copper_nugget',9);
        record(m,'ie-pack',make('nugget_copper_to_copper_ingot'),[grain(m),...Array(8).fill('#forge:nuggets/copper')],ingot(m),1);
        record(m,'ie-unpack',make('copper_ingot_to_nugget_copper'),[ingot(m)],grain(m),9);
      }
    }else{
      for(const [small,group,large] of [['nugget','nuggets','ingot'],['ingot','ingots','storage']]){
        const from=small+'_'+m,to=large+'_'+m;
        record(m,'pack-'+large,make(from+'_to_'+to),[ie+from,...Array(8).fill('#forge:'+group+'/'+m)],ie+to,1);
        record(m,'unpack-'+large,make(to+'_to_'+from),[ie+to],ie+from,9);
      }
    }
  }
  const arc=read(ie,'arcfurnace/steel'),blast=read(ie,'blastfurnace/steel');
  assert.deepEqual(arc,{type:ie+'arc_furnace',input:{tag:'forge:ingots/iron'},
    additives:[{tag:'forge:dusts/coal_coke'}],results:[{tag:'forge:ingots/steel'}],slag:{tag:'forge:slag'},time:400,energy:204800});
  assert.deepEqual(blast,{type:ie+'blast_furnace',input:arc.input,result:arc.results[0],slag:arc.slag,time:1200});
  assert.deepEqual(src.tags['forge:slag'],[ie+'slag']);
  assert.deepEqual(src.tags['forge:dusts/coal_coke'],[ie+'dust_coke']);
  return {rows,steel:{arc:{fe:arc.energy,ticks:arc.time,cokeDust:1},blast:{ticks:blast.time,fuel:true},slag:1}};
}

// Work in half-nuggets so two rods or wires equal exactly one ingot, including mixed leftovers.
function units(m,id){
  if(id===mc+m+'_block'||id===ie+'storage_'+m)return 162;
  if([grain(m),'#forge:nuggets/'+m].includes(id)||m==='copper'&&id===cr+'copper_nugget')return 2;
  if([ingot(m),'#forge:ingots/'+m,'#forge:plates/'+m,ie+'plate_'+m].includes(id)
      || ['iron','copper'].includes(m)&&id===cr+m+'_sheet')return 18;
  if(forms[id]===m)return 9;
  throw Error('Unaccounted '+m+' ingredient '+id);
}
function settle(rows){
  let even=0,loss=0;
  for(const r of rows){
    const inputs=r.inputs.slice();
    if(r.tool){
      const i=inputs.indexOf(ie+r.tool);
      assert(i>=0);inputs.splice(i,1);
    }
    const total=inputs.reduce((sum,id)=>sum+units(r.metal,id),0);
    const out=units(r.metal,r.output)*r.n;
    assert(out<=total,r.path+' creates '+r.metal);
    if(out<total)loss++;else even++;
  }
  return {even,loss};
}
function cross(item,metal,grains,price){
  assert(Number.isSafeInteger(grains)&&grains>=0&&Number.isSafeInteger(price)&&price>0);
  assert(['iron','steel','aluminum'].includes(metal));
  // Floor the final allocation, never each intermediate sale. Sales to any mixture of the
  // listed buyers consume a disjoint share of the same metal. Fuel costs ignored in this bound.
  const routes=metal==='iron'?[['smith',1,2],['rods',2,4],['steel',1,2]]:
    metal==='steel'?[['steel',1,2]]:[['wire',2,3]];
  const exits=routes.map(([channel,n,ask])=>({channel,ask,
    oldIfOne:Math.floor(grains/9)*n,now:Math.floor(Math.floor(grains/9)*n/ask),
    margin9:grains*n-9*ask*price}));
  return {item,grains,price,exits,safe:exits.every(e=>e.margin9<=0)};
}
function scan(report){
  const rows=[],missing=additional.filter(item=>!report.hits.some(h=>h.item===item));
  for(const hit of report.hits){
    const item=hit.item;
    if(!additional.includes(item))continue;
    const metal=forms[item]||sales[item][0];
    for(const t of hit.trials){
      const row={item,damage:t.damage};
      rows.push(row);
      if(hit.recipe!==ie+'recycling/'+item.split(':')[1] || t.selected!==hit.recipe ||
        hit.required!==1 || !t.matches || t.tagged){row.state='unverified';continue;}
      let grains=0;
      for(const [id,n] of t.returned){
        if(id===ingot(metal))grains+=9*n;
        else if(id===grain(metal)||metal==='copper'&&id===cr+'copper_nugget')grains+=n;
        else {grains=null;break;}
      }
      if(grains===null){row.state='unverified';continue;}
      row.grains=grains;
      if(!grains)row.state='no-output';
      else if(forms[item])row.state=grains>4?'excess':'bounded';
      else if(grains>9*sales[item][2])
        row.state='unexpected-return';
      else if(!t.damage){
        // Conditional sale quote, not evidence that this villager actually has the listing.
        const price=Math.min(sales[item][1],Math.max(1,Math.ceil(grains/18)));
        row.bound=cross(item,metal,grains,price);
        row.state=row.bound.safe?'bounded':'excess';
      }else row.state='wear-sample';
    }
  }
  return {rows,missing,alerts:rows.filter(r=>['unverified','excess','unexpected-return'].includes(r.state))};
}
function audit(src=sources(),built=assemble(),stock=offers(src)){
  const {rows,steel}=compareRoutes(src,built);
  const costs=require('./workshop-cost.cjs'),{rules,buyers}=require('./recovery.cjs').market(src,stock,built);
  assert.deepEqual(stock.filter(r=>['STEEL.ingot','DRILLHEAD_IRON','DRILLHEAD_STEEL','SAWBLADE'].includes(r.key))
    .map(r=>[r.key,...r.range,r.uses,r.xp,r.multiplier]),[
      ['STEEL.ingot',3,6,12,10,0.05],['DRILLHEAD_IRON',20,40,3,15,0.2],
      ['SAWBLADE',20,40,3,15,0.2],['DRILLHEAD_STEEL',32,48,3,30,0.2]]);
  // Bound actual returns separately. These are material ceilings, not proof of recycling eligibility.
  const ceilings=[];
  for(const [id,[metal,base,expected]] of Object.entries(sales)){
    const [ns,name]=id.split(':');
    const recipe=batch(src.read('data/'+ns+'/recipes/'+(ns==='minecraft'?'':'crafting/')+name+'.json'));
    assert.deepEqual(recipe.result,{item:id});
    let total=0;
    for(const part of recipe.components){
      if(part==='#forge:rods/wooden')continue;
      if(part==='#forge:storage_blocks/'+metal)total+=9;
      else{
        assert(['#forge:plates/'+metal,'#forge:ingots/'+metal].includes(part),part);
        total++;
      }
    }
    assert.equal(total,expected,id);
    const floor=Math.ceil(total/2);
    assert(floor<=base);
    ceilings.push({id,metal,base,ingots:total,ifFullyRecycled:floor});
  }
  const example=[];
  for(const [id,bill] of costs.gearBills(src)){
    const floor=costs.guard(rules.get(id),buyers[bill.metal],bill);
    if(floor)example.push(cross(id,bill.metal,bill.inputGrains,floor.price));
  }
  assert.equal(example.length,6);
  assert(example.every(e=>e.safe));
  return {routes:rows.length,...settle(rows),steel,ceilings,example};
}
module.exports={audit,compareRoutes,settle,cross,scan,additional,sales,forms};
if(require.main===module)console.log(JSON.stringify(audit(),null,2));
