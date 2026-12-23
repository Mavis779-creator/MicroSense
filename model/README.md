# 知微 MicroSense · 模型框架 v0.1

这是依据《知微 MicroSense｜项目整体规划与技术研发方案》独立实现的**研究型机器学习工程**。它不包含参考压缩包中的 Vue 页面、图标、演示数据或构建产物，也不是对原型的换皮或复制。

目标是把规划中的模型部分落成可运行、可验证、可继续扩展的代码：

```text
ADAM-Sense / StresSense / 后续 OPPO 真机数据
                    │
          六通道腕部运动信号
     [Ax, Ay, Az, Gx, Gy, Gz]，50 Hz
                    │
       受试者隔离划分 → 仅训练集拟合标准化
                    │
           3 秒窗口 × 0.5 秒步长
                    │
        ┌───────────┴────────────┐
   MicroSense-Motion       MicroSense-Habit
   手部操作五类/扩展类别     活动门控 + 细粒度行为分类
   可选事件分支接口          nail_biting / face_touch / eating ...
        └───────────┬────────────┘
                    │
      置信度与门控 → 连续确认 → 冷却时间
                    │
        个性化阈值校准（仅调阈值，不改权重）
                    │
       Checkpoint / TorchScript / 后续 LiteRT
```

## 这份框架已经有什么

- **MicroSense-Motion**：轻量级因果 TCN，输入通道为加速度与陀螺仪六通道；输出操作活动类别。保留可选帧级事件头，但默认关闭，因为点击/滑动计数必须另有事件级标注，不能从类别标签凭空监督。
- **MicroSense-Habit**：共享时序编码器，加一个“是否有候选动作”的门控头和一个细粒度活动头。门控先压低静止/久坐等窗口，活动头再区分咬指甲、摸脸、进食、吸烟等相似动作。
- **真实数据适配器**：读取 ADAM-Sense ZIP/CSV 与 StresSense ZIP/CSV；只取腕部六通道，不把口袋手机和磁力计当成部署时必然可用的输入。
- **防泄漏训练流程**：按参与者划分训练/验证/测试；标准化参数只在训练参与者上拟合；窗口不跨参与者、活动或连续采集段。
- **可解释评估**：准确率、平衡准确率、宏 F1、逐类精确率/召回率/F1、混淆矩阵，以及目标行为相对其他类别的精确率、召回率、特异度和假阳性率。后台任务只给 MicroSense-Habit 计算门控指标。
- **端侧参考推理**：窗口推理、门控、连续窗口确认、冷却时间、阈值反馈校准；不依赖摄像头。
- **导出**：带标签、通道统计量和实验元数据的 `.pt` checkpoint，以及 CPU FP32 TorchScript 追踪文件。
- **可运行测试**：7 项回归测试覆盖训练拆分、窗口、两种模型训练、导出重载、流式触发、反馈校准，以及本机存在真实数据时的字段审计。

## 明确没有宣称什么

1. 压缩包不包含公开数据、个人数据或已训练的实机模型。
2. 合成波形上的 **100% 准确率只表示代码跑通，没有科研意义**。真实性能必须在 ADAM-Sense、StresSense 与目标 OPPO 数据上训练和验证。
3. 当前评估是离线窗口级结果；不能自动等同于“每小时误报次数”、真实点击次数或长期干预效果。
4. TorchScript 导出成功不等于 OPPO 手表已经能采集、运行或震动。手表型号、后台采集、系统权限、推理位置、延迟和功耗仍需真机验收。
5. `int8_weight_bytes_theoretical` 只是参数量理论值，不是已完成的 INT8 量化产物。
6. 本项目不是医疗器械，不输出焦虑、腕管综合征或损伤诊断；腕部不适只能由用户自报。

## 安装

要求 Python 3.10+。本次验证环境为 Windows、Python 3.14、PyTorch 2.12.1 CPU、NumPy 2.5.1、pandas 3.0.3、scikit-learn 1.9.0。

```powershell
cd outputs\MicroSense_Model_Framework
python -m venv .venv
.\.venv\Scripts\Activate.ps1
python -m pip install -e .
```

不安装、只在本工程目录运行也可以：

```powershell
$env:PYTHONPATH = "src"
python -m microsense.cli --help
```

## 快速验证

下面命令使用合成数据检查完整链路，不会下载或伪称真实实验结果：

```powershell
python -m microsense.cli train `
  --task habit --dataset synthetic `
  --epochs 8 --batch-size 64 `
  --output artifacts/habit_smoke.pt `
  --torchscript artifacts/habit_smoke.torchscript.pt `
  --report artifacts/habit_smoke.json

python -m microsense.cli train `
  --task motion --dataset synthetic `
  --epochs 8 --batch-size 64 `
  --output artifacts/motion_smoke.pt `
  --torchscript artifacts/motion_smoke.torchscript.pt
```

## 审计真实数据

```powershell
python -m microsense.cli audit --dataset adam `
  --source "D:\路径\6g6pxwjj48-1.zip" `
  --output artifacts/adam_audit.json

python -m microsense.cli audit --dataset stres `
  --source "D:\路径\StresSense Dataset for Stress and Boredom-Displaying Activities.zip" `
  --output artifacts/stres_audit.json
```

适配器不会修改源 ZIP。`audit` 会输出样本数、标签、参与者覆盖、重复行、缺失行、连续段及数据质量提示。

## 用公开数据训练基准

推荐先验证习惯动作模型，因为公开数据与“咬指甲 vs 相似动作”的目标最接近：

```powershell
python -m microsense.cli train `
  --task habit --dataset adam `
  --source "D:\路径\6g6pxwjj48-1.zip" `
  --epochs 12 --batch-size 64 --threads 4 `
  --output artifacts/habit_adam.pt `
  --torchscript artifacts/habit_adam.torchscript.pt `
  --report artifacts/habit_adam_report.json
```

ADAM-Sense 的腕部 IMU 在说明文档中为 50 Hz。适配器会建立 6 个腕部通道、11 类动态标签；不会把 `GPS*_p` 或口袋手机通道喂给模型。

StresSense 原始 CSV 的时间戳已损失精度。适配器**不会偷偷用坏时间戳切窗**，必须由研究者显式给出采样率假设：

```powershell
python -m microsense.cli train `
  --task habit --dataset stres `
  --source "D:\路径\StresSense Dataset for Stress and Boredom-Displaying Activities.zip" `
  --sampling-rate 50 `
  --epochs 12 --batch-size 64 --threads 4 `
  --output artifacts/habit_stres.pt `
  --report artifacts/habit_stres_report.json
```

这里的 `50 Hz` 是示例性显式假设，不是已从该 CSV 时间戳证实的采样率。正式实验应优先联系数据作者或查阅原始论文确认；不确定时仅把 StresSense当作外部压力测试，而不是精确计时依据。

查看训练后的结构：

```powershell
python -m microsense.cli info artifacts/habit_adam.pt
```

## 作为库调用

```python
from microsense.export import load_checkpoint
from microsense.inference import RealtimeDetector

payload = load_checkpoint("artifacts/habit_smoke.pt")
detector = RealtimeDetector(
    payload["model"],
    payload["labels"],
    payload["spec_object"],
    payload["channel_mean"],
    payload["channel_std"],
    gate_threshold=0.50,
    class_thresholds={label: 0.50 for label in payload["labels"]},
    alert_labels=("nail_biting",),
    required_consecutive=3,
    cooldown_seconds=300,
)

# 每次送入一条已对齐到训练坐标系的六轴原始样本。
result = detector.push_sample([ax, ay, az, gx, gy, gz])
if result is not None:
    decision, trigger = result
    print(decision.to_dict())
    if trigger is not None:
        print("触发干预：", trigger.to_dict())
```

这些阈值、连续确认数和五分钟冷却只是可配置起点，必须用验证参与者和真机数据标定，不能当作最优参数。

## 反馈校准

```python
from microsense.inference import FeedbackCalibrator

calibrator = FeedbackCalibrator.fresh(labels, base_threshold=0.50)
calibrator.record(
    "nail_biting",
    "false_positive",
    predicted_confidence=decision.confidence,
)
detector.set_class_threshold("nail_biting", calibrator.threshold_for("nail_biting"))
calibrator.save("artifacts/user_thresholds.json")
```

用户明确反馈“误报”会提高该类的启动阈值；连续正确确认只把阈值缓慢放宽回基础值，不会低于基础阈值。“无法判断”不改变阈值。此机制是保守的决策校准，不是在线训练，也不把未确认输出当作真实标签。

## 目录

```text
src/microsense/
├── config.py                 输入规格与模型配置
├── labels.py                 标签规范化、中性类与易混动作
├── data/
│   ├── adapters.py           ADAM-Sense / StresSense
│   ├── preprocessing.py      参与者隔离、标准化、重采样
│   ├── windowing.py          连续段内滑窗
│   └── synthetic.py          仅用于冒烟测试的波形
├── models/
│   ├── blocks.py             因果卷积与残差块
│   ├── motion.py             MicroSense-Motion
│   └── habit.py              MicroSense-Habit
├── training/
│   ├── engine.py             训练、选模、评测
│   └── metrics.py            逐类与目标-误报指标
├── inference/
│   ├── streaming.py          门控、平滑、冷却
│   └── feedback.py           阈值校准
├── export.py                 checkpoint / TorchScript / 体积核算
└── cli.py                    命令行入口
```

设计说明见 [docs/TECHNICAL_DESIGN.md](docs/TECHNICAL_DESIGN.md)，真实数据核查见 [docs/DATA_AUDIT.md](docs/DATA_AUDIT.md)，本次实际运行结果见 [docs/VALIDATION.md](docs/VALIDATION.md)。

## 运行测试

```powershell
$env:PYTHONPATH = "src"
python -m unittest discover -s tests -v
```

如本机有公开数据 ZIP，可额外设置 `MICROSENSE_ADAM_ZIP`、`MICROSENSE_STRESSENSE_ZIP` 后运行同一测试命令；未设置时这两项会跳过，其余测试仍运行。

## 建议的真实实验顺序

1. ADAM-Sense 上做参与者分组基线，先评估咬指甲对其余十类及咬指甲 vs 摸脸/吸烟/敲指等易混动作。
2. 以参与者为单位报告均值、标准差、宏 F1 与假阳性率，不只报总体准确率。
3. 单独探索 ADAM-Sense → StresSense 的跨数据源测试；先把时间戳限制写入报告。
4. 在目标 OPPO 上补采正常摸脸、托腮、喝水、进食、扶眼镜、擦嘴、整理头发、手放嘴边思考等负样本。
5. 手机日志或测试应用与手表 IMU 同步后，再启用事件分支研究和代理操作活跃度指标。
6. 最后做真机延迟、后台存活、内存、功耗与提醒可用性验收。

