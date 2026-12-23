# 知微 MicroSense 1.9

[手机与 Android 手表的安装、复测和构建](android/README.md) · [个人校准与模型验证](android/模型验证-1.9.md)

腕部自动识别在手表本地运行，手机接收分日汇总。OPPO 机型兼容性待实测。下方内容为原电脑端演示工程说明。

## 原完整整合演示版 v0.2

这一个压缩包已经包含三部分：

1. 你提供的 **Vue 前端原型**及其原有离线页面；
2. 上一轮独立编写的 **MicroSense 模型工程**；
3. 本轮新增的 **本机后端、实时仿真、反馈校准、持久化和一键启动脚本**。

解压后不需要把多个压缩包再搬到一起。

## 最快打开方式

### 完整在线联动演示

双击根目录：

```text
start_demo.bat
```

脚本会启动本机后端并打开默认浏览器：

```text
http://127.0.0.1:8000/
```

页面右上角显示 **“在线联动·仿真”**，表示当前使用仿真数据源，不是真实手表。首次打开后约 1 秒左右会出现第一个“咬指甲”疑似事件，随后可点通知图标测试：

```text
模型触发 → 前端疑似事件 → 确认动作/误报排除 → 阈值校准 → 状态持久化
```

首次运行环境依赖沿用本机 Python/PyTorch。换到其他机器先执行：

```powershell
python -m pip install -r model\requirements.txt
```

后端本身只用 Python 标准库，不需要 FastAPI、Node 或 npm 即可运行完整在线页面。前端 `dist-live` 已预先构建，Node 只在未来修改 Vue 源码并重新构建时使用。

### 原来的离线演示

双击：

```text
open_offline_demo.bat
```

或直接打开 `frontend/MicroSense.html`。这是对方原压缩包自带的单文件演示，不依赖后端，仍是浏览器本地示例数据。

## 整合包内容

```text
MicroSense/
├── start_demo.bat                 一键启动完整仿真闭环
├── open_offline_demo.bat          打开对方原来的离线页面
├── run_demo.ps1                   PowerShell 可选启动参数
├── frontend/
│   ├── App.vue, data.js, style.css, package.json ...
│   ├── MicroSense.html            原离线可点开页面
│   ├── dist/                      原离线构建
│   └── dist-live/                 新构建的在线联动页面
├── backend/
│   ├── microsense_backend/
│   │   ├── state.py               API 状态机、409 检查、JSON 持久化
│   │   ├── service.py             仿真线程、实时检测、反馈校准
│   │   ├── sources.py             仿真源、CSV 回放、硬件占位
│   │   ├── model_runtime.py       JSON 窗口 → PyTorch 模型
│   │   ├── hub.py                 WebSocket 广播
│   │   └── server.py              HTTP + WebSocket + 静态页面
│   └── tests/                     后端集成测试
├── model/
│   ├── src/microsense/            Motion/Habit 模型工程
│   ├── tests/                     模型回归测试
│   ├── docs/                      技术、数据和验证记录
│   └── artifacts/
│       ├── habit_smoke.pt         合成数据冒烟 checkpoint（非正式模型）
│       ├── habit_smoke.torchscript.pt
│       └── habit_smoke_report.json
└── runtime_data/                  首次运行后自动生成，不随包分发
```

前端原有功能全部保留；整合时只改了源码中的两处提示，使在线模式显示“在线联动·仿真”，并把个人动作训练提示明确为“仿真/回放采样，不连接真实手表”。原 `MicroSense.html` 与 `dist/` 未替换，仍可独立打开。

## 现在真正实现了什么

| 功能 | 状态 | 说明 |
|---|---|---|
| Vue 页面对接后端 | 已实现 | 预设 `VITE_LIVE=true` 的构建连接同源 `/api/state`、`/ws/events` |
| 全部前端状态动作 | 已实现 | `set/record/feedback/sample/clear`，含参数验证和 409 冲突 |
| WebSocket 实时推送 | 已实现 | 纯标准库 RFC 6455 握手/文本帧；连接即发送快照，变化即广播 |
| 脚本仿真传感器源 | 已实现 | 每 0.2 秒推进一个加速窗口，确定性产生咬指甲/易混动作/静止模式 |
| 门控 + 连续确认 + 冷却 | 已实现 | 复用 `RealtimeDetector`，3 个连续被接受窗口；仿真冷却 12 秒 |
| 误报/确认反馈 | 已实现 | 误报提高该类阈值；连续确认正确缓慢回落但不低于基础阈值 |
| 阈值档案持久化 | 已实现 | `runtime_data/thresholds_demo.json` |
| 事件/偏好持久化 | 已实现 | `runtime_data/state_demo.json`，重启后保留 |
| 手动注入疑似事件 | 已实现 | `POST /api/simulation/trigger`，便于调试界面 |
| 六轴窗口模型推理 API | 已实现 | `POST /api/model/infer`，内置 checkpoint 仅合成冒烟用途 |
| CSV 回放工具 | 已实现 | 可读 ADAM-Sense、StresSense、自定义 CSV/ZIP 并产生重叠窗口 |
| 硬件采集占位 | 已实现 | `HardwareBridgeStub` 明确报告不可用，不伪造 OPPO 连接 |
| 手机统计仿真 | 已实现 | 首页/分析页使用明确属于仿真的周期统计，不宣称真实手机统计 |
| 原离线页面 | 保留 | `frontend/MicroSense.html` 仍可单击打开 |
| 生产认证/公网部署 | 未实现 | 仅绑定本机回环地址，单演示用户，不应直接暴露公网 |
| 真实 OPPO 采集、量化、功耗 | 未实现 | 留待硬件与正式模型阶段 |

## 完整数据流

```text
ScriptedSensorSource（当前替代真实传感器）
          │ 加速脚本观测
          ▼
ScriptedClassifierModel → RealtimeDetector（门控/阈值/连续确认/冷却）
          │ Trigger
          ▼
MicroSenseService → StateStore(JSON) → EventHub(WebSocket) → Vue 页面
          ▲
          │ 用户确认/误报
FeedbackCalibrator（只调阈值） → thresholds_demo.json → 更新 Detector
```

另有一条独立的真实模型接口：

```text
JSON 六轴窗口 → Habit checkpoint → 概率排名/门控概率 → /api/model/infer 响应
```

内置 `habit_smoke.pt` 是用人为可分合成波形训练出的接口验证模型，响应会明确标记 `demo_checkpoint:true`。**不能用它宣称真实咬指甲识别准确率。**

## 手动检查 API

启动后可在另一个 PowerShell 窗口执行：

```powershell
Invoke-RestMethod http://127.0.0.1:8000/api/health | ConvertTo-Json -Depth 6
Invoke-RestMethod http://127.0.0.1:8000/api/state | ConvertTo-Json -Depth 6
Invoke-RestMethod http://127.0.0.1:8000/api/thresholds | ConvertTo-Json -Depth 6

Invoke-RestMethod -Method Post -Uri http://127.0.0.1:8000/api/simulation/trigger `
  -ContentType 'application/json' -Body '{"label":"nail_biting","confidence":0.92}'
```

模型推理示例：

```powershell
$window = @(1..150 | ForEach-Object { ,@(0.0,0.0,1.0,0.0,0.0,0.0) })
$body = @{ window = $window } | ConvertTo-Json -Depth 4 -Compress
Invoke-RestMethod -Method Post -Uri http://127.0.0.1:8000/api/model/infer `
  -ContentType 'application/json' -Body $body | ConvertTo-Json -Depth 6
```

## 可选启动参数

```powershell
.\run_demo.ps1 -Port 8001 -SimulationTick 0.3 -SimulationCooldown 15
.\run_demo.ps1 -NoSimulation
.\run_demo.ps1 -NoBrowser
```

`start_demo.bat` 使用默认 8000 端口。若端口占用，可使用 PowerShell 脚本换端口。

## 重置演示

- 页面“我的”里可清除状态；
- 或调用 `POST /api/thresholds/reset` 只恢复阈值；
- 停止服务后可删除 `runtime_data/`，下次启动重新生成仿真初始状态。

## 测试

```powershell
cd <解压目录>\MicroSense

$env:PYTHONPATH = "backend"
python -B -m unittest discover -s backend/tests -v

$env:PYTHONPATH = "model/src"
python -B -m unittest discover -s model/tests -v
```

后端测试会真实启动本机临时端口，覆盖 HTTP 静态页面、GET/POST 契约、WebSocket 握手与广播、409 冲突、持久化、仿真触发、误报阈值提高、模型推理和 CSV 回放。模型测试覆盖两套网络训练、导出、流式冷却与反馈校准；两个公开数据审计测试需设置 `MICROSENSE_ADAM_ZIP`、`MICROSENSE_STRESSENSE_ZIP`，没有设置时自动跳过。

## 以后替换为真实设备

硬件到位后不需要推翻前端和后端：

1. 实现 `HardwareBridgeStub` 对应的真实采集桥，按 50 Hz 提供六轴样本、设备状态与时间戳；
2. 用正式训练的 checkpoint 替换合成冒烟模型；
3. 用 Android 原生模块从系统授权接口产生统计型用屏/活动数据，替换仿真周期统计；
4. 如需离线上传动作文件，复用 `CsvReplaySource` 与 `ModelRuntime`；
5. 公网或多人使用前增加身份认证、每用户隔离、TLS、速率限制和正式数据库。

当前交付刻意不伪造真实设备、临床效果或正式模型性能；它已经实现的是**无需硬件的完整仿真闭环**和面向真实模型的稳定接入接口。

