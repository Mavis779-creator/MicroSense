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
      let target=0,answer="",moods=[]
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
          case 'scenes':result={name:'日常',id:0,action:[1,3,5],config:{rules:[[1,3,5],[1,2,3],[0,0,1],[1,4,5],[0,0,0]],slots:[]}};break
          case 'paired':result=p.op==='fusion'?{message:'同侧对照不足'}:{participant:'test0001',ready:true,total:2,counts:{7:2}};break
          case 'cameraCheck':result={};break
          case 'daily.day':result={date:p.date,events:[{id:'evt1',kind:'习惯',detail:'疑似咬指甲',t:Date.now(),answer}],emotions:moods};break
          case 'daily.emotion.add':moods=[{...p,id:'m1',created:Date.now()}];break
          case 'daily.emotion.delete':moods=[];break
          case 'review':
            if(p.setting==='goal')target=p.value
            if(p.answer)answer=p.answer
            result={goal:target,local:[],events:[{id:'evt1',t:Date.now(),kind:'习惯',detail:'疑似咬指甲',trace:15,answer,seconds:9}],seconds:0,alerts:0,linked:0,radio:'未连接'};break
          case 'care.state':
          case 'care.act':
            result={rest:-1,minutes:15,rating:p.op==='rating'?p.value:-1,enabled:true,permission:true,notice:''};break
          case 'watch.summary':result={synced:0,rows:[],state:'未连接'};break
          case 'care.progress':result={forest:{score:50,days:4,trees:[],earned:{}},points:15,streak:1,days:1,rows:Array.from({length:30},(_,i)=>({date:'2026-11-'+String(30-i).padStart(2,'0'),ms:0,valid:0,count:0,linked:0,points:i===0?15:0,hand:0,writing:0,still:0,digital:0,prompts:0,tasks:0,rests:0,rating:-1}))};break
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

    const click=a=>page.locator('[data-a="'+a+'"]').last().click()
    await page.locator('.home [data-a="posture"]').waitFor()
    assert.equal(await page.locator('[data-a="goal:1"]').count(),0)
    await page.locator('.home [data-a="posture"]').click()
    assert.ok(await page.evaluate(()=>window.calls.includes('cameraCheck')))
    await page.waitForTimeout(2900)
    await page.screenshot({path:path.join(build,'home13.png')})
    await click('expand')
    await click('metric:4')
    await click('span:2')
    await click('tab:1')
    await click('daily')
    await click('dailyEmotion:evt1')
    await page.locator('#dailyMood').selectOption({label:'平静'})
    await page.locator('#dailyNote').fill('<b>示例</b>')
    await click('dailySave')
    await page.getByText('<b>示例</b>',{exact:true}).waitFor()
    await click('dailyReview:evt1|是')
    await page.getByText(/已确认 1 次，其中 1 次/).waitFor()
    await click('dailyAsk:m1')
    await click('dailyDelete:m1')
    await page.getByText(/已确认 1 次，其中 0 次/).waitFor()
    await click('back')
    await click('open:evt1')
    await click('reason:1')
    assert.equal(await page.locator('#context').inputValue(),'托腮')
    assert.equal(await page.locator('.steps .seen').count(),3)
    await page.locator('#context').scrollIntoViewIfNeeded()
    await page.waitForTimeout(350)
    await page.screenshot({path:path.join(build,'trace16.png')})
    await click('answer:1')
    await click('tab:2')
    await page.waitForTimeout(2900);await page.screenshot({path:path.join(build,'grove13.png')})
    await click('view:1')
    await click('date:2')
    await click('reports')
    await click('tab:3')
    await page.waitForTimeout(2900)
    await page.screenshot({path:path.join(build,'mine13.png')})
    await click('scene')
    await click('add')
    await click('mode:2')
    await click('rules')
    await click('edit:2')
    await click('save')
    await click('back')
    await click('cal')
    await click('lens')
    assert.equal(await page.evaluate(()=>window.calls.filter(x=>x==='cameraCheck').length),2)
    await click('sample:3')
    assert.equal(await page.locator('[data-a="sample:3"]').getAttribute('aria-pressed'),'true')
    for(const width of [320,390]){
      await page.setViewportSize({width,height:844})
      assert.ok(await page.locator('main').evaluate(el=>el.scrollWidth<=el.clientWidth+1))
    }
    await page.waitForTimeout(400)
    await page.screenshot({path:path.join(build,'cal15.png')})
    await click('back')
    await click('dataset')
    await click('fuse')
    await click('shoot')
    await click('ask:export')
    await click('ask:cancel')
    await click('studyRefresh')
    await click('back')
    await click('device')
    await click('monitor')
    await click('back')
    await click('tab:0')
    await click('expand')
    await page.screenshot({path:path.join(build,'life.png')})
    for(const width of [320,360,430]){
      await page.setViewportSize({width,height:680})
      assert.ok(await page.locator('main').evaluate(el=>el.scrollWidth<=el.clientWidth+1))
    }
    assert.deepEqual(errors,[])
    console.log('PASS v1 navigation, timeline, forest, charts, schedule, monitor')
  }finally{await browser.close()}
}
main().catch(e=>{console.error(e);process.exitCode=1})
