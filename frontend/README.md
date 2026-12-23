# 知微 MicroSense

## 离线查看

解压后用 Edge 或 Chrome 打开根目录中的 MicroSense.html。该文件已包含全部功能演示、脚本、样式和插画，无需安装或启动服务。目录中的 index.html 是开发入口，dist/index.html 需通过 Web 服务器访问。

选择「我的」→「手表端预览」切换手表界面。离线版使用示例数据，不会调用后端。如果浏览器不允许访问本地存储，本次操作仅在此页面打开期间有效。请在浏览器允许打开本地 HTML 文件的设备上使用。

## 二次开发

首次开发前运行 npm ci。修改代码后可通过 npm run build:offline 重新导出 output/MicroSense.html。此命令始终生成离线演示，不受在线模式开关影响。

Vue 3 + Vite。Node 22.12+，执行 npm ci 和 npm run dev，访问 http://localhost:5173/ 。手表预览路径 /#watch 。npm run build 输出 dist，使用 HTTP 静态服务器部署。

默认是单日固定示例，图形用于演示，日期随浏览器。反馈、个人动作标注、任务和偏好保存在当前浏览器 localStorage.ms，不自动跨日归档。我的页面可清除或恢复示例。摄像头默认关闭。网页不申请系统权限，不采集传感器数据，不训练模型，不提供医学判断。手表为网页预览。

## 约定接口（待后端实现）
在 .env.local 写 VITE_LIVE=true 后重启。开发代理将 /api 和 /ws 转给本机 8000，修改 vite.config.js 可变更地址。生产环境需同源反代和鉴权。
- GET /api/state 返回完整 JSON，结构见 data.js 的 demo。minutes 是今日监测分钟数，connected 表示手表连接，active 表示监测状态，modules 依次为手机、手表、习惯动作、摄像头，goal 为每日目标。
- periods 按今日、近7日、近30日排列。每项依次为交互事件每分钟次数、最长连续操作分钟、用屏分钟、低活动段数、平均休息间隔分钟、响应率百分数、分时或逐日频率数组。
- events 为今日倒序数组，单条为 [时间,事件名,状态]。状态包括疑似、已确认、已排除、提醒、识别、已完成、已跳过、已标注。samples 是动作名称数组。
- POST /api/state 请求体为 {action,payload}，成功返回更新后的完整状态。set 传 {key,value}，仅允许更新 connected、active、modules、goal。record 传 {name,status}。feedback 传 {index,event,status}，服务端需检查原事件匹配，冲突返回 409。sample 传动作名称，clear 传 null。
- WebSocket /ws/events 推送完整状态 JSON。设备接入、授权撤销、识别、统计、跨日归档及提醒策略需由原生端或后端处理。接入真实用户前需完善身份认证、事件唯一 ID 和断线恢复。
