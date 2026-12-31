'use strict';
const assert=require('node:assert/strict');
const mc='minecraft:',cr='create:',ie='immersiveengineering:';
const counts={field_mill:3,farm_cycle:4,kitchen_oven:3,soup_pot:6,home_supplies:6,farm_orders:0};
const vanilla='wheat pumpkin carved_pumpkin pumpkin_seeds bone_meal dried_kelp composter beehive honeycomb torch jack_o_lantern egg pumpkin_pie cookie cocoa_beans cake sugar bowl beetroot carrot beetroot_soup red_mushroom brown_mushroom potato mushroom_stew rabbit rabbit_stew candle string paper slime_ball lead furnace smoker stick campfire feather copper_ingot brush wheat_seeds apple sweet_berries bread baked_potato sugar_cane';
const item=name=>name.includes(':')?name:mc+name;
const ingredient=name=>name.startsWith('#')?{tag:item(name.slice(1))}:{item:item(name)};
const water=amount=>({fluid:'minecraft:water',amount,nbt:{}});
const repeat=(id,n)=>Array(n).fill(id);
function audit(built,read){
  const items=new Set(vanilla.split(' ').map(item)),seen=new Set();
  const engineering=id=>read('immersiveengineering',id),create=id=>read('create',id);
  for(const [id,n] of Object.entries(counts)){
    const m=built.modules.find(x=>x.id===id);
    if(!m)continue;
    assert(!m.items && !m.guidePages);
    const sales=id==='farm_orders';
    const mods=sales?['immersiveengineering','create','dimdoors','expedition_exchange']:
      ['kitchen_oven','soup_pot'].includes(id)?['create']:['create','immersiveengineering'];
    assert.deepEqual(m.requires,mods);
    assert.deepEqual(m.dependsOn,sales?['career_orders']:[]);
    assert.equal(Object.keys(m.recipes||{}).length,n);
    assert.equal(!!m.resources,sales);
    const conditions=mods.map(modid=>({type:'forge:mod_loaded',modid}));
    const before=seen.size;
    function check(name,body){
      const key='farm_'+name;
      assert(!seen.has(key));
      const expected={...body,conditions};
      assert.deepEqual(m.recipes[key],expected,key);
      assert.deepEqual(built.recipes[key],expected,key);
      const f=built.files.get('kubejs/data/expedition/recipes/'+key+'.json');
      assert.deepEqual(f.modules,[id]);
      assert.deepEqual(JSON.parse(f.content),expected,key);
      seen.add(key);
    }
    function basin(name,type,raw,out,count=1,fluid,heat=false){
      assert(raw.length<=9 && raw.length>0);
      const ingredients=raw.map(ingredient);
      if(fluid)ingredients.push(fluid);
      check(name,{type:cr+type,ingredients,results:[{item:item(out),count}],...(heat?{heatRequirement:'heated'}:{})});
    }
    switch(id){
      case 'field_mill':{
        const mill=create('milling/wheat'),dough=create('mixing/dough_by_mixing');
        assert.deepEqual(mill.ingredients,[ingredient('wheat')]);
        assert.deepEqual(mill.results[0],ingredient(cr+'wheat_flour'));
        assert.deepEqual(dough.ingredients,[{tag:'forge:flour/wheat'},water(1000)]);
        assert.deepEqual(dough.results,[ingredient(cr+'dough')]);
        check('flour',{type:ie+'crusher',energy:1600,input:mill.ingredients[0],result:mill.results[0],secondaries:[]});
        check('dough',{type:ie+'bottling_machine',fluid:{amount:1000,tag:engineering('bottling/mud').fluid.tag},
          input:mill.results[0],results:dough.results});
        check('carve',{type:ie+'sawmill',energy:1600,input:ingredient('pumpkin'),result:ingredient('carved_pumpkin'),
          // Seeds and the irreversible shell change must happen in the same step, even if the blade is removed.
          stripped:ingredient('carved_pumpkin'),secondaries:[{output:{item:mc+'pumpkin_seeds',count:4},stripping:true}]});
        break;
      }
      case 'farm_cycle':{
        assert.deepEqual(engineering('cloche/hemp').results[1],{item:ie+'seed',count:2});
        for(const seed of ['hemp_seeds','wheat_seeds','pumpkin_seeds','melon_seeds','beetroot_seeds']){
          const oil=engineering('squeezer/'+seed);
          assert(oil.energy>0 && oil.fluid.amount>0 && oil.fluid.amount<250);
          assert.equal(oil.fluid.fluid,ie+'plantoil');
        }
        assert.deepEqual(engineering('crafting/fertilizer').result,{item:ie+'fertilizer',count:3});
        assert.equal(engineering('fertilizer/fertilizer').growthModifier,1.6);
        basin('fertilizer','mixing',[ie+'slag','bone_meal',...repeat('dried_kelp',4)],ie+'fertilizer',1,
          {fluidTag:'forge:plantoil',amount:250},true);
        basin('composter','compacting',repeat('#wooden_slabs',7),'composter');
        basin('hive','compacting',[...repeat('#planks',6),...repeat('honeycomb',3)],'beehive');
        basin('pumpkin_light','deploying',['carved_pumpkin','torch'],'jack_o_lantern');
        break;
      }
      case 'kitchen_oven':{
        const honey=create('emptying/honey_bottle').results.find(s=>s.fluid===cr+'honey');
        assert.equal(honey.amount,250);
        assert.equal(create('crafting/curiosities/cake').key.M.item,mc+'milk_bucket');
        basin('honey_pies','mixing',[...repeat('pumpkin',3),...repeat('egg',3)],'pumpkin_pie',3,{fluidTag:'forge:honey',amount:honey.amount},true);
        basin('cookie','mixing',[cr+'dough',cr+'dough','cocoa_beans'],'cookie',8,null,true);
        basin('cake','mixing',[cr+'dough','sugar','sugar','egg'],'cake',1,{fluidTag:'forge:milk',amount:1000},true);
        break;
      }
      case 'soup_pot':{
        basin('bowls','mixing',repeat('#planks',3),'bowl',4,water(250));
        basin('beet','mixing',[...repeat('beetroot',4),'carrot','carrot','bowl'],'beetroot_soup',1,water(250),true);
        for(const colour of ['brown','red']){
          const cap=colour+'_mushroom';
          basin('stew_'+colour,'mixing',[cap,cap,'potato','bowl'],'mushroom_stew',1,water(250),true);
          basin('rabbit_'+colour,'mixing',[cap,'potato','carrot','rabbit','bowl'],'rabbit_stew',1,water(250),true);
        }
        break;
      }
      case 'home_supplies':{
        const paper=engineering('crafting/paper_from_sawdust');
        assert.deepEqual(paper.result,{item:mc+'paper',count:2});
        assert.deepEqual(paper.ingredients.slice(0,4),repeat({tag:'forge:dusts/wood'},4));
        assert.equal(paper.ingredients[4].amount,1000);
        assert.deepEqual(engineering('crafting/string').ingredients,repeat({tag:'forge:fiber_hemp'},3));
        basin('paper','compacting',repeat('#forge:dusts/wood',4),'paper',2,water(1000));
        basin('candle','deploying',['honeycomb','string'],'candle');
        basin('lead','mixing',[...repeat('string',4),'slime_ball'],'lead',2);
        basin('smoker','mixing',[...repeat('#logs',4),'furnace'],'smoker');
        basin('campfire','mixing',[...repeat('#logs',3),...repeat('stick',3),'#coals'],'campfire');
        basin('brush','compacting',['feather','copper_ingot','stick'],'brush');
        break;
      }
      case 'farm_orders':{
        const path='kubejs/data/expedition/expedition_exchange/farm.json';
        assert.deepEqual(Object.keys(m.resources),[path]);
        const f=built.files.get(path);
        assert.deepEqual(f.modules,[id]);
        const data=JSON.parse(f.content);
        assert.deepEqual(data,m.resources[path]);
        const spec=(id,count)=>({item:item(id),count});
        const order=(job,name,amount,out)=>({job,level:2,input:spec(name,amount),result:spec(out,2),emeralds:1,uses:2,xp:4});
        const basket=(job,side,food,amount)=>({job,level:2,support:spec(side,2),goods:spec(food,amount),emeralds:1,uses:2,xp:4});
        assert.deepEqual(data,{schema:1,orders:[
          order('engineer','wheat_seeds',12,ie+'fertilizer'),order('machinist','apple',4,cr+'honeyed_apple'),
          order('outfitter','sweet_berries',8,cr+'chocolate_glazed_berries')
        ],demand:[basket('engineer','bread','baked_potato',16),basket('machinist','pumpkin_pie','dried_kelp',24),
          basket('outfitter','honeycomb','cookie',32)]});
        break;
      }
    }
    assert.equal(seen.size-before,n,id);
  }
  assert.deepEqual(new Set(Object.keys(built.recipes).filter(k=>k.startsWith('farm_'))),seen);
  const path='kubejs/data/expedition/expedition_exchange/farm.json';
  assert.equal(built.files.has(path),built.modules.some(x=>x.id==='farm_orders'));
  return {items,seen};
}
module.exports={audit,counts};
