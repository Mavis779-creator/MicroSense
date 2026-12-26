# 知微 MicroSense

面向 Android 手机与手表的日常腕部活动管理应用。手表感知持续微动和重复动作，手机帮助用户回看提醒、确认短休、校准个人习惯。当前为 **v1.9 测试版**，面向 OPPO 生态开发，具体机型兼容性尚未实测。

## 开发版 v1.9.1 · 每日觉察

从今天、记录或改善进入每日觉察，按日期复核候选，关联或独立记录心情。只有本人确认的事件进入小时分布和场景组合。心情与备注仅保存在本机，支持单条删除和清空。详见[功能和数据说明](docs/daily-insights.md)。运行 node tests/daily-insights.test.js 检查统计逻辑（在 android 目录）。

## 下载 v1.9 体验版（不含每日觉察）

**[手机 APK](https://github.com/Mavis779-creator/MicroSense/releases/download/v1.9/MicroSense-1.9.apk)　[手表 APK](https://github.com/Mavis779-creator/MicroSense/releases/download/v1.9/MicroSense-Watch-1.9.apk)　[Release 页面](https://github.com/Mavis779-creator/MicroSense/releases/tag/v1.9)**

[安装、课堂演示与常见问题](INSTALL.md)　Android 9 起。没有手表时只下载手机端即可。打开「今天」完成一次 60 秒短休，在「记录」和「改善」查看结果。私有仓库需登录有权限的 GitHub 账号。

[双端安装指南](android/README.md) · [模型验证](android/模型验证-1.9.md) · [配对数据格式](android/配对数据集-1.9.md) · [电脑演示](DEMO.md)

| 今天 | 记录 | 改善 | 分级干预 |
|---|---|---|---|
| ![今日负荷](docs/screens/phone.png) | ![候选反馈](docs/screens/trace16.png) | ![成长森林](docs/screens/grove13.png) | ![提醒设置](docs/screens/rules.png) |

首页截自 Android 模拟器，其他三图展示同版手机前端的测试数据。

## 第一次使用

- **只有手机**　打开「今天」，选择一分钟短休，完成后确认，在「记录」核对事件。用屏统计按需授权。坐姿检测需固定手机并建立个人参照，连续三次同类偏离才提示。仅评估相对镜头位置。
- **接入手表**　使用能安装 Android APK、支持加速度计、陀螺仪和佩戴检测的手表。先完成系统蓝牙配对，再在两端互选设备，授权附近设备和通知，在手表开始标准监测。佩戴状态未知时不主动提醒。
- **习惯觉察**　通过前置镜头定位指尖和嘴部，检查建议片段后确认实际行为。建议采集自然目标动作以及喝水、摸脸、托腮和静坐对照。无表可试用定位，不能生成腕部模板。疑似咬指甲只记录候选，自动震动尚未开放。

## 腕部提醒怎样工作

以连续写字为例，手表根据持续微动和朝向相近的时间判断，不需要手动开启写字计时器。只有静止证据时最多提醒一级。下表为可调测试预设，不是医学标准。

| 场景 | 15 分钟换姿势 | 25 分钟短休 | 35 分钟暂停 |
|---|---|---|---|
| 日常 | 轻震一次 | 手表短休卡 | 手机训练 |
| 学习 | 轻震一次 | 轻震两次 | 手表短休卡 |
| 会议 | 静默 | 静默 | 轻震一次 |
| 休闲 | 轻震一次 | 手机卡片 | 手机训练 |
| 勿扰 | 静默 | 静默 | 静默 |

在「我的 → 分级干预」修改时间和形式。可延后 5 分钟或确认 60 秒短休。有效休息后连续计时重置。临时场景结束后按当前日程恢复。断线期间新设置等待下次同步，补传历史不追发过期提醒。

成长森林奖励短休、练习、校准和复盘。每棵树需要 100 成长值和至少 7 个有效日。零事件本身不奖励。

## 从源码构建双端 APK

Windows 环境准备 Python 3.10+、JDK 21 或 25、Android SDK Platform 35 和 Build Tools 35.0.0。确保 python、java、javac、keytool 在 PATH 中。项目使用自带构建脚本，无需 Gradle。以下命令从仓库根目录执行，SDK 安装位置不同请修改第一行。

~~~powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
Set-Location android
python build.py test
python build.py
python build.py watch
~~~

| 目标 | 文件路径（相对仓库根目录） | 包名 |
|---|---|---|
| 手机 | android/build/MicroSense-1.9.1.apk | cn.microsense.lab |
| 手表 | android/build/watch/MicroSense-Watch-1.9.1.apk | cn.microsense.wrist |

最低 Android 9。分别将两个文件安装在对应设备。首次构建在本机生成测试签名，两端请在同一构建目录打包。仓库不包含原签名，重建包可能无法覆盖旧版，请先备份数据。模拟器能验证安装与页面流程，不能代替实表蓝牙、息屏续航和离腕测试。

## 测试与复现

在 android 目录继续执行。Robolectric 首次下载需要网络。界面测试需要 Node.js、Chrome 和 Playwright。配对数据分析另需 NumPy 和 scikit-learn。

~~~powershell
python tests/fetch_robo.py
python build.py robo
npm install --no-save --package-lock=false playwright
node tests/mobile.cjs
node tests/life.cjs
python -m pip install numpy scikit-learn
python tests/test_paired19.py
~~~

v1.9 发布时通过 104 项 Android 测试和两套前端交互测试。首次演示建议核对短休入账、未连接状态、时间轴反馈及会议静默。更换设备后重新校准，检查手表实际佩戴状态及最后同步时间。

## 模型与数据

每个三秒窗口包含 150 个六轴采样点。主窗结合一秒偏移补扫，比较个人目标和负样本，再结合两套轻量时序网络、朝向与微动判据，合并连续命中。训练实现见 [train19.py](android/train19.py)，端侧判断见 [Temporal.java](android/src/cn/microsense/lab/Temporal.java) 和 [WristModel.java](android/src/cn/microsense/lab/WristModel.java)。

| 三秒开发回放 | 目标命中 | 负片触发 | 召回率 |
|---|---:|---:|---:|
| StresSense 个人校准后 | 282/307 | 1/1025 | 91.86% |
| ADAM-Sense 按人分组 | 79/290 | 0/3238 | 27.24% |
| WISDM 日常动作 | 无目标 | 0/17513 | 不适用 |

长记录切片与自然短事件有差异。规则开发中查看过回放结果，不能视作独立盲测。ADAM-Sense 仍有 211 段漏检。完整复现需要自行按[验证记录](android/模型验证-1.9.md)准备原始数据及中间文件，编译应用无需重新训练。

**融合复核**　在「我的 → 配对采集」自愿开启。腕部和视觉距离按 55% 和 45% 加权，同一人同侧四类对照各需两段，再查询新片段。遮挡、同步质量不足或类别相似时暂不判断。详见 [Fusion.java](android/src/cn/microsense/lab/Fusion.java)。SmartFallMM 和 UTD-MHAD 只用于普通动作对照，无法证明咬指甲识别效果。

## 代码导航

| 位置 | 内容 |
|---|---|
| [android/src](android/src/cn/microsense/lab) | 原生服务、蓝牙同步、佩戴与腕部识别、镜头定位 |
| [android/assets/public](android/assets/public) | 手机应用实际加载的界面、卡片与成长森林 |
| [android/watch](android/watch) | 手表应用清单和资源，Java 实现与手机共用源码目录 |
| [android/tests](android/tests) | 逻辑测试、模拟环境测试、回放和界面测试 |
| [backend](backend) / [frontend](frontend) / [model](model) | 早期电脑端演示与模型实验，双端日常运行无需启动电脑服务 |

## 隐私与第三方资料

相机仅在用户主动开启时使用，配对采集保存关键点、动作标签和六轴数据，不保存原视频。导出的 JSONL 未加密，应在参与者知情同意下本地保管，勿提交到仓库。应用无法诊断腕部劳损。

- 数据来源：[ADAM-Sense](https://doi.org/10.17632/6g6pxwjj48.1)、[StresSense](https://data.mendeley.com/datasets/2dn3hpbm5m/1)、[WISDM](https://archive.ics.uci.edu/dataset/507/wisdm+smartphone+and+smartwatch+activity+and+biometrics+dataset)、[SmartFallMM](https://github.com/txst-cs-smartfall/SmartFallMM-Dataset)、[UTD-MHAD](https://personal.utdallas.edu/~kehtar/UTD-MHAD.html)。
- 设计参考：[WatchGuardian](https://arxiv.org/abs/2502.05783) 与 [JITAI](https://pubmed.ncbi.nlm.nih.gov/27663578/)。论文指标不代表本项目实测结果。
- 视觉组件及许可见 [android/vision](android/vision)。使用第三方数据和模型前请核对各自的许可条件。
