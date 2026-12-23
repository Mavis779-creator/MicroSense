// Mobile browser contract test. No physical device readings are simulated as test results.
const {chromium}=require('playwright')
const fs=require('node:fs'), path=require('node:path'), assert=require('node:assert/strict')
const web=path.resolve(__dirname,'../assets/public')
const build=path.resolve(__dirname,'../build')
async function main(){
  const browser=await chromium.launch({channel:'chrome',headless:true})
  try{
    const page=await browser.newPage({viewport:{width:390,height:844},isMobile:true,hasTouch:true})
    page.setDefaultTimeout(4500)
    const errors=[]
    page.on('pageerror',e=>{errors.push(e.message);console.log(e)})
    page.on('console',m=>{if(m.type()==='error')console.log(m.text())})
    await page.route('**/*',r=>{
      const uri=new URL(r.request().url())
      if(uri.hostname!=='appassets.androidplatform.net')throw Error('network')
      const file=path.join(web,uri.pathname)
      return fs.existsSync(file)?r.fulfill({path:file}):r.fulfill({status:404})
    })
    await page.addInitScript(()=>{
      localStorage.setItem("legacy","yes");let target=0,answer=""
      let tracking=false, active=false, goal=3, events=[], options={limit:20,alerts:true}
      window.calls=[]
      window.androidBridge={send(id,method,json){
        const p=JSON.parse(json)
        window.calls.push(method)
        let result={}
        switch(method){
          case 'getDeviceStatus':result={api:35,usageGranted:active||!!window.javaFixture,screenEnabled:active||!!window.javaFixture,notifications:true,vibration:true,active,connected:false,accelerometer:true,gyroscope:true};break
          case 'getTodayStats': result={monitorMs:window.javaFixture?.ms||(active?600000:0),screenMs:window.javaFixture?.values[2]||(active?4680000:null),at:Date.now(),goal};break
          case 'getBehaviorHistory':result={events};break
          case 'review':
            if(p.setting==='goal')target=p.value
            if(p.answer)answer=p.answer
            result={goal:target,events:[{id:'evt1',t:Date.now(),kind:'习惯',detail:'疑似咬指甲',answer,seconds:9}],seconds:0,alerts:0,linked:0,radio:'未连接'};break
          case 'care.state':
          case 'care.act':
            result={rest:-1,minutes:15,rating:p.op==='rating'?p.value:-1,enabled:true,permission:true,notice:''};break
          case 'watch.summary':result={synced:0,rows:[],state:'未连接'};break
          case 'care.progress':result={points:15,streak:1,days:1,rows:Array.from({length:30},(_,i)=>({date:'2026-11-'+String(30-i).padStart(2,'0'),points:i===0?15:0,hand:0,writing:0,still:0,digital:0,prompts:0,tasks:0,rests:0,rating:-1}))};break
          case 'personal.status':result={labels:['咬指甲','揉耳'],counts:[0,0],ready:false,total:0};break
          case 'cross.select':tracking=true;break
          case 'cross.stop':tracking=false;break
          case 'cross.status':result={apps:2,raw:10,connected:!!window.connected,notifications:!!window.authorized,active:tracking,clicks:4,scrolls:2,remaining:1790};break
          case 'wrist':result={ms:1.53,score:.123,seconds:12,threshold:.25,metrics:{precision:.42697,recall:.56158,f1:.48511},windows:4574};break
          case 'dashboard':{
            if(window.javaFixture && p.days===1){result=window.javaFixture;break}
            const n=p.days===1?24:p.days
            const series=Array.from({length:4},()=>Array(n).fill(null))
            if(active || p.days>1)for(let j=0;j<4;j++)for(let i=0;i<Math.min(12,n);i++)
              series[j][i]=[3+(i*13)%18,(3+i%5)*60000,(i+1)*60000,i%3][j]
            result={days:p.days,tracking,outside:{clicks:4,scrolls:2,ms:60000,series:[6,...Array(n-1).fill(null)]},ms:active||p.days>1?600000:0,count:100,access:active||p.days>1?'可用':'未授权',
              series,labels:Array.from({length:n},(_,i)=>n===24?String(i).padStart(2,'0')+':00':'12/'+(i+1)),
              values:active||p.days>1?[10,420000,4680000,12]:[null,null,null,null]}
            break
          }
          case 'trend':result={rounds:1,taps:4,swipes:1,excluded:0,bars:Array(p.days===1?24:p.days).fill(0)};result.bars[0]=5;break
          case 'recordEvent':events.unshift({...p,id:'1',time:Date.now()});break
          case 'setPreference':goal=p.value;break
          case 'clearLocalData':events=[];goal=3;break
          case 'startMonitoring':active=true;break
          case 'stopMonitoring':active=false;break
          case 'lab.options':result=options;break
          case 'lab.settings':options=p;result=options;break
          case 'lab.start':result=window.s={...options,id:'trial',mode:p.mode,taps:0,swipes:0,seconds:0,streak:0,other:0};break
          case 'lab.answer':result={...window.s,remaining:60,pending:''};break
          case 'lab.stop':result={...window.s,closed:true,completed:true};break
          case 'report':result={text:'5 次操作'};break
          case 'model':result={ms:5.23,gate:.001};break
        }
        queueMicrotask(()=>window.msReply(id,result,null))
      }}
    })
    await page.goto('https://appassets.androidplatform.net/index.html')
    const click=text=>page.getByText(text,{exact:true}).first().click()
    const visible=text=>page.getByText(text,{exact:true}).first().waitFor()
    const snap=file=>page.screenshot({path:path.join(build,file+'.png')})
    await click('管理腕部持续活动');await visible('本机模式');await visible('手势实验');await visible('手部操作活跃度');await visible('未授权');await snap('home')
    assert.equal(await page.locator('.device-cards button').count(),4)
    assert.equal(await page.locator('.device-plot .bars button').count(),24)
    assert.equal(await page.locator('.device-cards button>svg').count(),0)
    await click('腕部活动');await visible('设备与提醒设置');await visible('连接手表');await click('关闭')
    await click('习惯觉察');await visible('腕部时间轴');await click('待复盘 1');await click('不是')
    await visible('没有待复盘的候选。');await click('习惯');await page.waitForFunction(()=>document.querySelector('#lab article p').textContent==='不是');await click('关闭')
    await click('腕部监测');await visible('接收手表数据');await snap('care07')
    await click('接收手表数据');await page.waitForFunction(()=>window.calls.includes('connectWatch'))
    await page.locator('[data-lab="rating:4"]').click();await visible('今日自评已更新');await click('关闭')
    await click('进步与奖励');await visible('近 30 天 15 分 · 连续 1 天')
    await click('30 天');await page.waitForFunction(()=>document.querySelectorAll('#careTrend button').length===30)
    await click('静止分钟');await snap('growth07');await click('关闭')
    await click('个人校准');await visible('标注并保存最近 12 秒');await click('关闭')
    await click('跨应用监测');await visible('前往无障碍设置')
    assert.equal(await page.locator('[data-lab=crossSelect]').count(),0)
    await click('前往无障碍设置')
    await page.evaluate(()=>{window.connected=true;msEvent('resume',{})})
    await visible('允许通知')
    await click('允许通知')
    await page.evaluate(()=>{window.authorized=true;msEvent('resume',{})})
    await visible('选择应用')
    await click('选择应用');await visible('停止本轮')
    await click('停止本轮');await visible('选择应用');await click('关闭')
    await click('查看跨应用趋势');await visible('点击 4 次 · 滚动 2 段 · 监测 60 秒')
    assert.equal(await page.locator('.device-plot .bars button:not(.no-sample)').count(),1)
    await click('切回应用内趋势')
    await click('开始监测');await visible('停止监测')
    await page.waitForFunction(()=>document.querySelectorAll('.device-cards button>svg').length===4)
    await snap('active')
    await click('最长连续操作');await visible('查看行为分析');await click('关闭')
    await click('模型实验');await visible('实验分数 0.123 · 1.53 毫秒');await click('关闭')
    await page.evaluate(()=>msEvent('sensorData',{type:'accel',xyz:[1,2,9.81]}))
    await visible('9.81');await click('停止监测')
    await click('手势实验');await click('5 次');await click('开始自由实验')
    await page.waitForFunction(()=>window.calls.includes('lab.rect'))
    await snap('gesture')
    await page.evaluate(()=>msEvent('experiment',Object.assign(window.s,{taps:4,swipes:1,pending:'e2',streak:5})))
    await click('延后 60 秒');await visible('静默还剩 60 秒');await click('结束并查看结果')
    await visible('本轮结果');await click('关闭')
    await click('记录');await click('周')
    await page.waitForFunction(()=>document.querySelectorAll('.device-plot .bars button').length===7)
    await page.locator('.device-plot .bars button').first().click()
    await snap('week')
    await click('月');await page.waitForFunction(()=>document.querySelectorAll('.device-plot .bars button').length===30)
    await click('周')
    await page.waitForFunction(()=>document.querySelectorAll('.experiment-trend .bars button').length===7)
    await page.locator('.experiment-trend .bars button').first().click()
    await snap('trend')
    await click('手势实验记录')
    await visible('5 次操作');await click('关闭')
    await click('改善');await click('本周复盘');await visible('本周建议');await click('每日数据与复盘反馈');await visible('关联短休');await click('关闭');await click('2 项');await click('个人动作训练')
    await click('记录一次');await click('记录');await visible('已标注')
    assert.ok(await page.locator('main').innerText().then(t=>t.includes('咬指甲')))
    await click('我的');await click('离线模型自检');await visible('耗时 5.23 毫秒 · 门控概率 0.0010');await click('关闭')
    await click('权限与设备');await click('测试通知');await visible('已向系统发送测试通知')
    await page.evaluate(()=>msBack());await page.locator('.shade:visible').waitFor({state:'hidden'})
    await click('清除数据');await click('确认清除');await page.locator('.shade:visible').waitFor({state:'hidden'})
    await click('本机模式');await click('切换到演示模式')
    await visible('演示模式');await visible('手部操作活跃度');await snap('demo')
    await click('演示模式');await click('切换到本机模式');await visible('本机模式');await visible('手势实验')
    await click('管理腕部持续活动')
    const fixture=path.join(build,'dashboard-28.json')
    if(fs.existsSync(fixture)){
      await page.evaluate(d=>{window.javaFixture=d;msEvent('resume',{})},JSON.parse(fs.readFileSync(fixture)))
      await page.waitForFunction(()=>document.querySelector('.device-cards').innerText.includes('2.4'))
      assert.ok((await page.locator('.device-cards button').nth(1).innerText()).includes('秒'))
      assert.equal(await page.locator('.device-plot .bars button:not(.no-sample)').count(),1)
      await snap('java-fixture')
    }
    for (const width of [320,360,390,430]){
      await page.setViewportSize({width,height:780})
      for(const item of ['首页','记录','改善','我的']){
        await page.locator('nav').getByText(item).click()
        const diff=await page.evaluate(()=>document.documentElement.scrollWidth-innerWidth)
        assert.ok(diff<=1,item+' overflow '+width+' '+diff)
      }
    }
    assert.deepEqual(errors,[])
    console.log('PASS original UI, native calls, mode changes, tasks, gesture reminder, history, permissions, clear, 4 widths')
  }finally{await browser.close()}
}
main().catch(e=>{console.error(e);process.exitCode=1})
