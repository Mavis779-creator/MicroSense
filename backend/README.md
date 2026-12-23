# MicroSense 本机集成后端

后端只使用 Python 标准库实现 HTTP 与 WebSocket；模型推理复用同包的 `model/`。默认只监听 `127.0.0.1:8000`，面向本机展示与联调，不是生产公网服务。

## 启动

最简单的方式是回到整合包根目录双击 `start_demo.bat`。它启动后端并用默认浏览器打开：

```text
http://127.0.0.1:8000/
```

命令行方式：

```powershell
cd <解压目录>\MicroSense
python -m backend.microsense_backend --open-browser
```

停止服务按 `Ctrl+C`。运行数据默认写到 `runtime_data/`。

## 前端兼容接口

| 方法 | 路径 | 作用 |
|---|---|---|
| GET | `/api/state` | 返回完整公开状态，字段与 `frontend/data.js` 的 `demo` 相同，并增加 `mode:"simulated"` |
| POST | `/api/state` | 请求体 `{action,payload}`，支持 `set/record/feedback/sample/clear` |
| WS | `/ws/events` | 连接时发送完整状态，之后每次事件/设置变化推送完整状态 |

`POST /api/state` 约束：

- `set`：`payload={key,value}`，只允许 `connected/active/modules/goal`。
- `record`：`payload={name,status}`。
- `feedback`：`payload={index,event,status}`。服务端比较当前事件三元组，事件已移动或被其他人确认时返回 HTTP 409。
- `sample`：`payload` 是动作名称；追加到 `samples` 并记录“已标注”。
- `clear`：重置为新的仿真实例并恢复默认阈值。

## 扩展接口

| 方法 | 路径 | 作用 |
|---|---|---|
| GET | `/api/health` | 仿真线程、WebSocket 数、模型、硬件占位状态 |
| GET | `/api/thresholds` | 当前个人阈值、基础阈值与确认/误报统计 |
| POST | `/api/thresholds/reset` | 恢复 0.50 阈值 |
| GET | `/api/hardware` | 真实 OPPO/Android 桥的不可用占位说明 |
| POST | `/api/simulation/trigger` | 手动注入仿真“咬指甲”事件，body 可为 `{label,confidence}` |
| POST | `/api/model/infer` | body `{window:[[Ax,Ay,Az,Gx,Gy,Gz], ...150行]}`，调用捆绑的模型 checkpoint |

模型推理接口使用内置 **合成数据冒烟 checkpoint**，响应会带 `demo_checkpoint:true` 和警告。它用来证明 JSON→模型→概率接口有效，不能把其结果当成真实手势或咬指甲识别效果。

## 仿真闭环

默认后台线程每 0.20 秒前进一个模拟窗口：

1. `ScriptedSensorSource` 给出预先设计的预测分布（不是实际传感器波形）。
2. 分布写入 `ScriptedClassifierModel`，经过真实的 `RealtimeDetector`。
3. 达到门控、类别阈值并连续确认 3 窗，才产生疑似“咬指甲”。
4. 事件写入状态并通过 WebSocket 推送到 Vue。
5. 用户点击“误报排除”，`FeedbackCalibrator` 提高该类阈值并保存。
6. 用户点击“确认动作”，连续确认正确后缓慢放宽阈值，但不低于 0.50。

仿真冷却时间默认 12 秒且窗口被加速，方便短时间看到重复演示；模型库的生产参考默认仍是 300 秒。状态与健康检查始终明确标记 `mode:"simulated"`。

## 替代实现

- `sources.ScriptedSensorSource`：当前默认工作，驱动完整 UI 演示。
- `sources.CsvReplaySource`：已实现，可从 ADAM-Sense、StresSense 或自定义 CSV/ZIP 按行回放腕部六通道，支持重叠窗口，但本版没有把它伪装成实时真机数据。
- `sources.HardwareBridgeStub`：真实设备接口占位。`connect/read_sample` 明确不可用，不返回虚假硬件读数。

CSV 回放示例：

```python
from backend.microsense_backend.sources import CsvReplaySource

source = CsvReplaySource(r"D:\路径\6g6pxwjj48-1.zip")
for index, window in enumerate(
    source.iter_windows(window_size=150, hop_size=25, max_windows=3)
):
    print(index, window.shape)
```

## 模型如何真正接管仿真源

未来应使用 ADAM-Sense 或真机数据正式训练 `model/` 中的 Habit/Motion 模型，把 checkpoint 路径通过 `--checkpoint` 或 `MICROSENSE_CHECKPOINT` 对应参数传入，并将 `RealtimeDetector` 输入从脚本概率换成连续六轴原始样本。当前固定完成的是模型库、JSON 窗口推理端点、接口与状态闭环，不是把合成 checkpoint 当成生产模型。

## 数据持久化

- `runtime_data/state_demo.json`：事件、任务、偏好、样本标注。
- `runtime_data/thresholds_demo.json`：用户反馈后的阈值。
- 不保存原始传感器流或摄像头画面。
- `clear` 动作会生成新的仿真初始状态；也可以停止服务后删除 `runtime_data/`。

## 测试

```powershell
$env:PYTHONPATH = "backend"
python -B -m unittest discover -s backend/tests -v
```

测试覆盖状态契约、409 冲突、JSON 持久化、实际 `RealtimeDetector` 仿真触发、误报阈值校准、CSV 重叠窗口、模型窗口推理、静态前端、HTTP API 和真实 WebSocket 握手/广播。

