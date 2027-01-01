'use strict';
// Count physical slots explicitly. Do not accept arbitrary written or enchanted books as binding stock.
const mc='minecraft:',ie='immersiveengineering:',sg='silentgear:';
const bills={
  hemp:[ie+'hemp_fiber',4],flax:[sg+'flax_fiber',4]
};
function expand(mod){
  const conditions=mod.requires.map(modid=>({type:'forge:mod_loaded',modid}));
  const recipes=mod.recipes={};
  function run(name,bill,item,count,water=0,type='compacting'){
    const ingredients=[];
    for(const [id,n] of Object.entries(bill))for(let i=0;i<n;i++)
      ingredients.push(id.startsWith('#')?{tag:id.slice(1)}:{item:id});
    if(water)ingredients.push({fluid:mc+'water',amount:water,nbt:{}});
    recipes['library_'+name]={type:'create:'+type,ingredients,results:[{item,count}],conditions};
  }
  for(const [name,[id,units]] of Object.entries(bills))run(name,{[id]:units},mc+'paper',2,1000);
  for(const [name,cover] of [['cardboard','create:cardboard'],['cloth',ie+'hemp_fabric']])
    run(name,{[mc+'paper']:3,[cover]:1},mc+'book',1);
  run('blueprint',{[mc+'paper']:4,[mc+'blue_dye']:1},sg+'blueprint_paper',4);
  run('lectern',{'#minecraft:wooden_slabs':4,[mc+'bookshelf']:1},mc+'lectern',1);
  run('maps',{'#minecraft:planks':4,[mc+'paper']:2},mc+'cartography_table',1,0,'mixing');
}
module.exports={expand};
