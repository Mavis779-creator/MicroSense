const assert=require('node:assert/strict')
const {analyze}=require('../assets/public/assets/daily-insights.js')
const t=new Date(2026,11,23,9,10).getTime()
const event=(id,answer,extra={})=>({id,t,kind:'习惯',scene:'学习',answer,...extra})
let report=analyze({events:[
 event('a','是'),event('a','是'),event('b','不是 · 喝水'),event('c','不确定'),event('d',''),
 event('e','是'),event('f','是'),
 event('r','',{kind:'提醒'}),
 event('s','',{kind:'休息',source:'watch',ref:'r'}),
 event('v','',{kind:'休息',source:'phone',ref:'r'})
],emotions:[
 {id:'m',t,eventId:'a',scene:'学习',mood:'紧张'},
 {id:'n',t,eventId:'e',scene:'学习',mood:'烦躁'},
 {id:'o',t,eventId:'b',scene:'休闲',mood:'紧张'},
 {id:'p',t,eventId:'',scene:'日常',mood:'平静'}
]})
assert.equal(report.habits,6)
assert.deepEqual(report.counts,{confirmed:3,rejected:1,uncertain:1,pending:1})
assert.equal(report.tagged,2)
assert.equal(report.independent,1)
assert.equal(report.rests,1)
assert.equal(report.hours[9],3)
assert.equal(report.cross.reduce((n,x)=>n+x.count,0),3)
assert.ok(report.cross.some(x=>x.scene==='模式：学习'&&x.mood==='未记录'))
assert.ok(report.advice.some(x=>x.includes('2次确认行为同时')))
assert.equal(analyze({}).habits,0)
assert.equal(analyze({}).hours.reduce((n,x)=>n+x,0),0)
assert.ok(analyze({}).advice[0].includes('主动记录'))
console.log('daily-insights analysis tests passed')
