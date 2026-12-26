/* Pure analysis of one local day; usable by Node tests and the phone WebView. */
(function(){
 'use strict'
 const status=e=>({ '是':'confirmed','不是':'rejected','不确定':'uncertain' }[String(e.answer||'').split(' · ')[0]]||'pending')
 const increment=(map,key)=>map.set(key,(map.get(key)||0)+1)
 const rows=map=>Array.from(map,([label,count])=>({label,count})).sort((a,b)=>b.count-a.count||a.label.localeCompare(b.label,'zh'))
 function analyze(input){
  const events=Array.from(new Map((input.events||[]).map(e=>[e.id,e])).values()).sort((a,b)=>a.t-b.t)
  const emotions=(input.emotions||[]).slice().sort((a,b)=>a.t-b.t)
  const linked=new Map(emotions.filter(x=>x.eventId).map(x=>[x.eventId,x]))
  const habits=events.filter(e=>e.kind==='习惯'),counts={confirmed:0,rejected:0,uncertain:0,pending:0}
  const moods=new Map(),scenes=new Map(),cross=new Map(),hours=Array(24).fill(0)
  for(const event of habits){
   const state=status(event);counts[state]++
   if(state!=='confirmed')continue
   const emotion=linked.get(event.id),scene=emotion?.scene&&emotion.scene!=='未记录'?emotion.scene:event.scene?'模式：'+event.scene:'未记录'
   increment(scenes,scene);increment(moods,emotion?.mood||'未记录')
   const key=JSON.stringify([scene,emotion?.mood||'未记录']);increment(cross,key)
   hours[new Date(event.t).getHours()]++
  }
  const rests=events.filter(e=>e.kind==='休息')
  const restRefs=new Set(rests.filter(e=>e.source==='phone'&&e.ref).map(e=>e.ref))
  const distinctRests=rests.filter(e=>!(e.source==='watch'&&e.ref&&restRefs.has(e.ref)))
  const tagged=habits.filter(e=>status(e)==='confirmed'&&linked.has(e.id)).length
  const independent=emotions.filter(e=>!e.eventId).length
  const advice=[]
  if(counts.pending||counts.uncertain)advice.push('先回顾一条未确认或不确定的候选行为，帮助报告区分真实习惯和误报。')
  if(counts.confirmed){
   const top=rows(scenes).find(x=>x.label!=='未记录')
   if(top&&top.count>=2)advice.push('当日在'+top.label+'记录了'+top.count+'次确认行为。下次类似情况可以提前安排一次主动短休。')
   const unpleasant=habits.filter(e=>status(e)==='confirmed'&&['紧张','烦躁','疲惫'].includes(linked.get(e.id)?.mood)).length
   if(unpleasant>=2)advice.push('有'+unpleasant+'次确认行为同时记录到紧张、烦躁或疲惫。下次察觉这种感受时，可尝试已有的一分钟放松练习。')
  }
  if(independent===0)advice.push('明天可在没有出现目标行为时主动记录一次心情，逐渐积累对照信息。')
  if(!distinctRests.length&&events.some(e=>e.kind==='提醒'))advice.push('当日记录了提醒，尚未看到确认短休。方便时可以尝试一次一分钟练习。')
  if(!advice.length)advice.push('保持当前的记录习惯，在活动间歇按自己的节奏安排休息。')
  return {events,emotions,counts,tagged,independent,habits:habits.length,rests:distinctRests.length,
   reminders:events.filter(e=>e.kind==='提醒').length,scenes:rows(scenes),moods:rows(moods),
   cross:rows(cross).map(x=>{let [scene,mood]=JSON.parse(x.label);return {scene,mood,count:x.count}}),
   hours,advice:advice.slice(0,3)}
 }
 const api={analyze,status}
 if(typeof module!=='undefined'&&module.exports)module.exports=api
 else window.DailyInsights=api
})()
