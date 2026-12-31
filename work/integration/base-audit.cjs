'use strict';
const assert=require('node:assert/strict');

const mc='minecraft:',ie='immersiveengineering:',cr='create:',bic='born_in_chaos_v1:';
const colours='red orange yellow green blue purple white light_gray gray black brown light_blue cyan lime magenta pink'.split(' ');
const counts={garden_pigments:19,window_press:35,colour_workshop:48,site_building:26,
  hemp_interiors:19,carved_glass:11,fixture_workshop:3};
function material(x){
  if(x.tag){assert.deepEqual(x,{tag:x.tag});return '#'+x.tag;}
  assert(x.item);
  assert.deepEqual(x,{item:x.item});
  return x.item;
}
function bill(r){
  if(r.type==='minecraft:crafting_shapeless')return r.ingredients.map(material);
  assert(['minecraft:crafting_shaped',ie+'turn_and_copy'].includes(r.type));
  return [...r.pattern.join('')].filter(c=>c!==' ').map(c=>{
    const cell=r.key[c];
    if(cell.type===ie+'fluid'){
      assert.deepEqual(cell,{type:ie+'fluid',tag:'minecraft:water',amount:1000});
      return 'water:1000';
    }
    return material(cell);
  });
}
const result=r=>({item:r.item,count:r.count??1});
const copies=(name,n)=>Array(n).fill(name);
function audit(built,read){
  const items=new Set(),seen=new Set();
  const native=(prefix,name)=>read(prefix.slice(0,-1),name);
  const craft=name=>native(ie,'crafting/'+name);
  const machine=name=>native(cr,name);
  const ornate=name=>native(bic,name+'_k');
  for(const [id,n] of Object.entries(counts)){
    const mod=built.modules.find(m=>m.id===id);
    if(!mod)continue;
    const needs=id==='garden_pigments'?['immersiveengineering']:
      id==='carved_glass'?['create','born_in_chaos_v1']:
      ['window_press','colour_workshop'].includes(id)?['create']:['create','immersiveengineering'];
    assert.deepEqual(mod.requires,needs);
    assert.deepEqual(mod.dependsOn,[]);
    assert(!mod.resources && !mod.items && !mod.guidePages);
    const conditions=needs.map(modid=>({type:'forge:mod_loaded',modid}));
    const checked=new Set();
    function check(name,type,cost,results){
      const key='base_'+name;
      assert(!seen.has(key),key);
      const r=built.recipes[key];
      assert(r && mod.recipes[key]===r,key);
      const file=built.files.get('kubejs/data/expedition/recipes/'+key+'.json');
      assert.deepEqual(file.modules,[id]);
      assert.deepEqual(JSON.parse(file.content),r,key);
      if(type==='crusher'){
        assert.deepEqual(r,{type:ie+'crusher',conditions,energy:800*results[0].count,
          input:{item:cost[0]},result:results[0],secondaries:[]},key);
      }else{
        assert.deepEqual(r,{type:cr+type,conditions,ingredients:r.ingredients,results},key);
        const paid=r.ingredients.map(x=>{
          if(!x.fluid)return material(x);
          assert.deepEqual(x,{fluid:mc+'water',amount:x.amount,nbt:{}});
          return 'water:'+x.amount;
        });
        if(type==='mixing' || type==='compacting')assert.deepEqual(paid.sort(),[...cost].sort(),key);
        else assert.deepEqual(paid,cost,key);
      }
      for(const item of [...cost,...results.map(x=>x.item)])if(item.startsWith(mc))items.add(item);
      seen.add(key);checked.add(key);
    }
    function original(name,recipe,type='compacting'){
      check(name,type,bill(recipe),[result(recipe.result)]);
    }
    function pane(block,panel,base){
      if(base){
        assert.deepEqual(bill(base),copies(block,6));
        assert.deepEqual(base.result,{item:panel,count:16});
      }
      check('pane_'+block.replace(':','_'),'compacting',copies(block,3),[{item:panel,count:8}]);
    }
    switch(id){
      case 'garden_pigments': {
        const crops='lily_of_the_valley orange_tulip allium blue_orchid dandelion sea_pickle pink_petals azure_bluet pitcher_plant cornflower cocoa_beans cactus beetroot poppy ink_sac rose_bush lilac peony sunflower';
        const pigments=new Set();
        for(const plant of crops.split(' ')){
          const r=machine('milling/'+plant);
          assert.equal(r.type,cr+'milling');
          assert.deepEqual(r.ingredients,[{item:mc+plant}]);
          const main=r.results[0];
          assert(!Object.hasOwn(main,'chance') && main.item.endsWith('_dye'));
          pigments.add(main.item.slice(mc.length,-4));
          check('crush_'+plant,'crusher',[mc+plant],[result(main)]);
        }
        assert.deepEqual(pigments,new Set(colours.filter(c=>c!=='gray' && c!=='purple')));
        // The remaining two JEI notes describe the vanilla two-dye blends.
        items.add(mc+'purple_dye');
        items.add(mc+'gray_dye');
        break;
      }
      case 'window_press': {
        for(const block of ['glass',...colours.map(c=>c+'_stained_glass')])pane(mc+block,mc+block+'_pane');
        const wood='spruce oak jungle birch bamboo dark_oak acacia crimson warped mangrove cherry';
        const frames=['framed_glass','tiled_glass','horizontal_framed_glass','vertical_framed_glass',
          ...(wood+' weathered_iron industrial_iron ornate_iron').split(' ').map(w=>w+'_window')];
        for(const f of frames)pane(cr+f,cr+f+'_pane',machine(f+'_pane'));
        break;
      }
      case 'colour_workshop':
        for(const c of colours){
          for(const kind of ['glass','glass_pane']){
            const tag=kind==='glass'?'#forge:glass/colorless':'#forge:glass_panes/colorless';
            check('tint_'+c+'_'+kind,'mixing',[...copies(tag,8),'#forge:dyes/'+c],
              [{item:mc+c+'_stained_'+kind,count:8}]);
          }
          check('set_'+c+'_concrete','filling',[mc+c+'_concrete_powder','water:125'],[{item:mc+c+'_concrete',count:1}]);
        }
        break;
      case 'site_building':
        for(const c of colours){
          const r=craft('sheetmetal_colored_'+c);
          assert.deepEqual(bill(r).sort(),[...copies('#forge:sheetmetals',8),'#forge:dyes/'+c].sort());
          check('coat_'+c,'mixing',[...copies(ie+'sheetmetal_iron',8),'#forge:dyes/'+c],[result(r.result)]);
        }
        original('cast_concrete',craft('concrete'),'mixing');
        original('clad_concrete',craft('concrete_leaded'),'deploying');
        original('form_hempcrete',craft('hempcrete'),'mixing');
        original('press_ladder',craft('metal_ladder_none'));
        original('press_iron_shell',craft('sheetmetal_iron'));
        original('shade_glass',craft('tinted_glass_lead_wire'),'mixing');
        for(const metal of ['alu','steel']){
          original('frame_'+metal,craft(metal+'_scaffolding_standard'));
          const r=craft('metal_ladder_'+metal);
          check('guard_'+metal,'deploying',bill(r).reverse(),[result(r.result)]);
        }
        break;
      case 'hemp_interiors':
        original('press_fabric',craft('hemp_fabric'));
        original('press_cushion',craft('cushion'));
        original('press_curtain',craft('strip_curtain'));
        for(const c of colours){
          const seat=machine('crafting/kinetics/'+c+'_seat');
          const cloth=machine('crafting/logistics/'+c+'_table_cloth');
          const cost=[...bill(seat),...bill(cloth)];
          assert.equal(cost.filter(x=>x===mc+c+'_wool').length,2);
          const base=cost.map(x=>x===mc+c+'_wool'?ie+'hemp_fabric':x);
          check('furnish_'+c,'mixing',[...base,'#forge:dyes/'+c],[result(seat.result),result(cloth.result)]);
        }
        break;
      case 'carved_glass': {
        for(const style of ['dark','green','orange','purple','scarlet']){
          const block=style+'_stained_glass';
          original('inlay_'+style,ornate(block),'mixing');
          pane(bic+block,bic+block+'_panel',ornate(block+'_panel'));
        }
        const lamp=ornate('argillite_lamp');
        check('mix_argillite_lamp','mixing',bill(lamp).map(x=>
          x===mc+'glass_pane'?'#forge:glass_panes/colorless':x),[result(lamp.result)]);
        break;
      }
      case 'fixture_workshop':
        original('press_balloon',craft('balloon'));
        check('mix_signal','mixing',[mc+'glowstone',...copies(mc+'redstone',4)],[{item:mc+'redstone_lamp',count:1}]);
        check('mix_sea_light','mixing',[...copies(mc+'prismarine_shard',4),...copies(mc+'prismarine_crystals',5)],
          [{item:mc+'sea_lantern',count:1}]);
        break;
    }
    assert.equal(checked.size,n,id);
    assert.deepEqual(new Set(Object.keys(mod.recipes)),checked);
  }
  return {items,seen};
}
module.exports={audit,bill,counts};
