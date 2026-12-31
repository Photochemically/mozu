'use strict';

// Expand small bills at build time. Every output is an ordinary data recipe.
// Repeated items are separate basin inputs. A count on an ingredient would only charge one.
const assert=require('node:assert/strict');
const mc='minecraft:',ie='immersiveengineering:',create='create:',bic='born_in_chaos_v1:';
const colours='white orange magenta light_blue yellow lime pink gray light_gray cyan purple blue brown green red black'.split(' ');
const families=new Set(['garden_pigments','window_press','colour_workshop','site_building',
  'hemp_interiors','carved_glass','fixture_workshop']);

function ingredient(id){
  assert(/^#?[a-z0-9_]+:[a-z0-9_/]+$/.test(id),id);
  return id.startsWith('#')?{tag:id.slice(1)}:{item:id};
}
function stack(item,count=1){
  assert(!item.startsWith('#') && count>=1 && count<=64 && Number.isInteger(count));
  return {item,count};
}
const water=amount=>({fluid:'minecraft:water',amount,nbt:{}});
function expand(mod){
  if(!families.has(mod.id))return;
  assert(!mod.recipes && !mod.items && !mod.resources);
  const recipes=mod.recipes={};
  const conditions=mod.requires.map(modid=>({type:'forge:mod_loaded',modid}));
  function add(name,body){
    const key='base_'+name;
    assert(!Object.hasOwn(recipes,key),key);
    recipes[key]={...body,conditions};
  }
  function process(name,kind,bill,results,mb=0){
    const ingredients=[];
    for(const [key,n] of Object.entries(bill)){
      assert(Number.isInteger(n) && n>=1 && n<=9,key);
      for(let i=0;i<n;i++)ingredients.push(ingredient(key));
    }
    assert(ingredients.length>=1 && ingredients.length<=9);
    if(mb)ingredients.push(water(mb));
    add(name,{type:create+kind,ingredients,results});
  }
  function panes(input,output){
    process('pane_'+input.replace(':','_'),'compacting',{[input]:3},[stack(output,8)]);
  }
  // Ordered operations list the belt item first and the held item second.
  function apply(name,input,held,output,count=1){
    add(name,{type:create+'deploying',ingredients:[ingredient(input),ingredient(held)],results:[stack(output,count)]});
  }
  switch(mod.id){
    case 'garden_pigments':
      for(const [plant,[colour,n]] of Object.entries(mod.pigments)){
        assert(colours.includes(colour));
        add('crush_'+plant,{type:ie+'crusher',energy:800*n,input:ingredient(mc+plant),
          result:stack(mc+colour+'_dye',n),secondaries:[]});
      }
      break;
    case 'window_press':
      panes(mc+'glass',mc+'glass_pane');
      for(const colour of colours)panes(mc+colour+'_stained_glass',mc+colour+'_stained_glass_pane');
      for(const block of mod.frames)panes(create+block,create+block+'_pane');
      break;
    case 'colour_workshop':
      for(const colour of colours){
        const dye='#forge:dyes/'+colour;
        for(const suffix of ['glass','glass_pane']){
          const tag=suffix==='glass'?'#forge:glass/colorless':'#forge:glass_panes/colorless';
          process('tint_'+colour+'_'+suffix,'mixing',{[tag]:8,[dye]:1},[stack(mc+colour+'_stained_'+suffix,8)]);
        }
        process('set_'+colour+'_concrete','filling',{[mc+colour+'_concrete_powder']:1},
          [stack(mc+colour+'_concrete')],125);
      }
      break;
    case 'site_building':
      // Deliberately narrow the native sheetmetals tag to unpainted iron.
      for(const colour of colours)process('coat_'+colour,'mixing',
        {[ie+'sheetmetal_iron']:8,['#forge:dyes/'+colour]:1},[stack(ie+'sheetmetal_colored_'+colour,8)]);
      process('cast_concrete','mixing',{'#forge:sand':4,'#forge:gravel':2,'#forge:clay':2},[stack(ie+'concrete',8)],1000);
      apply('clad_concrete',ie+'concrete','#forge:plates/lead',ie+'concrete_leaded');
      for(const metal of ['steel','aluminum']){
        const name=metal==='steel'?'steel':'alu';
        process('frame_'+name,'compacting',{['#forge:ingots/'+metal]:3,['#forge:rods/'+metal]:3},
          [stack(ie+name+'_scaffolding_standard',6)]);
        apply('guard_'+name,ie+'metal_ladder_none','#'+ie+'scaffoldings/'+metal,ie+'metal_ladder_'+name,3);
      }
      break;
    case 'hemp_interiors':
      // Two pieces of cloth serve the two wool positions. Keep the slab and alloy.
      for(const colour of colours)process('furnish_'+colour,'mixing',
        {[ie+'hemp_fabric']:2,['#forge:dyes/'+colour]:1,'#minecraft:wooden_slabs':1,'create:andesite_alloy':1},
        [stack(create+colour+'_seat'),stack(create+colour+'_table_cloth',2)]);
      break;
    case 'carved_glass':
      for(const [design,[face,border]] of Object.entries(mod.windows)){
        const block=bic+design+'_stained_glass';
        // Use the mixer, not the pane press. Three of the five face blocks alone would fit a pane bill.
        process('inlay_'+design,'mixing',{[mc+face]:5,[mc+border]:2,[bic+'fired_black_argillite']:2},[stack(block,9)]);
        panes(block,block+'_panel');
      }
      break;
  }
  for(const [name,{process:kind,bill,output,count}] of Object.entries(mod.batches||{})){
    assert(['compacting','mixing'].includes(kind));
    process(name,kind,bill,[stack(output,count)]);
  }
}
module.exports={expand,families,colours};
