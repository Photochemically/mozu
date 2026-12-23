'use strict'
const test = require('node:test')
const assert = require('node:assert/strict')
const {check} = require('./tower-check.cjs')
const id = 'born_in_chaos_v1:dark_tower_forest'
const home = [-20,78], here = [-22,76]
function sample() {
  const row = {gate:'bic_dark_tower_v', target:'born_in_chaos_v1:dark_tower_plain', preflight:true,
    validStarts:1, suppressedStarts:1, lastStartChunks:[home], startStates:['ABSENT'], probeStart:false, probeReferences:0}
  const data = {mode:'REDIRECT', expired:false, probe:{chunkX:-22,chunkZ:76,loaded:true}, sources:{[id]:row}}
  const report = {source:'current_server_memory',reportSchema:2,runtimeAcceptancePassed:false,towerRouting:data}
  return {row,data,report,read:()=>check(report,id,home,here)}
}

test('森林塔实际拦截且不再引用，指向平原塔的同一验收门',()=>{
  const {read}=sample()
  assert.equal(read().status,'SUPPRESSED')
  assert.equal(read().gate,'bic_dark_tower_v')
})
test('新塔和火井从第二批正式目录开始分流，禁止发放工程对照门',()=>{
  for(const [key,gate] of [['apotheosis:tower_main','apo_main_iv'],['apotheosis:tower_sand','apo_sand_iv'],
    ['born_in_chaos_v1:firewell','bic_firewell_iv']]) {
    const {row,data,report}=sample()
    row.gate=gate; row.target=key
    data.sources={[key]:row}
    data.mode='CATALOG'
    assert.equal(check(report,key,home,here).status,'INCOMPLETE')
    data.mode='CATALOG_V2'
    assert.equal(check(report,key,home,here).status,'SUPPRESSED')
    assert.equal(check(report,key,home,here).gate,null)
    data.mode='CATALOG_V3'
    assert.equal(check(report,key,home,here).status,'SUPPRESSED')
    assert.equal(check(report,key,home,here).gate,null)
  }
})
test('第五批三个黑暗塔起点必须通过预检且没有写入或残留引用',()=>{
  for(const suffix of ['plain','forest','taiga']){
    const {row,data,report}=sample(),key='born_in_chaos_v1:dark_tower_'+suffix
    data.sources={[key]:row}; data.mode='CATALOG_V5'
    assert.equal(check(report,key,home,here).status,'SUPPRESSED')
    row.probeReferences=1
    assert.notEqual(check(report,key,home,here).status,'SUPPRESSED')
  }
})
test('第四批才放行瞭望塔的两个已预检起点，黑暗塔仍保留',()=>{
  for(const suffix of ['plains','forest']){
    const {row,data,report}=sample(),key='born_in_chaos_v1:observation_tower_'+suffix
    row.gate='bic_lookout_iv'; row.target='born_in_chaos_v1:observation_tower_plains'
    data.sources={[key]:row}; data.mode='CATALOG_V3'
    assert.equal(check(report,key,home,here).status,'INCOMPLETE')
    data.mode='CATALOG_V4'
    assert.equal(check(report,key,home,here).status,'SUPPRESSED')
  }
  const s=sample();s.data.mode='CATALOG_V4'
  assert.equal(s.read().status,'INCOMPLETE')
})
test('新来源只在对应试验范围内判定，别名必须指向同一商队',()=>{
  for(const [suffix,gate,target] of [
    ...['plains','savanna','taiga'].map(s=>['clown_caravan_'+s,'bic_caravan_i','clown_caravan_plains']),
    ['mound_of_hounds','bic_hounds_iii'],['infernal_pumpkin','bic_pumpkin_v'],['firewell','bic_firewell_iv']
  ]){
    const {row,data,report}=sample(),key='born_in_chaos_v1:'+suffix
    const read=()=>check(report,key,home,here).status
    row.gate=gate; row.target='born_in_chaos_v1:'+(target||suffix)
    data.sources={[key]:row}
    assert.equal(read(),'INCOMPLETE')
    data.mode='CATALOG'
    assert.equal(read(),target?'SUPPRESSED':'INCOMPLETE')
    data.mode='CATALOG_V2'
    assert.equal(read(),target||suffix==='firewell'?'SUPPRESSED':'INCOMPLETE')
    data.mode='CATALOG_V3'
    assert.equal(read(),suffix==='infernal_pumpkin'?'INCOMPLETE':'SUPPRESSED')
    if(suffix==='mound_of_hounds')assert.equal(check(report,key,home,here).gate,null)
    data.mode='CATALOG_V5'
    assert.equal(read(),suffix==='infernal_pumpkin'?'INCOMPLETE':'SUPPRESSED')
    data.mode='CATALOG_V11'
    assert.equal(read(),'SUPPRESSED')
    assert.equal(check(report,key,home,here).gate,null)
    data.expired=true
    assert.equal(read(),'INCOMPLETE')
    data.expired=false
    data.mode='REDIRECT_SITES'
    assert.equal(read(),'SUPPRESSED')
    data.mode='OBSERVE_SITES'
    assert.throws(read)
    row.suppressedStarts=0; row.startStates=['PRESENT']
    assert.equal(read(),'OBSERVED')
    row.target='born_in_chaos_v1:farm'
    assert.throws(read)
  }
})

test('新版 WDA 分流三种功能建筑，不能混用旧版记录',()=>{
  const {report,data,row}=sample()
  data.mode='REDIRECT_SITES'
  for(const name of ['greenwood_pub','merchant_campsite','monastery']){
    const key='dungeons_arise:'+name
    const read=()=>check(report,key,home,here)
    data.wda={[key]:{...row,functionalExemption:false,fieldStarts:1}}
    assert.equal(read().status,'SUPPRESSED')
    data.wda[key].suppressedStarts=0
    assert.equal(read().status,'INCOMPLETE')
    Object.assign(data.wda[key],{validStarts:2,lastStartChunks:[here,home]})
    assert.equal(read().status,'INCOMPLETE')
    data.wda[key].fieldStarts=3
    assert.throws(read)
  }
})

test('WDA 依实际起点和豁免核对，不能以试验模式推断已停生',()=>{
  const {report,data,row}=sample()
  data.mode='REDIRECT_SITES'
  for(const name of ['greenwood_pub','merchant_campsite','monastery']) {
    const key='dungeons_arise:'+name
    const read=()=>check(report,key,home,here)
    assert.equal(read().status,'INCOMPLETE')
    data.wda={[key]:{...row,functionalExemption:true,suppressedStarts:0,startStates:['PRESENT']}}
    assert.equal(read().status,'OBSERVED')
    data.wda[key].suppressedStarts=1
    assert.throws(read)
    data.wda[key].functionalExemption=false
    assert.throws(read)
  }
  const key='dungeons_arise:illager_fort'
  const read=()=>check(report,key,home,here)
  data.wda={[key]:{...row,functionalExemption:false}}
  assert.equal(read().status,'SUPPRESSED')
  data.wda[key].validStarts=2; data.wda[key].lastStartChunks=[here,home]
  assert.equal(read().status,'INCOMPLETE')
})

test('纯观察只核实起点存在',()=>{
  const {read,row,data}=sample()
  data.mode='OBSERVE'; row.suppressedStarts=0; row.startStates=['PRESENT']; row.probeReferences=1
  assert.equal(read().status,'OBSERVED')
  row.startStates=['ABSENT']
  assert.throws(read)
})
test('关闭、旧版、重新载入和预检失败不能充当停生证据',()=>{
  for (const edit of [
    ({data})=>{data.mode='OFF'}, ({data})=>{data.expired=true}, ({report})=>{delete report.towerRouting},
    ({row})=>{row.preflight=false;row.suppressedStarts=0}]) {
    const x=sample();edit(x);assert.equal(x.read().status,'INCOMPLETE')
  }
})
test('只认指定维度的两个区块，未加载、不在场、残留引用全部需复查',()=>{
  for(const edit of [
    ({data})=>{delete data.probe}, ({data})=>{data.probe.loaded=false}, ({data})=>{data.probe.chunkX=22},
    ({row})=>{row.lastStartChunks=[[20,78]]}, ({row})=>{row.startStates=['UNLOADED']},
    ({row})=>{row.probeReferences=2}, ({row})=>{row.probeStart=true},
    ({row})=>{row.validStarts=row.suppressedStarts=0;row.lastStartChunks=[];row.startStates=[]}]) {
    const x=sample();edit(x);assert.equal(x.read().status,'INCOMPLETE')
  }
})
test('拒绝矛盾结果、错误变体和功能性建筑',()=>{
  for(const edit of [
    ({row})=>{row.suppressedStarts=0}, ({row})=>{row.startStates=['PRESENT']},
    ({row})=>{row.target=id}, ({row})=>{row.startStates=[]}, ({row})=>{row.gate='bic_lookout_iv'}]) {
    const x=sample();edit(x);assert.throws(x.read)
  }
  assert.throws(()=>check(sample().report,'born_in_chaos_v1:farm',home,here))
})
