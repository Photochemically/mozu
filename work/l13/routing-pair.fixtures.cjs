'use strict';
const {randomUUID}=require('node:crypto');
const ids=require('./routing-sources.json');
const farm='born_in_chaos_v1:farm',grave='born_in_chaos_v1:gravecarrionexe';
const pub='dungeons_arise:greenwood_pub',tower='apotheosis:tower_main',village='minecraft:village_plains';
function triplet(){
  const pair=randomUUID(),seedGroup=randomUUID(),id=randomUUID();
  function build(side,reload=false){
    const routed=side==='routed';
    function row(name){
      const seen=!reload&&[farm,grave,pub,tower].includes(name),deny=routed&&name!==farm;
      return {lastStartChunks:seen?[[-1,0]]:[],validStarts:+seen,suppressedStarts:+(seen&&deny),
        startStates:seen?[deny?'ABSENT':'PRESENT']:[]};
    }
    const sources=Object.fromEntries(ids.filter(x=>!x.startsWith('dungeons_arise:')&&!x.startsWith('born_in_chaos_v1:grave')&&x!==farm)
      .map(x=>[x,{...row(x),gate:x,target:x,preflight:true}]));
    const s={id,x:-8,z:5,door:'CHERRY',spaced:true,alternates:2,predictedTier:1,
      predictedMap:'dungeons_arise:merchant_campsite',job:'machinist',attempted:routed,
      pendingChunk:false,decision:!routed||reload?'UNOBSERVED':'SHIFTED'};
    if(routed)Object.assign(s,{matches:true,placedX:-5,placedY:75,placedZ:5,physical:'INTACT',phase:'NEW'});
    const comparison={schema:1,pair,side,seedGroup,session:randomUUID(),centerX:-1,centerZ:0,radius:8,maps:51,cityPreset:true,
      careerOffers:reload?0:12,careerFiltered:routed&&!reload?12:0,
      policy:{regionChunks:12,minAttempts:1,maxAttempts:2,minDistance:48,weights:[150,300,300,150,50,25,25]},
      chunks:[{x:-1,z:0,fresh:!reload,slots:[s],careerPieces:routed?0:1,starts:routed?[farm,village]:[farm,grave,pub,tower,village]}]};
    return {source:'current_server_memory',reportSchema:2,scope:'all_instances',ledgerLoadId:randomUUID(),
      runtimeAcceptancePassed:false,catalogEnabled:false,naturalEntrancesEnabled:false,towerRouting:{
        mode:routed?'REDIRECT_SITES':'OBSERVE_SITES',expired:false,probe:{chunkX:-1,chunkZ:0,loaded:true},
        comparison,sources,wda:reload?{}:{[pub]:{...row(pub),functionalExemption:!routed,fieldStarts:+routed}},
        fieldSites:reload?{}:{[farm]:{...row(farm),functionalExemption:true},[grave]:{...row(grave),functionalExemption:false}}}};
  }
  return [build('control'),build('routed'),build('routed',true)];
}
module.exports={triplet};
