"""Expose the original APK's Vue components to the local dashboard. Fail on bundle drift."""
from pathlib import Path
root = Path(__file__).resolve().parent
name = "index-CpJnThup.js"
source = (root/'upstream'/name).read_text(encoding="utf8")
def change(anchor, new):
    global source
    assert source.count(anchor)==1, anchor
    source=source.replace(anchor,new)

change("Q&&await $.stopMonitoring(),localStorage.setItem(c2", "Q&&(await $.stopMonitoring(),await window.deviceCall('care.shutdown')),localStorage.setItem(c2")
change("已预留蓝牙手表、端侧模型和摄像头接口。当前版本不扫描设备，不访问摄像头，也不读取其他应用的操作。","请先通过系统配对。双方选择设备，自动同步汇总、事件和复盘反馈。跨应用统计单独授权。")
change("let t=[`首页`,`行为`,`改善`,`我的`]", "let t=[`首页`,I(Q)?`记录`:`行为`,`改善`,`我的`]")
change("let nt=[`手机交互统计`",
       "const localUI=window.deviceViews({ref:F,watch:ic,h:K,page:r,period:a,state:m,cards:ne,go:ue,access:x,arrow:_0});let nt=[`手机交互统计`")
change("r.value<2&&!I(Q)?(U(),W(`div`,s3",
       "r.value<2&&I(Q)?K(localUI.Cards,{key:103}):r.value<2&&!I(Q)?(U(),W(`div`,s3")
change("I(Q)&&!r.value?(U(),sm(s4",
       "I(Q)?K(localUI.Plot,{key:104}):J(``,!0),I(Q)&&!r.value?(U(),sm(s4")
change("q(`本机用屏 · `+k(te.value),1),K(I(_0),{size:15})])]))",
       "q(`本机用屏 · `+k(te.value),1),K(I(_0),{size:15})]),G(`button`,{class:`monitor-toggle`,onClick:()=>_e(`active`,!m.value.active)},k(m.value.active?`停止监测`:`开始监测`),1)]))")
change("仅在前台采样，切到后台自动停止。原始数据不保存。","前台监测同时统计本应用点击和滑动。切后台即停止，只有主动采集才保存片段。")
change("按本机最近 500 条记录统计。手表与识别模型尚未接入。","按本机最近 500 条记录统计。模型实验不写入行为记录。")
change("本机只显示手机采样、授权后的用屏时长及手动记录。切换会停止监测。","手势卡片仅统计知微内操作。跨应用监测需单独开启，用屏需另行授权。切换会停止监测。")
(root/'assets/public/assets'/name).write_text(source,encoding='utf8')
