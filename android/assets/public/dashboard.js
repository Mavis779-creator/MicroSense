// Reuse the original Vue runtime, card metadata, Lucide icons and CSS.
window.deviceViews = ({ref, watch, h, page, period, state, cards, go, access, arrow}) => {
  const wrist=ref({})
  window.addEventListener('reviewData',e=>wrist.value=e.detail)
  const external=ref(false), data=ref(null), selection=ref(null), error=ref(false)
  const native=localStorage.getItem('microsense.mode')!=='demo'
  const days=()=>page.value===1?[1,7,30][period.value]:1
  let timer,seq=0
  async function refresh(){
    clearTimeout(timer)
    const token=++seq
    if(!native || document.hidden || page.value>1) return
    const span=days()
    if (data.value?.days!==span){data.value=null;selection.value=null}
    try{
      const result=await window.deviceCall('dashboard',{days:span})
      if(token!==seq || span!==days())return
      data.value=result
      window.deviceCall('review').then(v=>wrist.value=v).catch(()=>{})
      error.value=false
    }catch(e){if(token===seq){data.value=null;error.value=true}}
    if(token===seq)timer=setTimeout(refresh,state.value.active||data.value?.tracking?4000:30000)
  }
  if(native){
    watch([page,period,()=>state.value.active],refresh,{immediate:true})
    document.addEventListener('visibilitychange',refresh)
    window.addEventListener('refreshDashboard',refresh)
  }
  function number(v){return Number(v.toFixed(1)).toString()}
  function format(i,v){
    if(v==null){
      let missing=i===2?data.value?.access:'无记录'
      if(!data.value)missing=error.value?'重试':'读取中'
      if(missing==='可用')missing='无记录'
      return [missing||'无记录','']
    }
    if(i===0)return [number(v),'次/分']
    if(i===3)return [v,'段']
    const sec=Math.floor(v/1000)
    if(sec<60)return [sec,'秒']
    const min=Math.floor(sec/60)
    if(min<60)return [min,'分钟']
    return [Math.floor(min/60),'小时',min%60,'分钟']
  }
  function line(values,i){
    const valid=values.filter(v=>v!=null)
    const min=Math.min(...valid),max=Math.max(...valid)
    const span=max-min||1
    const id='local'+i
    const marks=[h('defs',null,[h('linearGradient',{id,x2:0,y2:1},[
      h('stop',{'stop-color':'currentColor','stop-opacity':'.22'}),
      h('stop',{offset:1,'stop-color':'currentColor','stop-opacity':0})])])]
    let group=[]
    function end(){
      if(group.length===1)marks.push(h('circle',{cx:group[0][0],cy:group[0][1],r:3,fill:'currentColor'}))
      else if(group.length){
        const points=group.map(p=>p.join(',')).join(' ')
        marks.push(h('path',{d:'M'+group[0][0]+' 42 L'+points+' L'+group[group.length-1][0]+' 42Z',fill:'url(#'+id+')'}))
        marks.push(h('polyline',{points,fill:'none',stroke:'currentColor','stroke-width':2.4,'stroke-linejoin':'round'}))
      }
      group=[]
    }
    values.forEach((v,j)=>{
      if(v==null)end()
      else group.push([4+j*202/(values.length-1),max===min?24:37-31*(v-min)/span])
    })
    end()
    return h('svg',{viewBox:'0 0 210 42',preserveAspectRatio:'none','aria-hidden':'true'},marks)
  }
  function details(i) {
    if(error.value)return refresh()
    if(i===2 && (!data.value || ['未授权','未开启'].includes(data.value.access)))return access()
    const d=data.value
    if(!d)return
    const explanation=[
      '开启监测后统计知微内单指点击和滑动，另计未重叠的已完成实验。共 '+d.count+' 次，观测 '+Math.round(d.ms/1000)+' 秒。按实际监测时长折算，不统计其他应用。',
      '连续两次有效手势间隔小于 8 秒视为同一段。按首末手势间隔计算，单次操作计 0 秒。',
      '根据系统屏幕可交互事件汇总，可能包括锁屏亮屏。'+(d.partial?'部分时间缺少完整事件，只显示可核对的区间。':'不代表实际注视时长。'),
      '用加速度变化估算。连续 60 秒变化较小记一段，持续静稳不重复累计。未采到有效信号时不判断。手机静稳不能说明人处于坐姿。'
    ]
    window.metricDetail(cards[i][0],format(i,d.values[i]).join(' '),explanation[i],()=>go(1))
  }
  const Cards={setup(){return ()=>{
    const d=data.value
    const v=wrist.value, last=v.events?.slice().reverse().find(e=>e.kind==='提醒')
    const stale=!v.sync||Date.now()-v.sync>360000||Date.now()<v.sync||Math.abs(v.at-v.sync)>360000
    const stopped=['监测已停止','离腕','短休','等待','佩戴未知'].some(s=>v.status?.includes(s))
    const status=!v.sync?(state.value.active?'仅手机监测':'手表未同步'):!v.auto?'同步已关闭':!v.listening?'同步已暂停':stale?'手表状态待更新':!stopped&&(!v.sample||v.at-v.sample>100000)?'采样待确认':v.status
    const pending=v.events?.filter(e=>e.kind==='习惯'&&!e.answer).length||0
    const note=!v.goal?'选择监测目标':v.goal===1?'未开启':!v.sync?'等待手表同步':v.todayMs?'今日候选 '+v.daily+' 次':v.low?'省电档已暂停':!v.hardware?'佩戴未核实':'数据不足'
    return [page.value===0?h('div',{class:'cards wrist-cards'},[
      h('button',{'data-lab':!v.auto||stale||!v.listening?'prefs':'care',style:{'--c':cards[0][2]}},[h('strong',null,'腕部活动'),h('p',null,status),h('small',null,v.sync?'今日表端短休 '+v.today+' 次':'设置手表与同步')]),
      h('button',{'data-lab':'timeline',style:{'--c':cards[1][2]}},[h('strong',null,'习惯觉察'),h('p',null,note),h('small',null,pending?pending+' 条待复盘':'只记录 · 去复盘')])
    ]):null,last&&page.value===0?h('button',{class:'link wrist-reason','data-lab':'timeline'},'最近提醒 · '+new Date(last.t).toLocaleDateString()+' '+new Date(last.t).toLocaleTimeString().slice(0,5)+' · '+last.detail):null,h('div',{class:'row care-links'},[
      h('button',{class:'link','data-lab':'care'},'腕部监测'),
      h('button',{class:'link','data-lab':'growth'},'进步与奖励'),
      h('button',{class:'link','data-lab':'personal'},'个人校准')
    ]),h('div',{class:'cards device-cards'},cards.map(([label,Icon,color],i)=>{
      const v=d?.values[i], [n,u,m,w]=format(i,v)
      return h('button',{key:i,style:{'--c':color},onClick:()=>details(i)},[
        h('div',{class:'flex'},[h('span',{class:'tile'},[h(Icon)]),label]),
        h('div',{class:['value',v==null?'absent':'']},[String(n),u?h('small',null,u):null,m==null?null:String(m),w?h('small',null,w):null]),
        v==null?h('small',{class:'missing'},i===2?'查看用屏设置':i===3?'需加速度数据':'开始监测后更新'):line(d.series[i],i)
      ])
    }))]
  }}}
  const Plot={setup(){return ()=>{
    const d=data.value, outside=d?.outside
    const values=(external.value?outside?.series:d?.series[0])||Array(days()===1?24:days()).fill(null)
    const unit=Math.max(1,Math.ceil(Math.max(0,...values)/3))
    const pick=selection.value
    const caption=error.value?'读取失败，点卡片重试':!d?'正在读取本机数据':pick!=null&&d.labels[pick]?
      d.labels[pick]+' · '+(values[pick]==null?'未监测':values[pick]+' 次/分'):
      external.value?(outside?.ms?'点击 '+outside.clicks+' 次 · 滚动 '+outside.scrolls+' 段 · 监测 '+Math.round(outside.ms/1000)+' 秒':'本周期暂无跨应用监测记录'):
      d.ms>0?'交互事件（次/分） · 空白为未监测':'尚无记录 · 请在首页开始监测'
    return h('section',{class:'device-plot'},[
      h('div',{class:'row'},[h('h2',null,'操作活跃度趋势'),page.value===0?
        h('button',{class:'link',onClick:()=>go(1)},['行为分析',h(arrow,{size:16})]):null]),
      h('div',{class:'row'},[
        h('button',{class:'link','aria-pressed':external.value,onClick:()=>{external.value=!external.value;selection.value=null}},
          external.value?'切回应用内趋势':'查看跨应用趋势'),
        h('button',{class:'link','data-lab':'cross'},d?.tracking?'监测中 · 管理':'跨应用监测')
      ]),
      external.value?h('small',null,'跨应用 · 合并后的系统事件数 / 监测分钟，含切出所选应用的时间。弹性滚动等可能影响计数。'):null,
      h('small',{'aria-live':'polite'},caption),
      h('div',{class:'plot'},[
        ...[3,2,1,0].map(v=>h('div',{class:'axis'},String(unit*v))),
        h('div',{class:'bars'},values.map((v,i)=>{
          const label=d?.labels[i]||(days()===1?String(i).padStart(2,'0')+':00':'')
          return h('button',{key:i,class:[pick===i?'pick':'',v==null?'no-sample':''],
            'aria-label':label+(v==null?' 未监测':' '+v+' 次/分'),onClick:()=>selection.value=pick===i?null:i},[
            h('div',{style:{height:(v||0)/unit/3*100+'%'}}),
            days()===7||i%(days()===1?4:5)===0?h('small',null,label):null,
            pick===i?h('em',null,v==null?'—':String(v)):null
          ])
        }))
      ])
    ])
  }}}
  return {Cards,Plot}
}
