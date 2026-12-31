'use strict';
const assert=require('node:assert/strict');
const {bill}=require('./base-audit.cjs');
const colours='white orange magenta light_blue yellow lime pink gray light_gray cyan purple blue brown green red black'.split(' ');
const counts={flax_cultivation:2,pasture_fittings:4,spinning_house:8,wool_furnishings:55,
  hide_workshop:7,apiary_kitchen:20,homestead_joinery:21};
const mc='minecraft:',sg='silentgear:',ie='immersiveengineering:',cr='create:';
const dependencies={
  flax_cultivation:['immersiveengineering','silentgear'],pasture_fittings:['create','immersiveengineering'],
  spinning_house:['create','silentgear'],wool_furnishings:['create'],
  hide_workshop:['create','immersiveengineering','silentgear'],apiary_kitchen:['create','immersiveengineering'],
  homestead_joinery:['create','immersiveengineering']
};
const repeat=(id,n)=>Array(n).fill(id);
const item=id=>({item:id});
const decode=id=>id.startsWith('#')?{tag:id.slice(1)}:item(id);
function audit(built,read){
  const seen=new Set(),items=new Set(['shears','honey_bottle','bookshelf','rabbit_hide','loom','painting','item_frame',
    'leather','white_bed','white_wool','white_candle','white_carpet','chiseled_bookshelf'].map(id=>mc+id));
  const engineering=id=>read('immersiveengineering',id),create=id=>read('create',id);
  const wool='#minecraft:wool',plank='#minecraft:planks',slab='#minecraft:wooden_slabs';
  const conditions=mods=>mods.map(modid=>({type:'forge:mod_loaded',modid}));
  for(const [owner,n] of Object.entries(counts)){
    const m=built.modules.find(x=>x.id===owner);
    if(!m)continue;
    const before=seen.size;
    assert.deepEqual(m.requires,dependencies[owner]);
    assert.deepEqual(m.dependsOn,[]);
    assert(!m.items && !m.resources && !m.guidePages && !m.materials);
    assert.equal(Object.keys(m.recipes).length,n);
    function check(name,body){
      const key='stead_'+name;
      const row={...body,conditions:conditions(dependencies[owner])};
      assert(!seen.has(key));
      assert.deepEqual(m.recipes[key],row,key);
      assert.deepEqual(built.recipes[key],row,key);
      const f=built.files.get('kubejs/data/expedition/recipes/'+key+'.json');
      assert.deepEqual(f.modules,[owner]);
      assert.deepEqual(JSON.parse(f.content),row,key);
      for(const slot of [row.input,row.soil,...(row.ingredients||[]),...(row.results||[])])if(slot?.item)items.add(slot.item);
      seen.add(key);
    }
    function machine(name,kind,raw,result,liquids=[],heated=false){
      assert(raw.length>0 && raw.length<=10 && new Set(raw).size<=9);
      const ingredients=raw.map(decode);
      if(kind!=='deploying'){
        // Compare against the original grid as a multiset, preserving every repeated ingredient.
        const actual=m.recipes['stead_'+name].ingredients.slice(0,raw.length);
        const sorted=xs=>xs.map(x=>JSON.stringify(x)).sort();
        assert.deepEqual(sorted(actual),sorted(ingredients),name);
        ingredients.splice(0,ingredients.length,...actual);
      }
      const out=result.item?{item:result.item,count:result.count??1}:result;
      check(name,{type:cr+kind,ingredients:[...ingredients,...liquids],results:[out],...(heated?{heatRequirement:'heated'}:{})});
    }
    function grid(name,recipe,kind='mixing',expand=k=>[k]){
      assert.equal(recipe.type,mc+'crafting_shaped');
      machine(name,kind,bill(recipe).flatMap(expand),recipe.result);
    }
    switch(owner){
      case 'flax_cultivation':{
        const wheat=engineering('cloche/wheat');
        assert.equal(wheat.time,640);
        assert.equal(wheat.render.type,'crop');
        assert.deepEqual(wheat.soil,item(mc+'dirt'));
        check('flax',{type:wheat.type,time:wheat.time*1.5,soil:wheat.soil,input:item(sg+'flax_seeds'),
          render:{type:wheat.render.type,block:sg+'flax_plant'},
          results:[item(sg+'flax_fiber'),item(sg+'flax_seeds'),item(sg+'flax_flowers')]});
        const oil=engineering('squeezer/pumpkin_seeds');
        assert.deepEqual(oil.fluid,{fluid:ie+'plantoil',amount:40});
        check('flax_oil',{...oil,input:item(sg+'flax_seeds')});
        break;
      }
      case 'pasture_fittings':{
        for(const [name,id] of [['yard_fence','treated_fence'],['yard_post','treated_post'],['earmuffs','earmuffs']])
          grid(name,engineering('crafting/'+id));
        const torch=engineering('crafting/torch');
        assert.equal(torch.type,ie+'shaped_fluid');
        assert.deepEqual(torch.pattern,['wc ','sss']);
        assert.deepEqual(torch.key,{c:{type:ie+'fluid',amount:1000,tag:'forge:creosote'},s:{tag:'forge:rods/wooden'},w:{tag:'minecraft:wool'}});
        machine('yard_light','mixing',[wool,...repeat('#forge:rods/wooden',3)],torch.result,
          [{fluidTag:torch.key.c.tag,amount:torch.key.c.amount}]);
        break;
      }
      case 'spinning_house':{
        const strand=read('silentgear','sinew_fiber');
        assert.deepEqual(bill(strand),[sg+'dried_sinew']);
        assert.deepEqual(strand.result,{item:sg+'sinew_fiber',count:3});
        check('comb_sinew',{type:cr+'milling',processingTime:create('milling/wool').processingTime,
          ingredients:strand.ingredients,results:[strand.result]});
        machine('loom','compacting',['#forge:string','#forge:string',plank,plank],item(mc+'loom'));
        const crushed=engineering('crusher/wool');
        assert.deepEqual(crushed.result,{item:mc+'string',count:4});
        assert.deepEqual(crushed.secondaries,[]);
        for(const fibre of ['flax_string','sinew_fiber']){
          assert.equal(read('silentgear',fibre).result.item,sg+fibre);
          const strands=repeat(sg+fibre,4);
          machine('weave_'+fibre,'compacting',strands,item(mc+'white_wool'));
          machine('lead_'+fibre,'mixing',[...strands,mc+'slime_ball'],{item:mc+'lead',count:2});
          machine('wick_'+fibre,'deploying',[mc+'honeycomb',sg+fibre],item(mc+'candle'));
        }
        break;
      }
      case 'wool_furnishings':{
        for(const dye of colours){
          const block=mc+dye+'_wool';
          machine('bed_'+dye,'mixing',[...repeat(block,3),...repeat(plank,3)],item(mc+dye+'_bed'));
          machine('banner_'+dye,'mixing',[...repeat(block,6),mc+'stick'],item(mc+dye+'_banner'));
          machine('rug_'+dye,'compacting',[block,block],{item:mc+dye+'_carpet',count:3});
        }
        machine('painting','mixing',[wool,...repeat(mc+'stick',8)],item(mc+'painting'));
        for(const [name,id] of Object.entries({sail:'white_sail',nozzle:'nozzle',pulley:'rope_pulley',
          filter:'filter',attribute_filter:'attribute_filter',package_filter:'package_filter'}))
          grid(name,create('crafting/kinetics/'+id),'compacting');
        break;
      }
      case 'hide_workshop':{
        const scraps=read('silentgear','leather_scrap');
        assert.deepEqual(scraps.ingredients,[item(mc+'leather')]);
        assert.deepEqual(scraps.result,{item:sg+'leather_scrap',count:9});
        const restore=read('silentgear','leather_from_scraps');
        assert.deepEqual(bill(restore),repeat(scraps.result.item,9));
        assert.deepEqual(restore.result,item(mc+'leather'));
        for(const [h,s] of [[1,7],[2,5],[3,3]]){
          assert(h*9+s*4>=36 && h*9+(s-1)*4<36);
          machine('piece_'+h,'mixing',[...repeat(mc+'rabbit_hide',h),...repeat(scraps.result.item,s)],
            restore.result,[{fluid:mc+'water',amount:250,nbt:{}}]);
        }
        const salvage=read('silentgear','salvaging/leather_horse_armor');
        assert.deepEqual(salvage.results,[{item:mc+'leather',count:7}]);
        machine('horse','mixing',repeat(mc+'leather',7),salvage.ingredient);
        grid('ersatz',engineering('crafting/ersatz_leather'));
        grid('conveyor',engineering('crafting/conveyor_basic'));
        machine('frame','mixing',['#forge:leather',...repeat(mc+'stick',8)],item(mc+'item_frame'));
        break;
      }
      case 'apiary_kitchen':{
        const milk=amount=>({fluidTag:'forge:milk',amount}),honey={fluidTag:'forge:honey',amount:250};
        const roll=create('filling/sweet_roll'),choc=create('mixing/chocolate');
        assert.deepEqual(roll.ingredients,[item(mc+'bread'),milk(250)]);
        assert.deepEqual(choc.ingredients,[item(mc+'sugar'),item(mc+'cocoa_beans'),milk(250)]);
        assert.deepEqual(choc.results,[{fluid:cr+'chocolate',amount:250}]);
        machine('rolls','mixing',[cr+'wheat_flour',cr+'wheat_flour',mc+'egg'],
          {item:roll.results[0].item,count:2},[milk(500),honey],true);
        machine('chocolate','mixing',repeat(mc+'cocoa_beans',3),{fluid:cr+'chocolate',amount:750},[milk(750),honey],true);
        for(const [tag,id] of [['honey','honey_bottle'],['tea','builders_tea']]){
          const bottle=create('filling/'+id),empty=create('emptying/'+id);
          assert.deepEqual(empty.results,[item(mc+'glass_bottle'),{fluid:cr+tag,amount:250}]);
          assert.deepEqual(empty.ingredients,bottle.results);
          check('bottle_'+tag,{type:ie+'bottling_machine',input:empty.results[0],fluid:{amount:250,tag:'forge:'+tag},results:bottle.results});
        }
        for(const dye of colours)machine('candle_'+dye,'deploying',[mc+'candle','#forge:dyes/'+dye],item(mc+dye+'_candle'));
        break;
      }
      case 'homestead_joinery':{
        for(const [name,id] of [['crate','crate'],['tank','wooden_barrel'],['bench','craftingtable']])
          grid(name,engineering('crafting/'+id));
        machine('bookcase','mixing',[...repeat(plank,6),...repeat(mc+'book',3)],item(mc+'bookshelf'));
        machine('shelf','mixing',[...repeat(plank,6),...repeat(slab,3)],item(mc+'chiseled_bookshelf'));
        for(const dye of colours)grid('postbox_'+dye,create('crafting/logistics/'+dye+'_postbox'),'mixing',
          k=>k===mc+'barrel'?[...repeat(plank,6),...repeat(slab,2)]:[k]);
        break;
      }
    }
    assert.equal(seen.size-before,n,owner);
  }
  assert.deepEqual([...seen].sort(),Object.keys(built.recipes).filter(k=>k.startsWith('stead_')).sort());
  return {items,seen};
}
module.exports={audit,counts};
