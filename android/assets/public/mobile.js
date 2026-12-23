// Compatibility layer for the supplied Capacitor/Vue phone frontend.
(() => {
  const pending = new Map(), listeners = new Map()
  let seq = 0
  function call(method, args = {}) {
    return new Promise((resolve, reject) => {
      const id = ++seq
      const timeout = setTimeout(() => {
        pending.delete(id)
        reject(Error('本机响应超时，请稍后重试'))
      }, method === 'requestPermissions' ? 120000 : 15000)
      pending.set(id, {resolve, reject, timeout})
      window.androidBridge.send(id, method, JSON.stringify(args))
    })
  }
  window.msReply = (id, value, error) => {
    const p = pending.get(id)
    if (!p) return
    pending.delete(id)
    clearTimeout(p.timeout)
    if (error) p.reject(Error(error))
    else p.resolve(value)
  }
  const header = (name, methods) => ({
    name, methods: [...methods.split(' ').map(name => ({name, rtype:'promise'})),
      {name:'addListener',rtype:'callback'}, {name:'removeListener',rtype:'callback'}]
  })
  window.Capacitor = {
    PluginHeaders: [
      header('App','minimizeApp'),
      header('MicroSense','getTodayStats getDeviceStatus getBehaviorHistory startMonitoring stopMonitoring connectWatch disconnectWatch setCameraEnabled triggerVibration testNotification submitFeedback clearLocalData setPreference recordEvent requestPermissions openSettings')
    ],
    nativePromise: async (_,method,args) => {
      const data=await call(method,args)
      if(['clearLocalData','setPreference','getTodayStats'].includes(method))window.dispatchEvent(new Event('refreshDashboard'))
      return data
    },
    nativeCallback(_,method,args,fn) {
      if (method === 'removeListener') return listeners.delete(args.callbackId)
      const id = ++seq
      listeners.set(id,{event:args.eventName,fn})
      return id
    }
  }
  const $ = selector => document.querySelector(selector)
  window.deviceCall=call
  window.metricDetail=(title,value,text,go)=>{
    sheet(title,'<h3></h3><p class="explanation"></p><button class="primary">查看行为分析</button>')
    $('#lab h3').textContent=value
    $('#lab .explanation').textContent=text
    $('#lab .primary').onclick=()=>{hide();go()}
  }
  const isDevice = () => localStorage.getItem('microsense.mode') !== 'demo'
  let panel, current, phase, busy = false, epoch = 0
  window.msEvent = (event,data) => {
    if (event === 'experiment') {
      if (current && current.id === data.id) render(data)
      return
    }
    if (event === 'pause' && (current||$('#sampling'))) hide()
    if (event==='resume') {
      window.dispatchEvent(new Event('refreshDashboard'))
      if ($('#crossState')) updateCross()
      if ($('#deviceInfo')) refreshDevice()
      if (panel && panel.hidden)window.openCare()
    }
    for (const entry of listeners.values()) if (event === entry.event) entry.fn(data)
  }
  window.msBack = () => {
    if (panel && !panel.hidden) return run(close)
    if(window.lifeBack)return window.lifeBack()
    if (![...listeners.values()].some(it=>it.event==='backButton')) return call('minimizeApp')
    window.msEvent('backButton',{})
  }
  const button = (text,action,cls='link') =>
    `<button type="button" class="${cls}" data-lab="${action}">${text}</button>`
  function install(parent, html) {
    if (!parent || parent.querySelector('.lab-entry')) return
    const div = document.createElement('div')
    div.className = 'lab-entry row'
    div.innerHTML = html
    parent.appendChild(div)
  }
  function selectedDays() {
    return [1,7,30][[...document.querySelectorAll('.tabs button')].findIndex(b=>b.classList.contains('active'))]||1
  }
  async function trend(parent) {
    const days=selectedDays()
    let box=parent.querySelector('.experiment-trend')
    if (box && box.dataset.days===String(days)) return
    if (!box) {
      box=document.createElement('section')
      box.className='experiment-trend'
      parent.appendChild(box)
    }
    box.dataset.days=days
    try {
      const data=await call('trend',{days})
      if (!box.isConnected || days!==selectedDays()) return
      box.innerHTML='<h2>手势实验趋势</h2>'
      if (!data.rounds) {
        box.insertAdjacentHTML('beforeend','<p>本周期暂无完成的实验。</p>'+button('开始手势实验','menu'))
        return
      }
      const max=Math.max(...data.bars,1)
      const label=i=>days===1?String(i).padStart(2,'0')+':00':
        new Date(Date.now()-(days-1-i)*86400000).toLocaleDateString('zh-CN',{month:'numeric',day:'numeric'})
      const cells=data.bars.map((value,i)=>{
        const tick=days===1?i%4===0:days===7||i%5===0
        return '<button aria-label="'+label(i)+' '+value+' 次"><div style="height:'+(value/max*100)+'%"></div>'+
          (tick?'<small>'+label(i)+'</small>':'')+'</button>'
      }).join('')
      box.insertAdjacentHTML('beforeend','<p>点击 '+data.taps+' 次　滑动 '+data.swipes+' 次</p>'+
        '<div class="plot"><div class="bars">'+cells+'</div></div><small role="status"></small>'+
        '<small>按实验开始时间汇总，共 '+data.rounds+' 轮，排除未完成 '+data.excluded+' 轮。仅统计实验区。</small>')
      const info=box.querySelector('[role=status]')
      info.textContent='轻触柱形查看次数'
      box.querySelectorAll('.bars button').forEach(btn=>btn.onclick=()=>{
        info.textContent=btn.getAttribute('aria-label')
      })
    } catch { box.textContent='读取实验趋势失败，请重新打开行为页。' }
  }
  function entries() {
    if (!isDevice()) return
    if (!$('.historyOnly')) $('.experiment-trend')?.remove()
    install($('.sensorPanel'), button('手势实验','menu') + button('模型实验','wrist') + button('实验记录','report'))
    install($('.historyOnly .summaries')?.parentElement,button('腕部时间轴','timeline')+button('手势实验记录','report')+button('导出实验','export'))
    if ($('.historyOnly')) trend($('.historyOnly'))
    if ($('main .title h1')?.textContent === '改善中心')
      install($('main section'),button('本周复盘','week')+button('腕部监测','care')+button('进步与奖励','growth')+button('个人校准','personal'))
    if ($('main .title h1')?.textContent === '我的')
      install($('main section'),button('设备与提醒设置','prefs')+button('手势与提醒','menu') + button('模型实验','wrist') + button('离线模型自检','model') + button('跨应用监测','cross'))
  }
  function sheet(title,body,exit='关闭') {
    panel.hidden = false
    panel.className = 'shade'
    panel.innerHTML = `<section role="dialog" aria-modal="true" aria-label="${title}">
        <div class="row"><h2>${title}</h2>${button(exit,'close')}</div>
        ${body}<p role="alert" hidden></p></section>`
    document.body.style.overflow = 'hidden'
    $('#app').inert = true
  }
  function hide() {
    clearTimeout(deviceTimer);clearTimeout(personalTimer);clearTimeout(careTimer);careSeq++
    epoch++
    current = phase = null
    if (panel) {
      panel.hidden = true
      panel.innerHTML = ''
      document.body.style.overflow = ''
      $('#app').inert = false
    }
  }
  async function close() {
    if (current && !current.closed) await call('lab.stop',{id:current.id})
    hide()
    window.msEvent('resume',{})
  }
  async function run(task) {
    if (busy) return
    busy = true
    try { await task() }
    catch (error) {
      if (panel.hidden) sheet('操作提示','')
      const p = $('#lab [role=alert]')
      p.textContent = error.message
      p.hidden = false
    } finally { busy = false }
  }
  let prefs
  async function menu() {
    current = phase = null
    prefs = await call('lab.options')
    sheet('手势实验',`
      <div class="row"><span>连续操作提醒</span><input type="checkbox" id="alerts" aria-label="连续操作提醒" ${prefs.alerts?'checked':''}></div>
      <div class="flex">${[5,20,40].map(n=>button(n+' 次','limit:'+n,prefs.limit===n?'active':'')).join('')}</div>
      <small>只记录实验框内的手势。间隔达到 8 秒重新计数，退出或切到后台会结束本轮。</small>
      ${button('开始自由实验','start:FREE','primary')}
      <div class="setting"><h3>对照实验</h3><p>按人工计数完成，每轮独立记录，不弹出提醒。</p>
      <div class="lab-options">${button('点击 20 次','start:TAP20','active')}${button('滑动 20 次','start:SWIPE20','active')}${button('静置 60 秒','start:IDLE60','active')}</div></div>
      ${button('查看实验记录','report')}`)
  }
  function rect() {
    const pad = $('#pad')
    if (!pad || !current) return
    const r = pad.getBoundingClientRect(), w = innerWidth
    call('lab.rect',{id:current.id,x:r.left/w,y:r.top/w,r:r.right/w,b:r.bottom/w}).catch(()=>{})
  }
  function render(v) {
    current = v
    const next = v.closed?'done':v.pending?'ask':v.rest?'rest':'pad'
    const free = v.mode === 'FREE', idle = v.mode === 'IDLE60'
    const title = {FREE:'手势实验',TAP20:'点击 20 次',SWIPE20:'滑动 20 次',IDLE60:'静置 60 秒'}[v.mode]
    if (phase !== next) {
      phase = next
      if (next==='done') {
        const delta = (v.mode==='TAP20'?v.taps:v.swipes)-20
        const result = free?'自由实验已结束':!v.completed?'本轮提前结束，标记为未完成':
          idle?'静置误触 '+(v.taps+v.swipes)+' 次':'与目标相差 '+(delta>0?'+':'')+delta+' 次'
        sheet('本轮结果',`<h3>点击 ${v.taps} 次 · 滑动 ${v.swipes} 次</h3>
          <p>${result}<br>用时 ${v.seconds} 秒，多指、长按或取消 ${v.other} 次。</p>
          <div class="row">${button('再做一轮','menu','active')}${button('查看记录','report')}</div>`)
        window.msEvent('resume',{})
        return
      }
      if (next==='ask') {
        sheet('休息提醒',`<p>已连续操作 ${v.streak} 次，要放下手机休息片刻吗？</p>
          ${button('开始休息 20 秒','answer:accept','primary')}
          <div class="lab-options">${button('延后 60 秒','answer:snooze','active')}${button('忽略','answer:ignore')}${button('误报','answer:false_positive')}</div>`,'结束本轮')
        return
      }
      if (next==='rest') sheet('休息中','<h1 id="seconds"></h1><p>暂停计数，放松双手。计时结束后自动返回实验区。</p>','结束本轮')
      if (next==='pad') {
        sheet(title,`<div id="liveCount"></div><small id="hint"></small>
          <div class="recommend" id="pad">${idle?'请勿操作，计时结束后自动保存':free?'在此点击或单指滑动':'在此'+title}</div>
          ${free?button('结束并查看结果','finish','primary'):idle?'':button('已手动完成 20 次','finish','primary')}`,free?'退出':'提前结束')
        $('#lab section').addEventListener('scroll',rect,{passive:true})
        requestAnimationFrame(rect)
      }
    }
    if (next==='rest') $('#seconds').textContent=v.remaining+' 秒'
    if (next==='pad') {
      $('#liveCount').textContent=free?`点击 ${v.taps}     滑动 ${v.swipes}     ${v.seconds} 秒`:
        idle?'剩余 '+(60-v.seconds)+' 秒':'已计时 '+v.seconds+' 秒'
      $('#hint').textContent=!free?'结束后显示统计':v.remaining?'静默还剩 '+v.remaining+' 秒':
        v.alerts?`连续 ${v.streak} / ${v.limit} 次提醒`:'提醒已关闭'
    }
  }
  let crossTimer, crossSeq=0
  async function updateCross(){
    clearTimeout(crossTimer)
    const node=$('#crossState'), seq=++crossSeq
    if (!node || document.hidden) return
    try {
      const s=await call('cross.status')
      if (!node.isConnected || seq!==crossSeq) return
      node.textContent=s.active ? '已选 '+s.apps+' 个应用 · 点击 '+s.clicks+' 次 · 滚动 '+s.scrolls+' 段 · 已合并 '+Math.max(0,s.raw-s.clicks-s.scrolls)+' 次重复事件 · 剩余 '+Math.ceil(s.remaining/60)+' 分钟' :
        !s.connected?'未连接 · 请在系统无障碍中开启「知微 · 跨应用监测」':!s.notifications?'请允许监测通知，方便随时停止':'已就绪 · 尚未开始'
      const key=[s.active,s.connected,s.notifications].join('/')
      if (node.dataset.state!==key) {
        node.dataset.state=key
        $('#crossActions').innerHTML=(s.active?button('停止本轮','crossStop','primary'):
          !s.connected?button('前往无障碍设置','crossSettings','primary'):
          !s.notifications?button('允许通知','crossNotify','primary'):
          button('选择应用','crossSelect','primary'))+
          (s.connected?button('管理或撤销授权','crossSettings'):'')+button('刷新状态','crossRefresh')
        window.dispatchEvent(new Event('refreshDashboard'))
      }
    } catch { if(node.isConnected)node.textContent='连接失败，请重新打开面板' }
    if (node.isConnected && seq===crossSeq)crossTimer=setTimeout(updateCross,2000)
  }
  document.addEventListener('visibilitychange',()=>{if(!document.hidden && $('#crossState'))updateCross()})
const clockText=ms=>Math.floor(ms/60000)+' 分 '+String(Math.floor(ms/1000)%60).padStart(2,'0')+' 秒'
  const group=items=>'<div class="careGroup">'+items.join('')+'</div>'
  let personalTimer,careTimer,careSeq=0
  function careView(s,info=''){
    const resting=s.rest>=0
    const notice=s.notice?'<h3>'+s.notice+'</h3>'+group([button('延后 5 分钟','care:later'),button('忽略','care:dismiss')]):''
    const tools=resting?'<h3>短休 · <span id="restTime"></span></h3>'+group([button('确认已休息','care:confirm','primary'),button('取消短休','care:abort')]):
      button('开始 1 分钟短休','care:rest','primary')
    sheet('腕部监测与提醒','<div id="watchSummary">读取腕部汇总…</div>'+group([button('接收手表数据','receiveWatch'),button('取消连接','cancelWatch')])+'<div id="careBody">'+(info?'<p role="status">'+info+'</p>':'')+notice+tools+'</div>'+
      '<small>请在系统配对后，手机点接收并选手表，再由手表选择本机发送。自动同步近 30 天汇总及最近 220 条事件，回传设置与反馈，不传原始信号。腕部动作不代表关节受力或劳损诊断。</small>'+
      '<div><h3>手机分级提醒 · '+(s.enabled?'已开启':'已关闭')+'</h3><p>一级放松握持 · 二级短休 · 三级暂停</p>'+
      group([5,15,25].map(i=>button(i+' / '+(i+10)+' / '+(i+20)+' 分','minutes:'+i,s.minutes===i?'active':'link')))+
      '<small>手机应用内与跨应用监测也可按连续 60 / 120 / 180 次触发，间隔 30 秒重计。表端提醒和短休在手表上独立控制。</small>'+
      group([button(s.enabled?'关闭提醒':'开启提醒','care:toggle'),s.permission?'':button('允许通知','careNotify')])+'</div>'+
      '<div><h3>今日手部不适自评 · '+(s.rating<0?'未记录':s.rating+' / 10')+'</h3><small>0 为没有，10 为非常明显。再次选择会更新今日记录。</small>'+
      group(Array.from({length:11},(_,i)=>button(String(i),'rating:'+i,i===s.rating?'active':'link')))+
      '<small>不适持续或加重时请就医评估。</small></div>'+button('查看进步与奖励','growth'))
    const current=++careSeq
    const wrist=async()=>{
      const v=await call('watch.summary')
      const box=$('#watchSummary')
      if(!box||current!==careSeq)return
      const a=v.rows[0]
      const battery=v.before>=0&&v.after>=0?' · 电量 '+v.before+'% → '+v.after+'%':''
      const energy=v.synced&&v.runtime?'\n最近一轮 · '+(v.low?'省电':'标准')+(v.batch?' · 硬件批采':'')+battery+
        '\n运行 '+clockText(v.runtime)+' · 断采 '+v.gaps+' 次\n有效 '+clockText(v.good)+' · 息屏有效 '+clockText(v.off)+
        '\n'+(v.hardware?'离腕感应接口已注册':'未核实佩戴 · 静止单独不提醒'):''
      box.textContent=v.state+' · '+(v.synced?'上次同步 '+new Date(v.synced).toLocaleString()+'\n今日腕部静止 '+clockText(a[1]*1000)+'\n固定朝向微动 '+clockText(a[2]*1000)+'\n重复摆动 '+clockText(a[3]*1000)+'\n疑似书写微动 '+clockText(a[5]*1000)+'\n一般活动 '+clockText(a[4]*1000)+'\n息屏有效 '+clockText(a[8]*1000)+' · 短休 '+a[6]+' 次'+energy:'尚无同步记录。请在常用手腕佩戴手表后开始监测。手写识别需在手表标注手写、静坐、键盘打字、翻书。')
    }
    wrist().catch(()=>{})
    const shape=v=>[v.mode,v.live,v.notice,v.rest>=0,v.permission,v.enabled].join('/')
    const update=v=>{
      if($('#useTimer'))$('#useTimer').textContent=clockText(v.elapsed)
      if($('#restTime')){
        $('#restTime').textContent=v.rest>=60000?'计时完成':clockText(60000-v.rest)
        $('[data-lab="care:confirm"]').disabled=v.rest<60000
      }
    }
    update(s)
    clearTimeout(careTimer)
    const poll=async()=>{
      if(!$('#careBody')||current!==careSeq)return
      try{
        const v=await call('care.state')
        if(!$('#careBody')||current!==careSeq)return
        await wrist()
        if(shape(v)!==shape(s))return careView(v)
        update(v)
      }catch{}
      careTimer=setTimeout(poll,1000)
    }
    careTimer=setTimeout(poll,1000)
  }
  window.openCare=async()=>{
    if(window.lifeOpen)return window.lifeOpen()
    if(!isDevice()||!panel||current)return
    try{if((await call('care.open')).show)careView(await call('care.state'))}catch{}
  }
  async function growth(metric='points',span=7){
    const data=await call('care.progress')
    const labels={points:'积分',rests:'短休',tasks:'任务',hand:'腕部微动与重复分钟',still:'静止分钟',writing:'疑似书写分钟',digital:'跨应用次数',rating:'不适自评'}
    const rows=data.rows.slice(0,span).reverse()
    const value=r=>['hand','writing','still'].includes(metric)?+(r[metric]/60000).toFixed(1):r[metric]
    const peak=Math.max(1,...rows.map(value))
    const week=n=>data.rows.slice(n,n+7).reduce((acc,r)=>acc+r.points,0)
    const diff=week(0)-week(7)
    const badges=[[data.points>=5,'迈出一步'],[data.days>=3,'三日践行'],[data.streak>=7,'连续七天'],[data.points>=100,'百积分']]
    const r=data.rows[0]
    sheet('进步与奖励','<h3>近 30 天 '+data.points+' 分 · 连续 '+data.streak+' 天</h3>'+
      '<p>今天 '+r.points+' 分 · 完成 '+r.tasks+' 项 · 短休 '+r.rests+' 次<br>近 7 天 '+week(0)+' 分，较前 7 天 '+(diff>0?'+':'')+diff+' 分</p>'+
      group([7,30].map(n=>button(n+' 天','growth:'+metric+','+n,span===n?'active':'link')))+
      group(Object.keys(labels).map(k=>button(labels[k],'growth:'+k+','+span,metric===k?'active':'link')))+
      '<div id="careTrend">'+rows.map((r,i)=>'<button aria-label="'+r.date+'" data-day="'+i+'"><i style="height:'+Math.max(0,value(r))/peak*100+'%"></i><small>'+(span===7||i%5===0?r.date.slice(8):'')+'</small></button>').join('')+'</div>'+
      '<p id="dayRead" aria-live="polite"></p><small>点柱查看当日记录。腕部时长来自手表同步。空白可能未监测，不能当作改善。</small>'+
      '<div><h3>徽章 · '+badges.filter(b=>b[0]).length+' / 4</h3><p>'+badges.map(b=>(b[0]?'已获得 · ':'待解锁 · ')+b[1]).join('<br>')+
      '</p><small>每日每种改善任务首次完成 +5，计满一分钟并确认短休 +10，每天最多三次。每日首次校准、主动复盘各加 5 分。徽章按近 30 天的 5 分、3 个得分日、连续 7 天、100 分计算。不会因长时间操作或报告疼痛得分。</small></div>'+button('腕部监测与提醒','care'))
    const select=i=>{
      const row=rows[i],v=value(row)
      $('#dayRead').textContent=row.date+' · '+labels[metric]+' '+(v<0?'未填写':v)+' · 发出提醒 '+row.prompts+' 次'
      document.querySelectorAll('#careTrend button').forEach((b,j)=>b.setAttribute('aria-pressed',i===j))
    }
    $('#careTrend').onclick=e=>{const b=e.target.closest('button');if(b)select(+b.dataset.day)}
    select(span-1)
  }
  async function personal(p,message=''){
    p=p||await call('personal.status')
    if(p.error)throw Error(p.error)
    sheet('手机校准与采集','<h3>'+p.total+' / 60 段 · '+(p.ready?'已启用校准':'样本不足')+'</h3>'+
      (message?'<p role="status">'+message+'</p>':'')+'<small>仅在本机保存你主动标注的 12 秒手机六轴、时间和标签。开启首页监测后，保持手机位置一致。腕部校准需在表端单独留样，手机无法感知未持机手的动作。</small>'+
      '<div><label>实际动作　<select id="sampleLabel">'+p.labels.map((l,i)=>'<option '+(i===1?'selected ':'')+'value="'+i+'">'+l+' · '+p.counts[i]+' 段</option>').join('')+'</select></label>'+
      '<p id="captureNote">选定真实标签后再保存。请勿为采样刻意咬指甲。自然出现的目标动作仅可回标。</p>'+
      button('标注并保存最近 12 秒','sampleNow','primary')+button('准备 3 秒后采集对照动作','sampleLater')+'</div>'+
      '<small>至少一段自然目标和三种不同对照后，模型实验将同时给出基础分与个人分。建议先采揉耳、揉额、拉头发及静坐。位置改变后可以清空重建。</small>'+
      group([button('撤销上一段','sampleUndo'),button('导出六轴 CSV','sampleExport'),button('清空样本','sampleClear')])+
      button('返回模型实验','wrist'))
  }
  async function saveSample(label){
    return personal(await call('personal.add',{label}),'已保存 1 段')
  }
  function scheduleSample(label){
    if(label===0)throw Error('请只回标自然发生的动作，选择其他标签进行对照采集')
    sheet('采集对照动作','<h3 id="sampling"></h3><small>保持前台和手机位置稳定，关闭面板或切后台取消本次采集。</small>','取消')
    const start=Date.now()
    const tick=()=>{
      if(!$('#sampling')||document.hidden)return
      const elapsed=(Date.now()-start)/1000
      if(elapsed>=15)return run(()=>saveSample(label))
      $('#sampling').textContent=elapsed<3?'准备 · '+Math.ceil(3-elapsed)+' 秒':'采集中 · 剩余 '+Math.ceil(15-elapsed)+' 秒'
      personalTimer=setTimeout(tick,250)
    }
    tick()
  }
const safe=v=>String(v??'').replace(/[&<>"']/g,c=>'&#'+c.charCodeAt(0)+';')
  let filter='all',deviceTimer
  function deviceInfo(v){
    const age=Date.now()-v.sync
    const stale=age<0||age>360000||Math.abs(v.at-v.sync)>360000
    const delay=Math.ceil((v.retryAt-Date.now())/1000)
    const sample=v.sample?new Date(v.sample).toLocaleString():'暂无有效采样'
    const status=!v.auto?'未开启自动同步':!v.listening?'接收已暂停':v.radio+(delay>0?' · '+delay+' 秒后重试':'')
    const guide=!v.auto?'先用系统蓝牙配对。在手机选择手表，再到手表授权这台手机。暂无手表也可使用手机监测。':
      !v.sync?'在手表点「立即同步」，完成首次连接。':!v.listening?'请恢复手机接收，再从手表立即同步。':stale?'状态已过期，请检查两端蓝牙和系统时间。':
      v.status==='监测已停止'?'请在手表点「开始监测」。':!v.hardware?'缺少佩戴信号，不会震动或生成习惯候选。':
      v.low&&v.goal>=2?'习惯觉察需切换为标准档，再开始监测。':v.goal>=2&&!v.ready?'在手表回标自然目标和至少三类正常动作，启用个人模型。':'手表采集，手机接收汇总与事件。'
    return '<h3>'+safe(v.auto?v.peerName||'已配对手表':'连接手表')+'</h3><p>'+safe(status)+'</p>'+
      (v.sync?'<small>上次同步 '+safe(new Date(v.sync).toLocaleString())+'<br>当时状态 · '+safe(v.status)+'<br>最近有效采样 · '+safe(sample)+'<br>'+
      (v.low?'省电档':'标准档')+' · 断采 '+(v.gaps||0)+' 次'+(v.battery>=0?' · 电量 '+v.battery+'%':'')+'</small>':'')+
      '<p>'+safe(guide)+'</p><small>'+(v.auto&&v.confirmed?'上次回传的设置一致':'设置尚未获手表确认')+(v.muted?' · 表端已关闭提醒':'')+'</small>'
  }
  async function refreshDevice(){
    clearTimeout(deviceTimer)
    const box=$('#deviceInfo')
    if(!box)return
    try{
      const v=await call('review')
      if(box.isConnected){box.innerHTML=deviceInfo(v);window.dispatchEvent(new CustomEvent('reviewData',{detail:v}))}
    }catch(e){box.textContent='暂时无法读取设备状态，请重试'}
    if(box.isConnected&&!document.hidden)deviceTimer=setTimeout(refreshDevice,5000)
  }
  async function review(op='prefs',args={}){
    const scroll=$('#lab section')?.scrollTop||0
    const v=await call('review',args)
    window.dispatchEvent(new CustomEvent('reviewData',{detail:v}))
    if(op==='choose'){
      if(v.goal||!isDevice()||!panel.hidden)return
      sheet('先选择一个目标','<p>选择后可在「我的」更改。手表在下次同步时应用设置。</p>'+button('管理腕部持续活动','config:goal,1','primary')+button('觉察疑似咬指甲 · 只记录','config:goal,2','primary'))
      return
    }
    if(op==='timeline'){
      const pending=v.events.filter(x=>x.kind==='习惯'&&!x.answer).length
      const rows=v.events.filter(x=>filter==='all'||(filter==='pending'?x.kind==='习惯'&&!x.answer:filter==='rest'?['提醒','延后','休息'].includes(x.kind):x.kind==='习惯')).reverse().map(x=>{
        const label=x.kind==='习惯'?'<p>'+safe(x.answer||'待复盘')+'</p><input maxlength="18" aria-label="情境或心情" value="'+safe(x.answer?.split(' · ').slice(1).join(' · '))+'" placeholder="情境或心情（选填）" id="ctx'+safe(x.id)+'">'+group(['是','不是','不确定'].map((s,i)=>button(s,'answer:'+safe(x.id)+','+i))):''
        return '<article id="item'+safe(x.id)+'"><small>'+safe(new Date(x.t).toLocaleString())+' · '+safe(x.kind)+'</small><h3>'+safe(x.detail)+'</h3>'+(x.seconds?clockText(x.seconds*1000):'')+label+'</article>'
      })
      sheet('腕部时间轴',group([['all','全部'],['pending','待复盘 '+pending],['habit','习惯'],['rest','提醒与短休']].map(([k,t])=>button(t,'filter:'+k,k===filter?'active':'link')))+
        (args.event?'<small role="status">反馈已保存到手机，下次同步传给手表。</small>':'')+
        (rows.join('')||'<p>'+(filter==='pending'?'没有待复盘的候选。':v.events.length?'此分类暂无记录。':'暂无腕表事件，完成同步后在这里复盘。')+'</p>'))
      if(args.event)$('#lab section').scrollTop=scroll
      return
    }
    if(op==='week'){
      const hints=v.events.filter(x=>x.kind==='提醒'&&x.t>Date.now()-604800000)
      const responses=v.events.filter(x=>x.kind==='休息'&&x.ref)
      const stats=['轻震','手机卡片'].map(k=>{
        const sent=hints.filter(x=>x.detail.includes(k))
        return k+' · '+sent.filter(x=>responses.some(y=>y.ref===x.id)).length+' / '+sent.length
      })
      const contexts=v.events.filter(x=>x.kind==='习惯'&&x.answer?.startsWith('是 · ')&&x.t>Date.now()-604800000).map(x=>x.answer.slice(4))
      const common=contexts.sort((a,b)=>contexts.filter(x=>x===b).length-contexts.filter(x=>x===a).length)[0]
      const days=(v.week||[]).map(d=>'<div class="weekRow"><span>'+safe(d.date.slice(5))+'</span><span>'+(d.valid?clockText(d.valid*1000):'—')+'</span><span>'+(d.ms?(d.count*3600000/d.ms).toFixed(1):'—')+'</span><span>'+(d.valid||d.linked?d.linked:'—')+'</span></div>').join('')
      const answers=v.events.filter(x=>x.kind==='习惯'&&x.t>Date.now()-604800000)
      const tally=['是','不是','不确定'].map(a=>a+' '+answers.filter(x=>x.answer?.split(' · ')[0]===a).length)
      sheet('本周复盘','<h3>近 7 天 · 腕表有效 '+(v.seconds?clockText(v.seconds*1000):'数据不足')+'</h3><p>习惯识别有效 '+(v.ms?clockText(v.ms):'数据不足')+'<br>每监测小时候选 '+(v.ms?(v.count*3600000/v.ms).toFixed(2)+' 次':'数据不足')+'<br>习惯行为活跃度 '+(v.index??'数据不足')+'</p>'+
      '<details><summary>每日数据与复盘反馈</summary><div class="weekRow"><span>日期</span><span>腕部时长</span><span>候选/时</span><span>关联短休</span></div>'+days+'<small>— 表示数据不足。候选按习惯有效时长计算。</small><p>'+tally.join(' · ')+'</p><small>反馈只统计最近同步的明细。</small></details>'+
      '<div><h3>提醒开始后 10 分钟内选择短休并确认</h3><p>'+v.linked+' 次 · 共 '+v.alerts+' 次提醒<br>'+stats.join('<br>')+'</p><small>分方式统计取最近同步的记录。仅表示先后关系。</small></div>'+
      '<p>确认事件的常见情境 · '+safe(common||'暂无填写')+'</p><h3>本周建议</h3><p>'+(v.alerts>v.linked?'试试将换姿势提示改为手机卡片，比较下周的短休确认情况。':v.ms?'复盘未确认的候选，补充喝水或托腮等对照样本。':'先在手表确认佩戴状态和采样，再比较趋势。')+'</p>'+
      button('练习 · 松开手，转移注意 1 分钟','care:rest','primary')+button('查看积分与趋势','growth'))
      return
    }
    const option=(title,k,choices,base)=>'<div><h3>'+title+'</h3>'+group(choices.map(([i,t])=>button(t,'config:'+k+','+i,(v[k]??base)===i?'active':'link')))+'</div>'
    sheet('设备与提醒设置','<div id="deviceInfo" aria-live="polite">'+deviceInfo(v)+'</div>'+
      group([button(v.auto?'重新选择设备':'授权自动同步','receiveWatch'),...(v.auto?[button('恢复接收','retrySync'),button('关闭同步','cancelWatch')]:[])])+
      (v.delivery===2&&!v.notices?button('允许手机卡片通知','cardNotice'):'')+
      option('监测目标','goal',[[1,'腕部活动'],[2,'习惯觉察'],[3,'两者']],0)+
      option('腕部提醒','delivery',[[0,'不提醒'],[1,'轻震'],[2,'手机卡片']],1)+
      option('打扰条件','focus',[[0,'日常'],[1,'专注 · 轻震'],[2,'会议 · 延后']],0)+
      option('提示音','sound',[[0,'关闭'],[1,'日常轻震时响铃']],0)+
      option('三级间隔（分钟）','first',[[5,'5 / 15 / 25'],[15,'15 / 25 / 35'],[25,'25 / 35 / 45']],15)+
      '<small>下次蓝牙同步后生效。手机卡片需等待同步。习惯觉察仅记录，不震动。表端可独立关闭提醒。两端样本分别管理。</small>'+
      group([button('腕部监测与手机提醒','care'),button('手机个人校准','personal'),button('跨应用权限','cross')]))
    if(args.setting)$('#lab section').scrollTop=scroll
    clearTimeout(deviceTimer);deviceTimer=setTimeout(refreshDevice,3500)
  }
  window.legacyAction=name=>run(()=>action(name))
  async function action(name) {
    const [op,value]=name.split(':')
    switch (op) {
      case 'timeline':filter='all';return review(op)
      case 'filter':filter=value;return review('timeline')
      case 'week':case 'prefs':return review(op)
      case 'retrySync':await call('retrySync');return review('prefs')
      case 'cardNotice':await call('requestPermissions');return review('prefs')
      case 'config':{
        const [setting,n]=value.split(',')
        if($('#lab h2')?.textContent==='先选择一个目标'){await review('choose',{setting,value:+n});return hide()}
        return review('prefs',{setting,value:+n})
      }
      case 'answer':if(value?.includes(',')){
        const [event,k]=value.split(',')
        return review('timeline',{event,answer:['是','不是','不确定'][+k],context:$('#ctx'+event).value})
      }else{render(await call('lab.answer',{id:current.id,ref:current.pending,response:value}));break}
      case 'care':
      case 'minutes':
      case 'rating':{
        const cmd=op==='care'?value:op
        const n=+value||0
        const s=await call(cmd?'care.act':'care.state',{op:cmd,value:n})
        return careView(s,cmd==='confirm'?'已记录短休':cmd==='rating'?'今日自评已更新':'')
      }
      case 'receiveWatch':return call('connectWatch')
      case 'cancelWatch':await call('disconnectWatch');return $('#deviceInfo')?review('prefs'):undefined
      case 'careNotify':await call('requestPermissions');return careView(await call('care.state'))
      case 'growth':{const [k,d]=(value||'points,7').split(',');return growth(k,+d)}
      case 'personal':return personal()
      case 'sampleNow':return saveSample(+$('#sampleLabel').value)
      case 'sampleLater':
        if(!(await call('getDeviceStatus')).active)throw Error('请先回首页开始监测')
        return scheduleSample(+$('#sampleLabel').value)
      case 'sampleUndo':return personal(await call('personal.delete',{all:false}))
      case 'sampleClear':return sheet('清空校准样本','<p>删除全部六轴片段并停用个人校准。已导出的文件需另行管理。</p>'+button('确认删除全部样本','sampleDelete','primary'))
      case 'sampleDelete':return personal(await call('personal.delete',{all:true}))
      case 'sampleExport':return sheet('导出个人数据','<p>CSV 含动作、采集时间和完整六轴读数。请保存到可信位置。</p>'+button('选择保存位置','saveCsv','primary'))
      case 'saveCsv':return call('personal.export')
      case 'cross':
        sheet('跨应用监测','<h3 id="crossState">正在读取状态…</h3>'+
          '<p>自愿开启。每次可选择 1 至 5 个应用。确认后可在所选应用间切换，返回查看本轮数据。</p>'+
          '<p>本机只存时段、时长和事件计数。应用名仅用于本轮筛选，不读取页面、输入或聊天内容。部分应用可能不提供事件。</p>'+
          '<div id="crossActions"></div><small>锁屏、通知栏停止或满 30 分钟结束。关闭面板会继续计时。系统可能限制此功能，未授权仍可使用知微内监测。清空本机数据可删除汇总。</small>')
        return updateCross()
      case 'crossRefresh':return updateCross()
      case 'crossSettings':return call('cross.settings')
      case 'crossNotify':await call('requestPermissions');return updateCross()
      case 'crossSelect':return call('cross.select')
      case 'crossStop':await call('cross.stop');return updateCross()
      case 'menu':return menu()
      case 'close':return close()
      case 'limit':
        await call('lab.settings',{limit:+value,alerts:prefs.alerts})
        return menu()
      case 'start': {
        const gen=epoch
        const state=await call('lab.start',{mode:value})
        if(gen===epoch) render(state)
        break
      }

      case 'finish': render(await call('lab.stop',{id:current.id,complete:true}));break
      case 'export':await call('export');break
      case 'wrist': {
        sheet('腕部模型实验','<h3 id="score">读取本机六轴窗口…</h3><p id="modelNote"></p>'+
          button('重新测量','wrist','primary')+button('个人校准与真实采集','personal')+
          '<div class="setting"><h3>按人分组验证</h3><p id="scores"></p>'+
          '<small>ADAM-Sense v1 · Khan、Ghani、Anjum · CC BY 4.0 · DOI 10.17632/6g6pxwjj48.1</small></div>')
        const result=await call('wrist')
        const m=result.metrics
        $('#score').textContent=result.reason||('实验分数 '+result.score.toFixed(3)+' · '+result.ms.toFixed(2)+' 毫秒')
        if(result.adjusted!=null)$('#score').textContent+=' · 个人分 '+result.adjusted.toFixed(3)
        $('#modelNote').textContent=(result.seconds?'已用最近 '+result.seconds+' 秒 · 研究阈值 '+result.threshold+'。':'')+'每 3 秒一窗，最多合并连续 4 窗手机六轴数据计算咬指甲类别分数。模型训练使用腕部信号，手持手机有明显差异。分数不代表行为概率，不触发提醒。仅手动采集才保存片段。'
        $('#scores').textContent='10 位参与者 · '+result.windows+' 个窗口。精确率 '+(100*m.precision).toFixed(1)+'%，召回率 '+(100*m.recall).toFixed(1)+'%，F1 '+m.f1.toFixed(3)+'。揉耳和揉额头易误报。'
        break
      }
      case 'model': {
        sheet('离线模型自检','<p>合成波形训练的模型，仅用固定窗口测试推理。结果不参与行为判定。</p><h3 id="prediction">运行中…</h3>')
        const r = await call('model')
        if ($('#prediction')) $('#prediction').textContent = `耗时 ${r.ms.toFixed(2)} 毫秒 · 门控概率 ${r.gate.toFixed(4)}`
        break
      }
      case 'report': {
        current = phase = null
        const days = +(value||selectedDays())
        const data = await call('report',{days})
        sheet('实验记录',`<div class="row">${[1,7,30].map((d,i)=>button(['今日','近 7 天','近 30 天'][i],'report:'+d,d===days?'active':'link')).join('')}</div>
          <p id="details"></p>${button('导出全部手势实验','export','primary')}<small>导出含相对时间和计数，不含触摸轨迹。已导出文件由你保管。</small>`)
        $('#details').textContent=data.text
        break
      }
    }
  }
  addEventListener('DOMContentLoaded',()=>{
    panel = $('#lab')
    if(isDevice()&&!window.lifeBack)review('choose').catch(()=>{})
    window.openCare()
    new MutationObserver(entries).observe($('#app'),{childList:true,subtree:true,attributes:true,attributeFilter:['class']})
    entries()
    addEventListener('resize',rect)
    document.addEventListener('click',e=>{
      const button=e.target.closest('[data-lab]')
      if (button) run(()=>action(button.dataset.lab))
    })
    panel.addEventListener('change',e=>{
      if(e.target.id==='alerts')run(async()=>{
        prefs=await call('lab.settings',{limit:prefs.limit,alerts:e.target.checked})
      })
    })
    setTimeout(()=>{if($('#loading'))$('#loading').textContent='页面未加载，请更新 Android 系统 WebView 后重新打开。'},5000)
  })
})()
