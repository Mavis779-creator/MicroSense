# 数据源核查与使用边界

本文件记录 2026-12-17 对用户提供数据文件的实际检查结果，以及适配器的设计依据。

## ADAM-Sense

来源：`6g6pxwjj48-1.zip`，Mendeley Data，DOI `10.17632/6g6pxwjj48.1`，页面标注 CC BY 4.0。

压缩包含：

- `anxiety_dataset.csv`
- `readme.txt`
- `Dataset_documentation v2.0.pdf`

CSV 实测：

- 709,582 条数据行、26 列；说明文本写 709,583，差 1。
- 10 位实际参与者，编号不连续：2、3、5、6、7、8、10、14、15、16。
- 11 类均有 110 个 participant-label 组合。
- 文档称腕部 IMU 与口袋手机采样率均为 50 Hz，每项约两分钟。
- 腕部设备为研究型 SparkFun 9DoF Razor IMU，用来模拟手表；并非消费手表。
- 腕部数据包含三轴加速度、三轴角速度、三轴磁场；本框架初始只取前六通道。
- `GPS1_p/GPS2_p` 各有缺失，但属于口袋手机支路，本适配器不使用。
- 原始行中检出 74,952 条完全重复行。不能不加判断地全部删除：静止或固定姿态可能产生真实重复采样，也可能确有拼接重复，应在正式实验前按原始论文协议分析。
- 适配器按“参与者 + 标签”的连续运行段得到 121 段；这是依据当前 CSV 行序重建的工程分段，不是官方提供的独立录制 ID。

适配器限制：不读 `*_p` 字段、`PocketDev`、`WristDev`、GPS。它们可用于研究域偏移，但不应偷偷进入仅有手表的部署模型。

## StresSense

来源：`StresSense Dataset for Stress and Boredom-Displaying Activities.zip`，Mendeley Data v1，DOI `10.17632/2dn3hpbm5m.1`，页面标注 CC BY 4.0。

压缩包实测只有一个 CSV：`stresSense.csv`，没有 README 或采集协议。

CSV 实测：

- 495,446 条数据行、12 列：`TimeStamp, Ax, Ay, Az, Gx, Gy, Gz, Mx, My, Mz, User, Activity`。
- 37 位参与者总体；每类覆盖不同：Eating 37、Staying_Still 35、Face_Touch 30、Nail_Biting 27、Smoking 18。
- 五类记录数：Staying_Still 120,063、Nail_Biting 111,189、Smoking 94,586、Eating 85,188、Face_Touch 84,420。
- 完全重复行：2,644。
- `TimeStamp` 在该 CSV 中仅剩 10 个不同值，呈科学计数法截断；不能用它恢复逐样本采样时刻。
- 原文件按活动形成大块排列，适配器以“参与者 + 标签”的连续段重建 147 个段。
- CSV 缺少设备、单位、坐标轴、佩戴位置、采样率与同步协议。Mendeley 页面将其描述为腕部位置的智能手机数据；不能把它当成已确认的智能手表数据。

适配器行为：

- 原始数据值不改写，不依赖被截断的 `TimeStamp`。
- `audit["timestamp_reliable"]` 会为 false。
- 训练 CLI 在无显式 `--sampling-rate` 时拒绝为它切窗，防止把未知采样率伪装成事实。
- 使用 `--sampling-rate 50` 等于是研究者主动作假设，应在报告中披露并做敏感性分析。

## 本版未接入的数据源

- **Vibration and IMU Sensing Human Activity Dataset**：可用于后续预训练探索，但有地面/桌面基础设施振动通道，手表无法获得；且不同采样率与域差异需要专门适配，本版不夸称已支持。
- **CMI Detect Behavior with Sensor Data**：相关研究使用 Helios 腕戴设备的多模态信息，不仅是六轴 IMU；许可、规则与纯 IMU 子集尚待核查，不作为本版主训练源。
- **OPPO 真机数据**：尚不存在于本交付中，需要专门采集协议。

## 最小正式实验建议

1. 以 ADAM-Sense 做首轮参与者分组基线。
2. 保存每次运行的标准化参数、拆分名单、随机种子与代码版本。
3. StresSense只作外部压力测试，任何采样率假设都显式披露。
4. 目标手表补采同设备正样本与困难负样本，再报告设备内验证。

