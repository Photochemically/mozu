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
