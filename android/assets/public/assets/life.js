if(localStorage.getItem('microsense.mode')==='demo'||localStorage.getItem('legacy'))import('/assets/index-CpJnThup.js')
else (()=>{
const root=document.querySelector('#app').attachShadow({mode:'open'})
root.innerHTML='<link rel="stylesheet" href="/assets/life.css"><main></main><nav></nav><output></output>'
const $=s=>root.querySelector(s),main=$('main'),call=window.deviceCall
const pages=['今天','记录','改善','我的'],scenes=['日常','学习','会议','休闲','勿扰'],actions=['静默记录','手表轻震一次','手表轻震两次','手表短休卡','手机卡片','手机训练'],goals=['未设置','腕部活动','习惯觉察','两者都开启'],courses=['短休','呼吸练习','转移注意','替代动作']
const icons=['M3 11L12 3L21 11V21H15V14H9V21H3Z','M12 3A9 9 0 1 0 21 12A9 9 0 0 0 12 3M12 7V12L16 14','M4 20L15 9M6 18Q1 5 21 3Q21 22 6 18','M12 3A4 4 0 1 0 12 11A4 4 0 1 0 12 3M4 21Q4 14 12 14Q20 14 20 21']
const esc=x=>String(x??'').replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;')
const pad=n=>String(n).padStart(2,'0'),date=t=>{let d=new Date(t);return d.getFullYear()+'-'+pad(d.getMonth()+1)+'-'+pad(d.getDate())},clock=t=>new Date(t).toTimeString().slice(0,5),hm=n=>pad(Math.floor(n/60))+':'+pad(n%60)
const duration=s=>!s?'—':s<60?s+' 秒':Math.floor(s/60)+' 分',btn=(a,t,k='')=>`<button data-a="${esc(a)}" class="${k}">${(k.includes('primary')||k.includes('soft'))&&shapes[a.split(':')[0]]?glyph(a.split(':')[0]):''}${t}</button>`,pair=(a,b)=>'<div class="pair">'+a+b+'</div>',card=s=>'<section>'+s+'</section>',h=s=>'<h3>'+s+'</h3>',p=s=>'<p>'+s+'</p>',row=(a,b)=>'<div class="row"><strong>'+a+'</strong><small>'+b+'</small></div>',group=items=>'<section class="group">'+items.map(([a,b,c])=>btn(a,(shapes[a]?'<i>'+glyph(a)+'</i>':'')+'<span>'+b+'</span><small>'+esc(c)+'</small>'+glyph('more'))).join('')+'</section>',seg=(names,a,i)=>`<div class="segments" data-picker="${a}" data-index="${i}">`+names.map((x,k)=>btn(a+':'+k,x,k===i?'on':'')).join('')+'</div>',opts=(names,i)=>names.map((x,j)=>`<option value="${j}" ${j===i?'selected':''}>${x}</option>`).join('')
let tab=0,sub='',expand=false,view=0,span=0,metric=0,day=date(Date.now()),filter=0,open='',editing=0,archive=0,returnReport=false
let w,s,c,g,d,m,f,today,events=[],notice,loaded=0,seq=0,bar='',busy=false
function toast(t){$('output').textContent=t;clearTimeout(notice);notice=setTimeout(()=>$('output').textContent='',2700)}
const treeCache=new Map()
function tree(n,seed=f.trees.length,mini=false){
 const key=[n,seed%5,mini].join('-')
 if(treeCache.has(key))return treeCache.get(key)
 let state=785+seed%5*12347
 const rand=()=>((state=Math.imul(state,1664525)+1013904223>>>0)/4294967296)
 const ink=['#214d43','#295e53','#387665','#52916e','#81ad77','#b6d88f','#e0eeb5']
 let wood='',leaves='',grass='',back=''
 const path=(d,c)=>'<path d="'+d+'" fill="'+c+'"/>'
 function leaf(x,y,r,angle,color,vein=false){
  return '<g transform="translate('+x+' '+y+') rotate('+angle+') scale('+r+')">'+path('M0 0Q-6 -8 0 -16Q7 -5 0 0',color)+(vein?path('M0 0Q-1 -6 0 -14Q1 -4 0 0','#f8ffd599'):'')+'</g>'
 }
 for(let j=0;j<45;j++){
  let x=33+rand()*128,y=149+rand()*4
  grass+=leaf(x.toFixed(1),y.toFixed(1),(.16+rand()*.42).toFixed(2),Math.round(rand()*110-55),ink[2+j%4])
  if(j%6===0)grass+='<circle cx="'+x+'" cy="'+(y-6)+'" r="1.3" fill="#fff9d0"/>'
 }
 if(n===0){
  wood=path('M94 149 Q101 122 91 100 Q105 119 98 149Z',ink[1])
  leaves=leaf(97,124,2.55,-59,ink[2],true)+leaf(97,123,2.7,46,ink[4],true)+leaf(94,110,1.55,-17,ink[5],true)+leaf(96,134,1.3,68,ink[3],true)
 }else{
  let size=n===4?.58:n===9?.76:n===15?.92:1
  wood=path('M76 149 Q94 145 92 113 C91 97 79 80 96 45 Q88 76 99 97 Q103 78 112 66 Q102 96 102 116 Q99 144 119 149 Q100 147 97 150Z','#4a4937')+path('M98 146 Q97 134 99 122 L98 96 Q102 116 101 132 L106 147Z','#ad9665')
  for(let i=0;i<12;i++){
   let side=i%2?1:-1,l=26+rand()*28,h=95-i*5.4,x=Math.round(96+side*l*(1-i*.035)),y=Math.round(h-13-rand()*10)
   if(i>=10)x=94+i%2*15
   wood+='<path d="M96 '+(h+22)+' Q'+Math.round(96+side*8)+' '+(h+3)+' '+x+' '+y+'" fill="none" stroke="#554e38" stroke-width="'+(4-i*.2)+'" stroke-linecap="round"/>'
   let radius=15+rand()*10
   back+=path('M'+(x-radius)+' '+y+' q-5 -13 11 -16 q13 -12 24 0 q14 1 10 17 q-3 10 -22 11 q-20 4 -23 -12',ink[1+i%2])
   for(let j=0;j<(mini?10:33);j++){
    let angle=j*2.4,dist=radius*Math.sqrt(rand()),a=Math.round(x+Math.cos(angle)*dist),b=Math.round(y+Math.sin(angle)*dist*.7)
    let tone=Math.min(6,Math.max(0,Math.floor(2+(y-b)*.17+rand()*2+(i>7?.8:0))))
    leaves+=leaf(a,b,(.24+rand()*(mini?.78:.52)).toFixed(2),Math.round(rand()*182-91),ink[tone],!mini&&j%5===0)
   }
  }
  wood='<g transform="translate(96 149) scale('+size+') translate(-96 -149)">'+back+wood+leaves+'</g>';leaves=''
 }
 let svg='<svg class="tree" viewBox="0 0 192 168" aria-hidden="true"><ellipse cx="96" cy="156" rx="86" ry="4" fill="#174c4444"/>'+path('M9 153 Q33 143 68 145 Q99 138 129 144 Q158 143 183 153 Q96 161 9 153','#39695a')+path('M21 151 Q58 137 101 144 Q150 141 176 151 Q98 146 21 151','#93b283')+wood+leaves+grass+path('M32 160H121L66 162M94 165H154L117 166','#f3ffefcf')+'</svg>'
 treeCache.set(key,svg);return svg
}
function forestStrip(){
 let n=f.trees.length
 return '<div class="forestStrip">'+(n?f.trees.slice(-4).map((x,i,a)=>btn('archive:'+(n-a.length+i),tree(20,n-a.length+i,true)+'<small>'+x.end.slice(5)+'</small>')).join(''):['萌芽','幼苗','抽枝','繁茂','成树'].map((x,i)=>'<div class="'+(i===stage()?'current':'future')+'">'+tree([0,4,9,15,20][i],0,true)+'<small>'+x+'</small></div>').join(''))+'</div>'
}

const stage=()=>Math.min(3,Math.floor(4*Math.min(f.days/7,f.score/100))),stageName=()=>['萌芽','幼苗','抽枝','繁茂'][stage()]
function lake(){return '<div class="lake">'+btn('forest',tree([0,4,9,15][stage()])+'<small>第 '+(f.trees.length+1)+' 棵 · '+stageName()+'</small>')+btn('forest',glyph('forest')+f.score+' 成长值'+glyph('more'),'glass caption')+'</div>'}
function status(){
 if(!w.auto)return m.active||d.tracking?'仅手机监测':'手表未连接'
 if(!w.sync)return '等待首次同步'
 if(!w.listening||Date.now()-w.sync>360000)return '手表待同步'
 if(/停止|离腕|暂停|短休/.test(w.status))return w.status
 if(!w.hardware)return '佩戴未核实'
 if(!w.sample||Date.now()-w.sample>360000)return '暂无近期有效采样'
 return w.status
}
function prompt(){
 if(c.rest>=0||!w.auto||!w.hardware||w.muted||!w.listening||w.goal===2||/离腕|暂停|停止|未知|等待|短休/.test(w.status))return
 for(let e of events){
  if(['休息','延后','忽略','佩戴','监测','静默'].includes(e.kind))return
  if(e.kind==='提醒')return Date.now()-e.t<120000&&Date.now()>=e.t&&(s.action[e.level-1]&7)>=4?e:null
 }
}
function home(){
 let a=prompt(),title=a?a.detail.split(' · ').slice(0,2).join(' · '):c.notice||'今日负荷',note=a?a.detail:c.notice?'来自手机使用统计':''
 const metricLink=(key,label,value)=>btn(key,'<small>'+label+'</small><strong>'+value+'</strong>','snapshot')
 const summary='<div class="daily">'+metricLink('permissions','今日用屏',!m.screenEnabled||!m.usageGranted?'去开启':m.daily==null?'待更新':m.daily?duration(Math.ceil(m.daily/1000)):'0 分')+metricLink('device','腕部活动',today.valid?today.hand?duration(Math.ceil(today.hand/1000)):'0 分':w.sync?'待采样':'连接手表')+metricLink('tab:1','确认短休',(today.rests||0)+' 次')+'</div>'
 let controls=a||c.notice?pair(btn(a?.level===3?'practice':'rest:0',a?.level===3?'选择练习':'开始短休','primary'),btn('later','延后 5 分钟','soft'))+btn('dismiss','本次忽略','wide small'):pair(btn('rest:0','短休 1 分钟','primary'),btn('posture','坐姿提醒','soft'))
 if(c.rest>=0){title=c.practice||'短休';note='完成一分钟后，请确认本次练习。';controls=timer()}
 return '<div class="overview">'+row(btn('device',glyph('watch')+esc(status())+glyph('more'),'deviceStatus'),s.clash?'两端冲突 · 减少打扰':s.pending?'场景待同步':s.until?'至 '+clock(s.until):'')+(c.rest>=0?'<br>':lake())+'<section class="home"><h2>'+esc(title)+'</h2>'+(note?p(esc(note)):summary)+controls+'</section>'+(c.rest>=0?'':btn('daily','记录心情 · 每日觉察','soft wide')+pair(btn('expand','更多数据 ↓','pull'),btn('cal','习惯觉察  ›','pull')))+'</div><div class="stats">'+details()+'</div>'
}
function timer(){return '<div class="center"><div class="dial"><svg viewBox="0 0 120 120" aria-hidden="true"><circle cx="60" cy="60" r="55"/><circle id="progress" cx="60" cy="60" r="55" pathLength="60"/></svg><div class="timer" id="timer" role="timer"></div></div>'+p(['放下手边的事，让手腕自然放松。','跟随圆环，按舒适节奏呼吸。','找一找周围的三种声音。','把双手轻放在腿上，感受掌心接触。'][courses.indexOf(c.practice)]||'放松片刻')+(c.practice===courses[1]?'<div class="ring">自然呼吸</div>':'')+pair(btn('abort','结束且不计入','soft'),btn('confirm','确认完成','primary'))+'</div>'}
let countdown
function tick(){
 clearTimeout(countdown)
 const node=$('#timer')
 if(!node||document.hidden)return
 const elapsed=Math.max(0,c.rest+Date.now()-loaded),left=Math.max(0,60-Math.floor(elapsed/1000))
 node.textContent=left?left+' s':'完成'
 $('#progress').style.strokeDashoffset=left
 const ok=$('[data-a="confirm"]')
 if(ok)ok.disabled=left>0
 if(left)countdown=setTimeout(tick,1010-elapsed%1000)
}
function grid(data){return '<div class="grid">'+data.map(([a,b])=>'<div><small>'+a+'</small><span class="number">'+b+'</span></div>').join('')+'</div>'}
function chart(arr,a){let max=Math.max(1,...arr.map(x=>x||0));return '<div class="chart">'+arr.map((v,i)=>btn(a+':'+i,`<i class="${v==null?'gap':''}" style="height:${v==null?5:Math.max(2,100*v/max)}%"></i>`)).join('')+'</div>'}
function postureStats(x){
 const options=pair(btn('posture','检测 1 分钟','soft'),btn('posture:5','专注 5 分钟','soft'))
 if(!x.poseMs)return card(row('坐姿提醒','尚未检测')+p('固定手机，正对前置镜头。检测时请保持页面可见。')+options)
 const t=ms=>ms?duration(Math.max(1,Math.round(ms/1000))):'0 秒'
 const kinds=[['靠近屏幕',x.poseNear],['头部降低',x.poseDown],['左右偏斜',x.poseLean]]
 const distribution=kinds.some(k=>k[1])?'<div class="breakdown">'+kinds.map(([label,ms])=>'<div><span>'+label+'</span><progress max="'+x.poseMs+'" value="'+(ms||0)+'"></progress><span>'+t(ms)+'</span></div>').join('')+'</div>':''
 return card(row('坐姿检测',t(x.poseMs))+grid([['持续偏离',x.offsetMs?t(x.offsetMs):'0 秒'],['提醒次数',x.poseAlerts+' 次'],['回到参照',x.poseReturn+' 次']])+distribution+p('仅统计可定位脸部的时段，移动手机后可重设参照。')+options)
}
function details(){
 let labels=['手势 / 分','最长连续操作','用屏时长','手机静稳段','跨应用事件'],fmt=(x,i)=>x==null?'—':i===1||i===2?duration(Math.round(x/1000)):Number(x.toFixed(1)),values=[...d.values,d.outside.ms?d.outside.clicks+d.outside.scrolls:null]
 let last=events.find(e=>e.kind==='提醒')
 const amount=n=>today.valid?n?duration(n):'0 秒':'—'
 let advice=today.poseAlerts>today.poseReturn?'今天有坐姿提醒未确认恢复，重新调整手机高度后再测。':today.valid&&today.fixedSec>=900?'今天固定朝向微动累计已达 15 分钟，可以换个姿势。':today.valid&&today.repeatSec>=900?'今天重复摆动累计已达 15 分钟，试试短休。':''
 return (advice?card(p(advice)+btn('rest:0','短休 1 分钟','soft wide')):'')+postureStats(today)+card(row('腕部有效采样',duration(today.valid))+grid([['静止',amount(today.still/1000)],['固定姿势微动',amount(today.fixedSec)],['重复摆动',amount(today.repeatSec)],['疑似书写',amount(today.writing/1000)]])+(w.goal>=2?row('习惯觉察',today.ms?today.count+' 次候选':'数据不足'):'')+p(last?'最近提醒 · '+esc(last.detail):'暂无提醒')+btn('tab:1','前往时间轴　›'))+
 h('手机数据')+seg(['今天','7 天','30 天'],'span',span)+card(row('应用内监测',duration(Math.round(d.ms/1000)))+'<div class="grid">'+labels.map((x,i)=>btn('metric:'+i,'<small>'+x+'</small><b class="number">'+fmt(values[i],i)+'</b>',i===metric?'on':'')).join('')+'</div>'+chart(metric===4?d.outside.series:d.series[metric],'point')+row(d.labels[0],d.labels.at(-1))+p(esc(bar)||'点按柱形查看数值 · 虚线表示无数据')+p('用屏统计 '+esc(d.access)+' · 跨应用点击 '+d.outside.clicks+'、滚动 '+d.outside.scrolls+' 为系统事件，不能推算离屏书写。')+pair(btn('monitor',m.active?'停止本机监测':'开始本机监测','soft'),btn('old:cross','跨应用监测','soft')))
}
function evidence(e){
 const trace=e.trace||0
 const stages=['接近常用姿态','腕部微动','移开']
 const notes=trace&7?'<div class="steps">'+stages.map((s,i)=>'<span class="'+(trace&(1<<i)?'seen':'')+'"><b>'+(trace&(1<<i)?'✓':'–')+'</b>'+s+'</span>').join('')+'</div>'+p('横线表示该阶段证据不足。手表只能判断腕部动作，无法确认手指接触。'):''
 return notes+(trace&16?p("已结合短时动作变化复核。"):"")+(trace&8?p('相邻窗口补充检出，已合并为一次记录。'):'')+
 '<div class="contextChips">'+['摸脸','托腮','喝水','扶眼镜'].map((name,i)=>btn('reason:'+i,name)).join('')+'</div>'
}
function timeline(){
 let ids=new Map(events.map(e=>[e.id,e])),groups=new Map()
 for(let e of events){
  if(date(e.t)!==day)continue
  let parent=ids.get(e.ref),id=e.group||parent?.group||e.ref||e.id
  if(!groups.has(id))groups.set(id,[])
  groups.get(id).push(e)
 }
 let list=[...groups].filter(([id,arr])=>!filter||arr.some(e=>filter===1?e.kind==='习惯'&&!e.answer:filter===2?e.kind==='习惯':filter===3?['提醒','静默'].includes(e.kind):e.kind==='休息'))
 return btn('daily','每日觉察报告与情绪记录　›','soft wide')+(returnReport?btn('reports','‹ 返回改善报告'):'')+'<div class="row">'+btn('prev','前一天')+'<input id="day" type="date" value="'+day+'">'+btn('today','今天')+'</div>'+seg(['全部','待确认','习惯','干预','短休'],'filter',filter)+
 (list.map(([id,arr])=>{
  let e=arr[0],first=arr.at(-1),habit=e.kind==='习惯',length=Math.max(...arr.map(x=>x.seconds||0)),start=first.t-(first.group?first.seconds*1000:0)
  let headline=habit?'疑似咬指甲':arr.length>1?'腕部活动 · '+arr.length+' 条记录':e.kind+' · '+e.detail
  return card(btn('open:'+id,row(clock(start)+(arr.length>1?' – '+clock(e.t):''),esc(e.scene||'')+'　'+(open===id?'−':'+'))+'<div class="eventName">'+esc(headline)+'</div>','wide')+p([length?duration(length):'',habit?e.answer||'待确认':e.ref?e.kind:'',arr.length>1?'最近 · '+e.detail:''].filter(Boolean).map(esc).join('　'))+
  (open===id?(habit&&arr.length===1?'':arr.slice().reverse().map(x=>'<article>'+row(clock(x.t)+'　'+esc(x.kind),esc(x.scene))+p(esc(x.detail)+(x.seconds?' · '+duration(x.seconds):''))+'</article>').join(''))+
  (habit?evidence(e)+(e.received?p('手机首次收到 '+clock(e.received)+' · '+(e.received>=e.t?'约 '+Math.round((e.received-e.t)/1000)+' 秒后收到（受双端时钟影响）':'请核对双端时钟')):'')+'<input class="wide" id="context" placeholder="心情或情境（选填）" maxlength="18" value="'+esc(e.answer?.split(' · ').slice(1).join(' · '))+'">'+seg(['是','不是','不确定'],'answer',['是','不是','不确定'].indexOf(e.answer?.split(' · ')[0]))+p('先选填情境，再点选反馈保存。「不是」会用于相似动作过滤，「不确定」不参与学习。'):''):''))
 }).join('')||card('<h2>暂无对应记录</h2>'+p(w.sync?'可切换日期或筛选条件。':'同步手表后可查看腕部记录，也可以完成一次手机短休。')))+p('手表和手机各保留最近 220 条明细。按发生日展示，跨日活动分开查看。')
}
function progress(label,x,max){return row(label,x+' / '+max)+'<div class="track"><div style="width:'+Math.min(100,100*x/max)+'%"></div></div>'}
function effect(){
 let list=events.filter(e=>e.kind==='提醒'&&e.t>Date.now()-7*86400000),seen=new Set(events.filter(e=>e.kind==='休息').map(e=>e.ref))
 if(!list.length)return p('本周尚无提醒记录。')
 let counts=new Map()
 for(let e of list){
  let k=[e.scene,e.channel||'历史提醒'].filter(Boolean).join(' · '),x=counts.get(k)||[0,0]
  x[0]++;if(seen.has(e.id))x[1]++;counts.set(k,x)
 }
 return [...counts].map(([k,[n,x]])=>row(esc(k),x+' / '+n+' 次')).join('')+p('近 7 天可见明细中，确认短休次数 / 提醒记录数。设备离线时手机卡片可能未送达。')
}
function improve(){
 let head=seg(['成长森林','改善报告'],'view',view)+btn('daily','每日觉察报告　›','soft wide')
 if(!view){
  let next=stage()+1,days=Math.max(0,Math.ceil(7*next/4)-f.days),points=Math.max(0,next*25-f.score)
  let aim=[points?points+' 成长值':'',days?days+' 个有效日':''].filter(Boolean).join(' 和 ')
  return head+lake()+card(row('第 '+(f.trees.length+1)+' 棵 · '+stageName(),'今日 +'+(f.earned[today.date]||0))+
    '<div class="growth">'+progress('成长值',f.score,100)+progress('有效天数',f.days,7)+'</div>'+
    p('距离'+['','幼苗','抽枝','繁茂','成熟'][next]+'还需 '+aim)+btn('practice','开始一分钟练习','primary wide'))+
    h('我的森林 · '+f.trees.length+' 棵')+card(forestStrip()+(f.trees.length>4?'<details><summary>更早的树木</summary>'+group(f.trees.slice(0,-4).map((x,i)=>['archive:'+i,'第 '+(i+1)+' 棵',x.end]))+'</details>':'')+
    p(f.trees.length?'点按树木，查看它的成长档案。':'集满 100 成长值和 7 个有效日，第一棵树会留在这里。')+
    '<details><summary>怎样让树长大</summary>'+p('完成短休、练习、校准或复盘。每天首次 +10，之后每次 +5，上限 20。校准和复盘各计一次，中断不清零。')+'</details>')+
    group([['old:growth','积分与徽章',g.points+' 积分 · 近 30 天']])
 }
 let rows=g.rows.slice(0,span===2?30:7).reverse(),sum=k=>rows.reduce((n,x)=>n+(x[k]||0),0),hrs=sum('ms')/3600000,valid=sum('valid')
 return head+seg(['7 天','30 天'],'range',span===2?1:0)+card(row('腕部有效采样',duration(valid))+chart(rows.map(x=>x.valid?Math.round(x.hand/60000):null),'date')+row(rows[0].date.slice(5),today.date.slice(5))+p('微动与重复分钟 · 点按查看当天记录，虚线为缺测')+
 grid([['习惯有效监测',duration(Math.floor(hrs*3600))],['候选 / 监测小时',hrs?(sum('count')/hrs).toFixed(2):'数据不足'],['提醒后确认短休',sum('linked')+' 次'],['累计短休与练习',sum('rests')+' 次']]))+
 (sum('poseMs')?card(row('坐姿有效检测',duration(Math.round(sum('poseMs')/1000)))+row('持续偏离',sum('offsetMs')?duration(Math.ceil(sum('offsetMs')/1000)):'0 秒')+row('提醒后回到参照',sum('poseReturn')+' / '+sum('poseAlerts')+' 次')):'')+
 card(row('习惯行为活跃度 · 近 7 天',w.index??'数据不足')+p('综合每小时频次、持续占比和短间隔重复占比。仅供趋势复盘，不决定提醒等级。'))+
 card('<h2>哪种提醒后有短休</h2>'+effect())+card('<h2>本周建议</h2>'+p(!w.seconds?'连接手表并确认佩戴，先积累实际采样。':w.events.some(x=>x.kind==='习惯'&&!x.answer)?'复盘一条待确认动作，标出喝水、托腮等误报。':w.alerts&&!w.linked?'试试在二级提醒后放松一分钟。':'沿用当前节奏，在活动间歇主动短休。')+btn('practice','选择练习　›','soft'))+group([['old:growth','历史趋势与徽章',g.points+' 积分']])
}
function mine(){
 return card(row(esc(w.peerName||'Android 手表'),esc(status()))+p(esc(w.radio)+' · '+(w.sync?date(w.sync)+' '+clock(w.sync):'尚未同步'))+btn('device',w.auto?'设备详情':'配对与连接','soft wide'))+
 h('日常管理')+group([['posture','坐姿提醒','1 分钟'],['goal','习惯觉察',w.goal>=2?'已开启':'可选'],['scene','场景与日程',s.name],['rules','分级干预',(w.first||15)+' 分钟起'],['cal','习惯动作校准',w.ready?'已就绪':'查看步骤']])+
 h('应用设置')+group([['appearance','外观与动画',''],['permissions','通知与权限',''],['data','隐私与数据','本机'],['help','帮助与关于','1.9']])+h('更多')+group([['dataset','配对采集','手表与相机'],['tools','实验工具与演示','']])
}
function scene(){
 return card(row('当前 · '+s.name,s.manual?'手动覆盖':'跟随日程')+p(s.action.map(x=>actions[x&7]+(x&8?'＋声音':'')).join(' / '))+p(s.clash?'双端设置冲突，已采用较少打扰的方式。':'到期后按当时日程恢复，无日程时回到日常。')+
 '<select id="minutes" class="wide">'+[30,60,120,0].map(n=>'<option value="'+n+'">'+(n?n+' 分钟':'直到手动恢复')+'</option>').join('')+'</select><div class="wrap">'+scenes.map((x,i)=>btn('mode:'+i,x,s.id===i?'on':'')).join('')+'</div>'+btn('mode:-1','恢复日程','soft wide'))+
 h('自定义日程 · 重叠时靠后的优先')+card(s.config.slots.map((x,i)=>row(scenes[x.id]+' '+hm(x.start)+'–'+hm(x.end)+(x.end<x.start?' 次日':''),[...'一二三四五六日'].filter((_,j)=>x.days&(1<<j)).join('')+btn('remove:'+i,'删除'))).join('')+
 '<select class="wide" id="slot">'+opts(scenes,1)+'</select>'+pair('<input type="time" id="start" value="09:00">','<input type="time" id="end" value="11:00">')+'<div class="wrap">'+[...'一二三四五六日'].map((x,i)=>'<label><input type="checkbox" id="day'+i+'" '+(i<5?'checked':'')+'>'+x+'</label>').join('')+'</div>'+btn('add','添加日程','primary wide'))+btn('rules','编辑各级提醒　›')
}
function rules(){
 let first=w.first||15
 return h('腕部持续活动 · 测试阈值（分钟）')+seg(['5/15/25','15/25/35','25/35/45'],'first',[5,15,25].indexOf(first))+p('持续微动或重复活动逐级提醒。单纯静止最多一级。疑似咬指甲只记录。')+seg(scenes,'edit',editing)+card(s.config.rules[editing].map((x,i)=>'<div class="line"><strong>'+['一级','二级','三级'][i]+'</strong><select id="level'+i+'">'+opts(actions,x&7)+'</select><label><input type="checkbox" id="sound'+i+'" '+(x&8?'checked':'')+'>声音</label></div>').join('')+p('静默记录始终无声。手机提醒需要及时同步并开启通知。两次主动提醒至少间隔 2 分钟。')+btn('save','保存'+scenes[editing]+'策略','wide primary'))
}
const titles={daily:'每日觉察',dataset:'配对采集',goal:'习惯觉察',scene:'场景与日程',rules:'分级干预',device:'我的设备',cal:'习惯觉察与校准',practice:'一分钟练习',permissions:'通知与权限',data:'隐私与数据',appearance:'外观与动画',help:'关于知微',tools:'实验工具',archive:'成长档案',clear:'清空本机记录'}
let example=0
let records=null,question='',fusion=null
function dataset(){
 if(!records)return card('正在读取配对记录…')
 const r=records
 const n=[[0,'咬指甲'],[7,'喝水'],[8,'托腮'],[15,'摸脸'],[4,'静坐'],[11,'其他']]
 const warning={next:'仅更换佩戴者时新建编号。同一人请沿用原编号，新建后不能切回。',clear:'永久删除本机所有参与者的配对数据和待同步片段。已导出文件不受影响。',export:'导出全部参与者的关键点、动作标签和腕部六轴。文件未加密，请选择可信位置。'}
 if(warning[question])return card(p(warning[question])+pair(btn('ask:cancel','取消','soft'),btn('doStudy:'+question,'确认','primary')))
 const mine=n.reduce((s,[k])=>s+(r.counts[k]||0),0)
 const signal=fusion?row('融合复核',esc(fusion.message))+(fusion.side?p((fusion.side==='L'?'左腕':'右腕')+' · 可见 '+fusion.visible+' 帧 · 靠近 '+fusion.near+' 帧 · 同步往返 '+fusion.rtt+' ms'):''):''
 const action=r.pending?btn('doStudy:cancel','取消等待','soft wide'):r.ready?btn('shoot','同意并开始 · 12 秒','primary wide'):btn('device','查看设备与连接','soft wide')
 return card('<h2>'+(r.pending?'正在配对片段':r.ready?'手表已授权':'等待手表授权')+'</h2>'+p(r.pending?'请保持蓝牙连接。3 分钟后片段将过期。':r.ready?'只在自愿参与时拍摄。确认后保存 3 秒视觉关键点与手表六轴，不保存视频。':'在手表开启标准监测，再点「配对采集」。授权后连续佩戴 15 秒，再刷新。')+action+btn('studyRefresh','刷新状态','wide')+(r.status?p(esc(r.status)):''))+
 (mine?card('<h2>最近 3 秒</h2>'+p('仅在本机比对同一人、同侧手腕的历史样本。咬指甲、喝水、托腮、摸脸各需两段清晰参照。')+signal+btn('fuse','用镜头与手表复核','soft wide')):'')+
 card(row('当前参与者',esc(r.participant))+grid(n.map(([k,v])=>[v,(r.counts[k]||0)+' 段']))+p('只记录自然发生的动作。换人时请新建编号，配对样本不会写入个人校准。')+(r.pending?'':btn('ask:next','更换参与者','soft wide')))+
 card(row('本机全部样本',r.total+' 段')+(r.total?btn('ask:export','导出 JSONL','soft wide')+btn('ask:clear','清空配对数据','wide'):''))
}
function calibration(){
 const kinds=['咬指甲','喝水','托腮','摸脸']
 const hints=['只在自然发生后标记。不要为了采样刻意咬指甲。','正常拿杯、喝水、放下。可在不同时间更换杯子。','按平时的习惯用手支撑下巴，另一种角度可以单独记录。','只标记自然发生的摸脸动作。触碰不同部位时分开留样。']
 const known=w.watchBuild>=15&&w.sync&&Array.isArray(w.sampleCounts)
 const counts=known?w.sampleCounts:[]
 const count=i=>known?(counts[i]||0)+' 段':'待同步'
 const state=!w.sync?'等待手表同步':w.low?'省电档 · 识别暂停':!w.hardware?'佩戴接口不可用':w.ready?'校准已就绪':'还需校准'
 const details=known?'上次同步 '+date(w.sync)+' '+clock(w.sync):w.sync?'请更新两端后重新同步':'尚未收到手表的留样记录'
 return card('<h2>手嘴位置校准</h2>'+p('镜头自动寻找指尖靠近嘴部的片段。你核对动作后，手表会匹配同一时段的腕部微动。')+btn('lens',w.goal>=2&&w.watchBuild>=18&&w.hardware&&!w.low?'开始自动定位 · 12 秒':'试用自动定位 · 不保存','primary wide')+(w.clipStatus?p(esc(w.clipStatus)):'')+(w.clipStatus?.startsWith('等待手表核对')?btn('cancelClip','停止重发','wide'):'')+(w.goal<2?btn('goal:3','开启习惯觉察 · 只记录','wide'):''))+
 card('<div class="calHead">'+glyph('cal')+'<div><h2>'+state+'</h2><small>'+details+'</small></div></div>'+p('标准档需目标和三类对照。可在手表补录静坐，帮助排除静止误报。疑似动作只记录。'))+
 h('手表留样 · 选择动作查看方法')+'<section class="sampleGrid">'+kinds.map((x,i)=>'<button data-a="sample:'+i+'" aria-pressed="'+(example===i)+'"><small>'+(i?'对照':'目标')+'</small><strong>'+x+'</strong><span>'+count(i)+'</span></button>').join('')+'</section>'+
 card('<div class="row"><strong>'+kinds[example]+'</strong><small>在手表上操作</small></div>'+p(hints[example])+p('标准档连续采样满 12 秒后，点「个人校准 · 留样」。选刚才的动作，尽量让它落在最后 3 秒。')+btn('device','查看手表连接','primary wide'))+
 h('误报反馈')+card(row('手机 → 手表',!w.feedbackRev?'暂无反馈':w.feedbackRev===w.echoFeedback?'已接收':'等待回传')+p('记录中选「不是」，手表收到后会比对这次动作。改为「不确定」后，下次同步会撤回这条负样本。原始六轴数据保留在手表。'))
}
let dailyRemove='',dailyDate=date(Date.now()),dailyData=null,dailyEditing=false,dailyLink=''
const dailyMoodNames=['愉快','平静','紧张','烦躁','低落','无聊','疲惫','其他']
const dailySceneNames=['未记录','学习','工作','会议','休闲','社交','日常','通勤','其他']
async function loadDaily(){
 dailyRemove=''
 dailyData=await call('daily.day',{date:dailyDate})
 dailyEditing=false;dailyLink=''
}
function dailyOptions(values,selected=''){return values.map(x=>'<option value="'+esc(x)+'"'+(x===selected?' selected':'')+'>'+esc(x)+'</option>').join('')}
function dailyForm(){
 const link=dailyData.events.find(e=>e.id===dailyLink),old=dailyData.emotions.find(e=>e.eventId&&e.eventId===dailyLink)
 const time=link?clock(link.t):dailyDate===date(Date.now())?clock(Date.now()):'12:00'
 return card('<h2>'+ (link?'补充行为发生时的心情':'记录心情')+'</h2>'+
 (link?p(clock(link.t)+' · '+esc(link.detail)):'')+
 '<label>发生时间<input id="dailyTime" type="time" value="'+time+'"'+(link?' disabled':'')+'></label>'+
 '<label>心情<select id="dailyMood">'+(old?'':'<option value="" selected disabled>请选择心情</option>')+dailyOptions(dailyMoodNames,old?.mood)+'</select></label>'+
 '<label>实际活动场景<select id="dailyScene">'+dailyOptions(dailySceneNames,old?.scene||'未记录')+'</select></label>'+
 '<label>感受强度（选填）<select id="dailyIntensity">'+[0,1,2,3,4,5].map(i=>'<option value="'+i+'"'+(i===(old?.intensity||0)?' selected':'')+'>'+(i||'不记录')+'</option>').join('')+'</select></label>'+
 '<label>备注（选填）<textarea id="dailyNote" maxlength="160" placeholder="当时发生了什么？">'+esc(old?.note||'')+'</textarea></label>'+
 p('仅由本人填写，系统不会根据腕部动作判断情绪。')+pair(btn('dailyCancel','取消','soft'),btn('dailySave','保存','primary')))
}
function dailyPage(){
 if(!dailyData||dailyData.date!==dailyDate)return card('正在读取当日记录…')
 const a=window.DailyInsights.analyze(dailyData),c=a.counts,labels={confirmed:'已确认',rejected:'已排除',uncertain:'不确定',pending:'待确认'}
 const linked=new Map(a.emotions.filter(x=>x.eventId).map(x=>[x.eventId,x]))
 const items=[...a.events.map(x=>({type:'event',x})),...a.emotions.filter(x=>!x.eventId).map(x=>({type:'mood',x}))].sort((a,b)=>a.x.t-b.x.t)
 const moodLine=x=>row(esc(x.mood)+(x.intensity?' · '+x.intensity+'/5':''),esc(x.scene))+p(esc(x.note||'')+(x.created-x.t>600000?' · 事后填写':''))+(dailyRemove===x.id?pair(btn('dailyAsk','取消'),btn('dailyDelete:'+x.id,'确认删除心情和备注','soft')):btn('dailyAsk:'+x.id,'删除此心情','small'))
 const detail=items.map(({type,x})=>{
  if(type==='mood')return card(row(clock(x.t),'主动心情记录')+moodLine(x))
  const habit=x.kind==='习惯',emotion=linked.get(x.id),label=habit?labels[window.DailyInsights.status(x)]:''
  return card(row(clock(x.t),esc(x.scene?'提醒模式 · '+x.scene:''))+'<strong>'+esc(x.detail||x.kind)+'</strong>'+
  p([label,x.seconds?x.seconds+' 秒':'',x.source==='watch'?'手表':'手机'].filter(Boolean).map(esc).join(' · '))+
  (habit?'<div class="pair">'+['是','不是','不确定'].map(z=>btn('dailyReview:'+x.id+'|'+z,z,'soft')).join('')+'</div>'+
   btn('dailyEmotion:'+x.id,emotion?'修改当时心情':'补充当时心情','wide soft')+(emotion?moodLine(emotion):''):''))
 }).join('')
 const max=Math.max(1,...a.hours)
 const chart='<div class="dailyHours" aria-label="确认行为按小时分布">'+a.hours.map((n,i)=>'<div title="'+i+'时：'+n+'次"><span style="height:'+(n?n/max*100:0)+'%"></span><small>'+ (i%4===0?i:'')+'</small></div>').join('')+'</div>'
 return '<div class="row">'+btn('dailyPrev','前一天')+'<input type="date" id="dailyDate" max="'+date(Date.now())+'" value="'+dailyDate+'">'+btn('dailyNext','后一天')+'</div>'+pair(btn('dailyToday','回到今天','soft'),btn('dailyReload','刷新当日数据','soft'))+
 (dailyEditing?dailyForm():btn('dailyEmotion','＋ 记录心情','primary wide'))+
 card('<h2>当日概览</h2>'+grid([['候选行为',a.habits+' 次'],['本人确认',c.confirmed+' 次'],['已排除',c.rejected+' 次'],['待确认 / 不确定',(c.pending+c.uncertain)+' 次'],['心情记录',a.emotions.length+' 次'],['确认短休',a.rests+' 次']])+
 p('最近同步的当日腕部有效采样：'+(dailyData.validSeconds==null?'暂无数据':dailyData.validSeconds?duration(dailyData.validSeconds):'0 秒'))+
 p('统计仅覆盖手机已收到的事件和主动记录；未监测或尚未同步的时段未知。'))+
 card('<h2>确认行为的时段</h2>'+chart+p('0、4、8、12、16、20 时；各柱为对应小时的确认次数。'))+
 card('<h2>情绪与场景</h2>'+p('已确认 '+c.confirmed+' 次，其中 '+a.tagged+' 次有直接关联的心情；另有 '+a.independent+' 条独立心情记录。')+
 (a.cross.length?a.cross.map(x=>row(esc(x.scene+' · '+x.mood),x.count+' 次')).join(''):p('数据不足，可先确认候选行为并补充当时心情。'))+
 p('仅描述共同出现的记录。模式标签并不代表实际活动，暂不计算场景频率或推断因果。'))+
 card('<h2>明日建议</h2>'+a.advice.map(x=>p(esc(x))).join('')+btn('practice','选择一分钟练习','soft wide'))+
 '<h3>行为与情绪时间轴</h3>'+(detail||card(p('当天还没有记录。未监测不代表没有行为。')))
}
function more(){
 switch(sub){
 case 'daily':return dailyPage()
 case 'goal':return card('<h2>日常负荷管理</h2>'+p('默认记录腕部持续活动。开启习惯觉察后，手表还会记录疑似咬指甲，供你回看确认。')+btn(w.goal>=2?'goal:1':'goal:3',w.goal>=2?'关闭习惯觉察':'同时开启习惯觉察','primary wide')+btn('cal','相机与个人校准','soft wide'))
 case 'scene':return scene()
 case 'rules':return rules()
 case 'device':return card('<h2>'+esc(w.peerName||'尚未授权设备')+'</h2>'+p(esc(w.radio))+row('佩戴与采样',esc(status()))+row('最近有效采样',w.sample?date(w.sample)+' '+clock(w.sample):'暂无')+row('上次同步',w.sync?date(w.sync)+' '+clock(w.sync):'暂无')+row('电量',w.battery>=0?w.battery+'%':'—')+row('本轮采样',w.good?duration(Math.round(w.good/1000)):'—')+row('其中息屏采样',w.good?(w.off?duration(Math.round(w.off/1000)):'0 秒'):'—')+row('传感器批采',w.sync?(w.batch?'硬件批采':'常规采样'):'—')+row('断采次数',w.sync?w.gaps:'—')+row('手表版本',w.watchBuild===20?'1.9':w.sync?'建议更新':'—')+row('动作反馈',!w.feedbackRev?'暂无反馈':w.feedbackRev===w.echoFeedback?'手表已接收':'等待回传')+row('策略同步',!w.auto?'未连接':s.pending||!w.confirmed?'待同步':'已同步')+p('先在系统蓝牙配对，再在两端分别授权对方。由手表启动监测。未同步时手表仍可能在采集。')+btn(w.auto?'retrySync':'connectWatch',w.auto?'重试同步':'授权自动同步','primary wide')+(w.auto?btn('disconnectWatch','停止自动同步','wide'):'') )+group([['monitor','手机单独监测',m.active?'停止':'开始'],['old:cross','跨应用事件',d.tracking?'运行中':'设置'],['old:care','手机使用提醒','']])+p('手机本机采集仅在应用前台运行。跨应用需单独授权。')
 case 'dataset':return dataset()
 case 'cal':return calibration()+btn('dataset','自愿采集配对数据　›','wide')
 case 'practice':return group(courses.map((x,i)=>['rest:'+i,x,'60 秒']))+p('可随时结束。满一分钟后主动确认才计入成长。')
 case 'permissions':return card(p('查看今日用屏，请先授权使用情况访问，再开启用屏统计。'))+group([['requestPermissions','允许通知',w.notices?'已开启':'申请'],['usage','使用情况权限',m.usageGranted?'已授权':'设置'],['screen','统计用屏时长',m.screenEnabled?'关闭':'开启'],['old:cross','跨应用监测','选择应用'],['settings','系统应用设置','']])
 case 'appearance':return group([['motion','减少动态效果',localStorage.still?'已开启':'已关闭']])
 case 'data':return card(p('每日行为明细和心情仅保存在手机本地。清空手机记录也会删除每日觉察数据。')+p('相机仅在主动检测时运行，不保存画面。日常校准仅同步标签、时间与靠近时长。另行开启配对采集后，所选 3 秒六轴与关键点保存在手机，可单独删除和导出。清理两端需分别操作。')+btn('clear','清空手机本地数据','soft wide'))
 case 'clear':return card(p('将删除手机记录、校准、森林和设置并停止同步。无法撤销，已导出的文件不受影响。')+pair(btn('back','取消','soft'),btn('erase','确认删除','primary')))
 case 'help':return card('<h2>知微 1.9</h2>'+p('手表感知，手机复盘。标准档每 3 秒处理一批数据，检查相隔 1 秒的重叠窗口。适用于可安装 Android 应用且具备所需传感器的设备。OPPO 实机兼容性待验证。')+p('每轮采样最多两小时。活动提示描述姿势和微动，不能诊断劳损。提醒由动作持续时间与场景决定，活跃度仅用于复盘。'))
 case 'tools':return group([['old:menu','手势实验',''],['old:personal','手机六轴样本',''],['old:wrist','腕部模型实验',''],['old:model','离线自检',''],['demo','原版演示','示例数据']])
 case 'archive':{let x=f.trees[archive];return card('<div class="center" style="height:230px">'+tree(20,archive)+'</div>'+row('第 '+(archive+1)+' 棵',x.start+' 至 '+x.end)+p(x.days+' 个有效日 · '+x.value+' 成长值'))}
 }
}
const shapes={
 watch:'M8 5l1-3h6l1 3M8 19l1 3h6l1-3M8 5h8q3 0 3 3v8q0 3-3 3H8q-3 0-3-3V8q0-3 3-3ZM12 9v3l2 1',
 rest:'M4 7h13v6a6 6 0 0 1-6 6h-1a6 6 0 0 1-6-6ZM17 8h2a3 3 0 0 1 0 6h-2M8 2v2M13 2v2M4 22h14',
 scene:'M12 2v2M12 20v2M2 12h2M20 12h2M5 5l1.5 1.5M17.5 17.5L19 19M5 19l1.5-1.5M17.5 6.5L19 5M17 12a5 5 0 1 1-10 0a5 5 0 1 1 10 0',
 goal:'M21 12a9 9 0 1 1-9-9M17 12a5 5 0 1 1-5-5M12 12L22 2M17 2v5h5',
 rules:'M3 7h5m4 0h9M3 17h10m4 0h4M12 7a2 2 0 1 1-4 0a2 2 0 1 1 4 0M17 17a2 2 0 1 1-4 0a2 2 0 1 1 4 0',
 cal:'M2 12h4l3-8 5 16 3-8h5',
 appearance:'M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18v18',
 permissions:'M4 17h16l-2-4V9a6 6 0 0 0-12 0v4ZM10 20q2 3 4 0M12 2v1',
 data:'M12 2L4 5v6q0 7 8 11q8-4 8-11V5ZM9 12l2 2 4-5',
 help:'M21 12a9 9 0 1 1-18 0a9 9 0 1 1 18 0M12 11v5M12 7v.5',
 tools:'M8 3h8M10 3v7L4 19q-1 2 2 2h12q3 0 2-2L14 10V3M7 15h10',
 more:'M9 6l6 6-6 6',back:'M15 6l-6 6 6 6',down:'M6 9l6 6 6-6',up:'M6 15l6-6 6 6',
 refresh:'M20 10a8 8 0 1 0 0 5M20 4v6h-6',confirm:'M4 13l5 5L20 6',later:'M12 7v5l3 2M21 12a9 9 0 1 1-18 0a9 9 0 1 1 18 0',
 practice:'M8 4v16l12-8Z',forest:icons[2],device:'M8 5l1-3h6l1 3M8 19l1 3h6l1-3M8 5h8q3 0 3 3v8q0 3-3 3H8q-3 0-3-3V8q0-3 3-3ZM12 9v3l2 1'
}
const glyph=name=>'<svg class="glyph" aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round"><path d="'+shapes[name]+'"/></svg>'
const reduced=()=>!!localStorage.still||matchMedia('(prefers-reduced-motion:reduce)').matches
let route='',lastMarkup='',previousTab=0,scrolls=[0,0,0,0],scrollFrame=0
const nav=$('nav')
nav.innerHTML=pages.map((x,i)=>btn('tab:'+i,'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="'+icons[i]+'"/></svg>'+x)).join('')
function pullState(){
 const el=$('.pull')
 if(!el||sub||tab!==0)return
 const next=main.scrollTop>el.offsetTop*.62
 if(expand===next&&el.hasAttribute('aria-expanded'))return
 expand=next;el.setAttribute('aria-expanded',String(next))
 el.innerHTML=glyph(next?'up':'down')+(next?'返回今天':'查看今日数据')
}
main.addEventListener('scroll',()=>{
 if(scrollFrame)return
 scrollFrame=requestAnimationFrame(()=>{scrollFrame=0;pullState()})
},{passive:true})
function render(top=false){
 const y=main.scrollTop,now=tab+'/'+sub+'/'+(tab===2?view:''),changed=route!==now
 const header=sub?(w.goal?btn('back',glyph('back')+'返回','return'):'')+'<h2>'+titles[sub]+'</h2><span></span>':'<h1>'+pages[tab]+'</h1>'+(tab===0?btn('scene',glyph('scene')+s.name+glyph('down'),'glass switch'):tab===1?btn('refresh',glyph('refresh')+'刷新','return'):'')
 let markup='<header>'+header+'</header>'+(sub?more():[home,timeline,improve,mine][tab]())
 main.className=(localStorage.still?'still ':'')+(sub?'detail':'page'+tab)
 nav.classList.toggle('still',reduced())
 nav.style.display=sub?'none':'flex'
 nav.style.setProperty('--index',tab)
 Array.from(nav.children).forEach((b,i)=>{b.classList.toggle('on',i===tab);b.setAttribute('aria-current',i===tab?'page':'false')})
 if(changed||markup!==lastMarkup){
  const keep=main.querySelector('.lake')
  const oldTree=keep?.querySelector('.tree')
  const content=document.createElement('template')
  content.innerHTML=markup
  const newTree=content.content.querySelector('.lake .tree')
  if(newTree&&oldTree&&newTree.outerHTML===oldTree.outerHTML)newTree.replaceWith(oldTree)
  const picks=new Map(Array.from(main.querySelectorAll('[data-picker]'),x=>[x.dataset.picker,Number(x.dataset.index)]))
  main.replaceChildren(content.content)
  for(const el of main.querySelectorAll('[data-picker]')){
    const idx=Number(el.dataset.index),prev=picks.get(el.dataset.picker)
    Array.from(el.children).forEach((b,i)=>b.setAttribute('aria-pressed',String(i===idx)))
    if(prev==null||prev===idx||reduced()||!el.children[idx])continue
    const thumb=document.createElement('i')
    thumb.className="thumb"
    el.children[idx].append(thumb)
    thumb.animate([{transform:'translateX(calc('+((prev-idx)*100)+'% + '+((prev-idx)*3)+'px))'},{transform:'none'}],{duration:225,easing:'cubic-bezier(.2,.84,.24,1)'})
  }
  lastMarkup=markup
  if(changed&&!reduced()&&route){
    const dx=sub?14:tab===previousTab?0:tab>previousTab?10:-10
    main.getAnimations().forEach(a=>a.cancel())
    main.animate([{opacity:.55,transform:'translate3d('+dx+'px,5px,0)'},{opacity:1,transform:'none'}],{duration:210,easing:'cubic-bezier(.18,.8,.2,1)'})
  }
 }
 main.scrollTop=changed&&!sub&&top?scrolls[tab]:top?0:y
 previousTab=tab;route=now;tick();pullState()
}

async function refresh(top=false,source=''){
 const n=++seq
 let result=await Promise.all([call('review'),call('scenes'),call('care.state'),call('care.progress'),call('dashboard',{days:[1,7,30][span]}),call('getDeviceStatus'),span?call('getTodayStats'):null])
 if(sub==='dataset'){fusion=null;records=await call('paired')}
 if(n!==seq||source&&source!==route)return
 ;[w,s,c,g,d,m]=result
 m.daily=span?result[6].screenMs:d.values[2];loaded=Date.now();f=g.forest;today=g.rows[0]
 events=[...w.events,...w.local].sort((a,b)=>b.t-a.t)
 if(!w.goal)w.goal=1
 render(top)
}
async function act(key){
 let [a,v]=key.split(':'),i=+v,top=false
 if(a==='daily'){dailyDate=tab===1&&day<=date(Date.now())?day:date(Date.now());await loadDaily();if(!sub)scrolls[tab]=main.scrollTop;sub='daily';return render(true)}
 if(a==='dailyReload'){await loadDaily();return render(true)}
 if(a==='dailyPrev'||a==='dailyNext'||a==='dailyToday'){
   const dt=new Date(dailyDate+'T12:00:00');dt.setDate(dt.getDate()+(a==='dailyPrev'?-1:1))
   dailyDate=a==='dailyToday'?date(Date.now()):date(dt)
   if(dailyDate>date(Date.now()))dailyDate=date(Date.now())
   await loadDaily();return render(true)
 }
 if(a==='dailyEmotion'){dailyLink=v||'';dailyEditing=true;return render(true)}
 if(a==='dailyCancel'){dailyLink='';dailyEditing=false;return render()}
 if(a==='dailySave'){
   if(!$('#dailyMood').value)return toast('请选择心情')
   const time=$('#dailyTime').value,t=new Date(dailyDate+'T'+time).getTime()
   if(!dailyLink&&(!Number.isFinite(t)||t>Date.now()))return toast('请选择已发生的时间')
   await call('daily.emotion.add',{mood:$('#dailyMood').value,scene:$('#dailyScene').value,intensity:Number($('#dailyIntensity').value),note:$('#dailyNote').value,t:dailyLink?Date.now():t,eventId:dailyLink})
   await loadDaily();toast('心情已记录');return render()
 }
 if(a==='dailyAsk'){dailyRemove=v||'';return render()}
 if(a==='dailyDelete'){await call('daily.emotion.delete',{id:v});await loadDaily();return render()}
 if(a==='dailyReview'){
   const [eventId,answer]=v.split('|')
   const event=dailyData.events.find(x=>x.id===eventId)
   if(!event||event.kind!=='习惯')return
   const reviewed=await call('review',{event:eventId,answer,context:(event.answer||'').split(' · ').slice(1).join(' · ')})
   w=reviewed;if(!w.goal)w.goal=1;events=[...w.events,...w.local].sort((a,b)=>b.t-a.t)
   await loadDaily();return render()
 }
 if(a==='posture'||a==='lens'||a==='shoot')return call('cameraCheck',{habit:a!=='posture',study:a==='shoot',minutes:i===5?5:1})
 if(a==='fuse'){fusion=await call('paired',{op:'fusion'});return render()}
 if(a==='ask'){question=v;return render(true)}
 if(a==='doStudy'){fusion=null;question='';if(v==='export'){render(true);return call('paired',{op:v})}records=await call('paired',{op:v});return render(true)}
 if(a==='dataset'||a==='studyRefresh'){fusion=null;records=await call('paired');question='';if(a==='studyRefresh')return render()}
 if(a==='back'&&sub==='dataset'&&question){question='';return render(true)}
 if(titles[a]&&(v===undefined||a==="archive")){if(!sub)scrolls[tab]=main.scrollTop;sub=a;archive=i;editing=s.id;return render(true)}
 if(a==='old')return window.legacyAction(v)
 if(a==='back'){if(sub)sub='';else if(returnReport){tab=2;returnReport=false}else if(tab)tab=0;else if(expand)return act('expand');else return call('minimizeApp');render(true);return}
 if(a==='tab'){
   if(tab===i){main.scrollTo({top:0,behavior:reduced()?'instant':'smooth'});return}
   scrolls[tab]=main.scrollTop;tab=i;sub='';returnReport=false;render(true)
   if(Date.now()-loaded>4000)refresh(false,route).catch(e=>toast(e.message))
   return
 }
 if(a==='forest'){scrolls[tab]=main.scrollTop;scrolls[2]=0;tab=2;view=0;sub='';return render(true)}
 if(a==='sample'){example=i;return render()}
 if(a==='view'){view=i;scrolls[2]=0;return render(true)}
 if(a==='range'){span=i?2:1;return refresh()}
 if(a==='expand'){main.scrollTo({top:expand?0:$('.pull').offsetTop-8,behavior:reduced()?'instant':'smooth'});return}
 if(a==='span'){span=i;bar=''}
 if(a==='metric'){metric=i;bar='';return render()}
 if(a==='point'){let x=(metric===4?d.outside.series:d.series[metric])[i];bar=d.labels[i]+' · '+(x==null?'暂无数据':metric===1||metric===2?duration(Math.round(x/1000)):Number(x.toFixed(1)));return render()}
 if(a==='date'){scrolls[1]=0;scrolls[2]=main.scrollTop;day=g.rows[(span===2?29:6)-i].date;tab=1;returnReport=true;filter=0;open='';return render(true)}
 if(a==='reports'){tab=2;returnReport=false;return render(true)}
 if(a==='filter'){filter=i;open='';return render()}
 if(a==='prev'||a==='today'){day=date(a==='prev'?new Date(day+'T12:00:00').getTime()-86400000:Date.now());open='';return render()}
 if(a==='open'){open=open===v?'':v;return render()}
 if(a==='reason'){
   const field=$('#context'),value=['摸脸','托腮','喝水','扶眼镜'][i]
   const values=field.value.trim().split('、').filter(Boolean)
   if(values.includes(value))values.splice(values.indexOf(value),1)
   else values.push(value)
   if(values.join('、').length>18)return toast('情境最多 18 字')
   field.value=values.join('、')
   $('[data-a="reason:'+i+'"]').setAttribute('aria-pressed',String(values.includes(value)))
   return
 }
 if(a==='answer'){filter=0;await call('review',{event:open,answer:['是','不是','不确定'][i],context:$('#context').value});toast('反馈已保存，等待手表同步')}
 if(a==='goal'||a==='first'){await call('review',{setting:a,value:i});if(a==='goal'&&sub!=='cal')sub='';toast('已保存，下次同步到手表')}
 if(a==='mode'){await call('scenes',{scene:i,minutes:i<0?0:+$('#minutes').value});sub='';top=true}
 if(a==='edit'){editing=i;return render()}
 if(['save','add','remove'].includes(a)){
  let cfg=JSON.parse(JSON.stringify(s.config))
  if(a==='save')cfg.rules[editing]=[0,1,2].map(k=>{let x=+$('#level'+k).value;return x&&$('#sound'+k).checked?x+8:x})
  if(a==='remove')cfg.slots.splice(i,1)
  if(a==='add'){
   let days=0;for(let j=0;j<7;j++)if($('#day'+j).checked)days|=1<<j
   let start=$('#start').valueAsNumber/60000,end=$('#end').valueAsNumber/60000
   if(!days||!Number.isFinite(start+end)||start===end||cfg.slots.length>=24)return toast('检查日期和时间，最多 24 条日程')
   cfg.slots.push({start,end,days,id:+$('#slot').value})
  }
  await call('scenes',{cfg});toast('设置已保存')
 }
 if(['rest','confirm','abort','later','dismiss'].includes(a)){
  if(a==='confirm'&&c.rest+Date.now()-loaded<60000)return toast('满一分钟后可以确认')
  await call('care.act',{op:a,ref:prompt()?.id||'',practice:courses[i]});tab=0;sub='';expand=false;scrolls[0]=0;top=true
 }
 if(['connectWatch','retrySync','disconnectWatch','requestPermissions'].includes(a))await call(a)
 if(a==='cancelClip')await call('review',{cancelClip:true})
 if(a==='screen')await call('setPreference',{key:'screen',value:!m.screenEnabled})
 if(['usage','settings'].includes(a))return call('openSettings',{section:a})
 if(a==='monitor')await call(m.active?'stopMonitoring':'startMonitoring')
 if(a==='motion'){if(localStorage.still)delete localStorage.still;else localStorage.still='1';return render()}
 if(a==='erase'){await call('clearLocalData');localStorage.clear();return location.reload()}
 if(a==='demo'){localStorage.setItem('microsense.mode','demo');return location.reload()}
 await refresh(top)
}
let queued=''
function run(a){
 if(busy){if(/^(tab:|back$)/.test(a))queued=a;return}
 busy=true
 act(a).catch(e=>toast(e.message)).finally(()=>{busy=false;if(queued){const next=queued;queued='';run(next)}})
}
root.addEventListener('click',e=>{let key=e.target.closest('[data-a]')?.dataset.a;if(key)run(key)})
main.onchange=e=>{
 if(e.target.id==='day'&&e.target.value){day=e.target.value;open='';render()}
 if(!busy&&e.target.id==='dailyDate'&&e.target.value&&e.target.value<=date(Date.now())){
   dailyDate=e.target.value;run('dailyReload')
 }
}
window.lifeBack=()=>run('back')
window.lifeOpen=async()=>{try{if((await call('care.open')).show){tab=0;sub='';expand=false;scrolls[0]=0;main.scrollTop=0}else if(w&&(['scene','rules'].includes(sub)||sub==='daily'&&dailyEditing))return;await refresh()}catch(e){toast(e.message);if(!w)main.innerHTML=btn('refresh','重新载入','primary')}}
nav.style.display='none';main.innerHTML=card('正在读取本机记录…');document.addEventListener('visibilitychange',tick)
setInterval(()=>{if(!document.hidden&&!busy&&document.querySelector('#lab').hidden&&(sub==='device'||sub==='cal'||(!sub&&tab===0&&!expand)||(!sub&&tab===1&&!open&&root.activeElement?.tagName!=='INPUT')))run('refresh')},15000)
})()
