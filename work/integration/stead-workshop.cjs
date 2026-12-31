'use strict';
const assert=require('node:assert/strict');
const {colours}=require('./base-workshop.cjs');
const mc='minecraft:',cr='create:',ie='immersiveengineering:',sg='silentgear:';
const families=new Set(['flax_cultivation','pasture_fittings','spinning_house','wool_furnishings',
  'hide_workshop','apiary_kitchen','homestead_joinery']);
const wool='#minecraft:wool',boards='#minecraft:planks',slab='#minecraft:wooden_slabs';
const part=id=>id.startsWith('#')?{tag:id.slice(1)}:{item:id};
const liquid=(name,amount)=>name[0]==='#'?{fluidTag:name.slice(1),amount}:{fluid:name,amount,nbt:{}};

// Only the build tool expands these bills. Each repeated charge becomes a separate ingredient.
function expand(mod){
  if(!families.has(mod.id))return;
  assert(!mod.recipes && !mod.items && !mod.resources,mod.id);
  const recipes=mod.recipes={};
  const conditions=mod.requires.map(modid=>({type:'forge:mod_loaded',modid}));
  function add(name,body){
    const id='stead_'+name;
    assert(!Object.hasOwn(recipes,id),id);
    recipes[id]={...body,conditions};
  }
  function run(name,kind,bill,result,fluids=[],heated=false){
    const ingredients=[];
    for(const [id,n] of Object.entries(bill)){
      assert(/^#?[a-z0-9_]+:[a-z0-9_/]+$/.test(id) && Number.isInteger(n) && n>0 && n<=9,id);
      for(let i=0;i<n;i++)ingredients.push(part(id));
    }
    assert(ingredients.length>0 && ingredients.length<=10 && Object.keys(bill).length<=9);
    assert(fluids.length<=2 && (!heated || kind==='mixing'));
    if(kind==='deploying')assert(ingredients.length===2 && !fluids.length);
    add(name,{type:cr+kind,ingredients:[...ingredients,...fluids],results:[result],...(heated?{heatRequirement:'heated'}:{})});
  }
  const mix=(name,bill,item,count=1)=>run(name,'mixing',bill,{item,count});
  const press=(name,bill,item,count=1)=>run(name,'compacting',bill,{item,count});
  const apply=(name,input,held,item)=>run(name,'deploying',{[input]:1,[held]:1},{item,count:1});
  switch(mod.id){
    case 'flax_cultivation':
      add('flax',{type:ie+'cloche',input:part(sg+'flax_seeds'),soil:part(mc+'dirt'),time:960,
        render:{type:'crop',block:sg+'flax_plant'},
        results:['flax_fiber','flax_seeds','flax_flowers'].map(id=>part(sg+id))});
      add('flax_oil',{type:ie+'squeezer',input:part(sg+'flax_seeds'),energy:6400,
        fluid:{fluid:ie+'plantoil',amount:40}});
      break;
    case 'pasture_fittings':{
      const wood='#forge:treated_wood',rod='#forge:rods/treated_wood';
      mix('yard_fence',{[wood]:4,[rod]:2},ie+'treated_fence',3);
      mix('yard_post',{[ie+'treated_fence']:2,[mc+'stone_bricks']:1},ie+'treated_post');
      run('yard_light','mixing',{[wool]:1,'#forge:rods/wooden':3},{item:mc+'torch',count:12},
        [liquid('#forge:creosote',1000)]);
      // A press could form plain squares or other parts from a subset of the bill.
      mix('earmuffs',{[wool]:2,'#forge:rods/iron':3},ie+'earmuffs');
      break;
    }
    case 'spinning_house':
      // The single-input hand recipe is not an automatic mixer job.
      add('comb_sinew',{type:cr+'milling',processingTime:100,ingredients:[part(sg+'dried_sinew')],
        results:[{item:sg+'sinew_fiber',count:3}]});
      press('loom',{'#forge:string':2,[boards]:2},mc+'loom');
      // Normal string already has recipes in the farm pack. Only the two alternative fibres here.
      for(const id of ['flax_string','sinew_fiber']){
        press('weave_'+id,{[sg+id]:4},mc+'white_wool');
        mix('lead_'+id,{[sg+id]:4,[mc+'slime_ball']:1},mc+'lead',2);
        apply('wick_'+id,mc+'honeycomb',sg+id,mc+'candle');
      }
      break;
    case 'wool_furnishings':
      for(const colour of colours){
        const block=mc+colour+'_wool';
        press('rug_'+colour,{[block]:2},mc+colour+'_carpet',3);
        mix('bed_'+colour,{[block]:3,[boards]:3},mc+colour+'_bed');
        mix('banner_'+colour,{[block]:6,[mc+'stick']:1},mc+colour+'_banner');
      }
      mix('painting',{[wool]:1,[mc+'stick']:8},mc+'painting');
      // Use the press to avoid automatic shapeless tablecloth production from wool and alloy.
      press('sail',{[wool]:1,'#forge:rods/wooden':2,[cr+'andesite_alloy']:1},cr+'white_sail',2);
      press('nozzle',{[wool]:1,[cr+'andesite_alloy']:4},cr+'nozzle');
      press('pulley',{[wool]:1,[cr+'andesite_casing']:1,'#forge:plates/iron':1},cr+'rope_pulley');
      for(const [metal,filter] of Object.entries({iron:'filter',brass:'attribute_filter',zinc:'package_filter'}))
        press(filter,{[wool]:1,['#forge:nuggets/'+metal]:2},cr+filter);
      break;
    case 'hide_workshop':
      // 1 leather = 4 rabbit hides = 9 scraps. Always round the scrap charge up.
      for(let hides=1;hides<=3;hides++)run('piece_'+hides,'mixing',
        {[mc+'rabbit_hide']:hides,[sg+'leather_scrap']:Math.ceil((4-hides)*9/4)},
        {item:mc+'leather',count:1},[liquid(mc+'water',250)]);
      mix('horse',{[mc+'leather']:7},mc+'leather_horse_armor');
      mix('ersatz',{'#forge:fabric_hemp':8,[mc+'honeycomb']:1},ie+'ersatz_leather',8);
      mix('frame',{'#forge:leather':1,[mc+'stick']:8},mc+'item_frame');
      mix('conveyor',{'#forge:leather':3,'#forge:ingots/iron':2,'#forge:dusts/redstone':1},ie+'conveyor_basic',8);
      break;
    case 'apiary_kitchen':
      run('rolls','mixing',{[cr+'wheat_flour']:2,[mc+'egg']:1},{item:cr+'sweet_roll',count:2},
        [liquid('#forge:milk',500),liquid('#forge:honey',250)],true);
      run('chocolate','mixing',{[mc+'cocoa_beans']:3},{fluid:cr+'chocolate',amount:750},
        [liquid('#forge:milk',750),liquid('#forge:honey',250)],true);
      for(const [tag,drink] of [['honey',mc+'honey_bottle'],['tea',cr+'builders_tea']])
        add('bottle_'+tag,{type:ie+'bottling_machine',fluid:{tag:'forge:'+tag,amount:250},
          input:part(mc+'glass_bottle'),results:[part(drink)]});
      for(const colour of colours)apply('candle_'+colour,mc+'candle','#forge:dyes/'+colour,mc+colour+'_candle');
      break;
    case 'homestead_joinery':{
      const wood='#forge:treated_wood',treatedSlab='#forge:treated_wood_slab';
      mix('crate',{[wood]:8},ie+'crate');
      mix('tank',{[wood]:5,[treatedSlab]:3},ie+'wooden_barrel');
      mix('bench',{[treatedSlab]:3,'#forge:rods/treated_wood':4,[mc+'crafting_table']:1},ie+'craftingtable');
      mix('bookcase',{[boards]:6,[mc+'book']:3},mc+'bookshelf');
      mix('shelf',{[boards]:6,[slab]:3},mc+'chiseled_bookshelf');
      // Charge raw barrel materials. Never feed a filled barrel or a used postbox back into the mixer.
      for(const colour of colours)mix('postbox_'+colour,
        {[boards]:6,[slab]:2,[cr+'andesite_alloy']:1,['#forge:dyes/'+colour]:1},cr+colour+'_postbox');
      break;
    }
  }
}
module.exports={expand,families};
