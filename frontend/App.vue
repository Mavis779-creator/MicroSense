<script setup>
import { ref, computed, watch } from "vue";
import {
  House,
  ChartNoAxesColumn,
  Leaf,
  UserRound,
  Bell,
  CalendarDays,
  Watch,
  Smartphone,
  Hand,
  Timer,
  Armchair,
  ScanFace,
  ChevronRight,
  ArrowRight,
  Eye,
  PersonStanding,
  Flower2,
  ShieldCheck,
  Settings2,
  Trash2,
  X,
  Activity,
  Pause,
  Play,
  Clock3,
  Check,
  Radio,
} from "lucide-vue-next";
import { demo, live, request, connect } from "./data";
const nav = ["首页", "行为", "改善", "我的"],
  icons = [House, ChartNoAxesColumn, Leaf, UserRound];
const page = ref(location.hash === "#watch" ? 4 : 0),
  modal = ref(""),
  period = ref(0),
  filter = ref("全部"),
  metric = ref(0),
  err = ref(""),
  busy = ref(false);
const now = () => new Date();
const blank = () => ({
  ...demo,
  minutes: 0,
  active: false,
  connected: false,
  modules: [false, false, false, false],
  events: [],
  samples: [],
  periods: demo.periods.map((p) => [0, 0, 0, 0, 0, 0, p[6].map(() => 0)]),
});
const freshDemo = () => JSON.parse(JSON.stringify(demo));
const memoryOnly = "当前仅在本页保存更改，刷新或关闭后将丢失。";
function loadDemo() {
  try {
    const raw = localStorage.getItem("ms");
    if (raw === null) return freshDemo();
    const d = JSON.parse(raw);
    if (
      Number.isFinite(d?.minutes) &&
      Number.isInteger(d.goal) &&
      d.goal >= 1 &&
      d.goal <= 4 &&
      typeof d.active === "boolean" &&
      typeof d.connected === "boolean" &&
      Array.isArray(d.modules) &&
      d.modules.length === demo.modules.length &&
      d.modules.every((v) => typeof v === "boolean") &&
      Array.isArray(d.events) &&
      d.events.every(
        (e) =>
          Array.isArray(e) &&
          e.length === 3 &&
          e.every((v) => typeof v === "string"),
      ) &&
      Array.isArray(d.samples) &&
      d.samples.every((v) => typeof v === "string") &&
      Array.isArray(d.periods) &&
      d.periods.length === demo.periods.length &&
      d.periods.every(
        (p, i) =>
          Array.isArray(p) &&
          p.slice(0, 6).every(Number.isFinite) &&
          Array.isArray(p[6]) &&
          p[6].length === demo.periods[i][6].length &&
          p[6].every(Number.isFinite),
      )
    )
      return d;
    err.value = "本地记录不完整。" + memoryOnly;
  } catch {
    err.value = "无法读取本地记录。" + memoryOnly;
  }
  return freshDemo();
}
const s = ref(live ? blank() : loadDemo());
if (live)
  request()
    .then((d) => {
      s.value = d;
      connect(
        (d) => (s.value = d),
        (msg) => (err.value = msg),
      );
    })
    .catch(() => (err.value = "无法读取数据，请检查后端服务"));
else
  watch(
    s,
    (d) => {
      if (err.value) return;
      try {
        localStorage.setItem("ms", JSON.stringify(d));
      } catch {
        err.value = memoryOnly;
      }
    },
    { deep: true },
  );
const tasks = [
  [
    "手部放松",
    60,
    Hand,
    "松开双手，慢慢张开手指，再轻轻握拳。舒适地重复，感到不适时停止。",
  ],
  ["起身活动", 120, PersonStanding, "离开座椅，放松肩颈，在安全的地方慢走。"],
  ["用眼休息", 20, Eye, "暂时移开视线，看向约 6 米外的物体，自然眨眼。"],
  [
    "替代动作训练",
    60,
    Flower2,
    "有咬指甲的冲动时，将手掌平放在大腿上，放松手指并缓慢呼吸。",
  ],
];
const cards = [
  [
    "手部操作活跃度",
    Hand,
    "#00a68b",
    "次/分",
    "每分钟交互事件数，仅反映操作活跃度。",
  ],
  [
    "最长连续操作",
    Timer,
    "#5688ed",
    "分钟",
    "监测期间最长的一段连续操作时间。",
  ],
  [
    "用屏时长",
    Smartphone,
    "#916be2",
    "分钟",
    "所选时间范围内的累计亮屏使用时间。",
  ],
  ["低活动时段", Armchair, "#ea9642", "段", "检测到的持续低活动时段数量。"],
];
const lines = [
  [5, 9, 8, 19, 13, 16, 9, 14, 28, 19, 22, 16, 26, 23, 34],
  [5, 9, 15, 7, 11, 23, 15, 18, 11, 19, 28, 20, 26, 31, 25],
  [4, 7, 13, 10, 17, 22, 14, 20, 12, 15, 27, 21, 24, 33, 29],
  [6, 6, 15, 11, 19, 11, 12, 27, 22, 14, 18, 13, 24, 20, 27],
];
const stats = computed(
    () => s.value.periods[page.value === 1 ? period.value : 0],
  ),
  bars = computed(() => stats.value[6]);
const pending = computed(() => s.value.events.filter((e) => e[2] === "疑似")),
  done = computed(() => s.value.events.filter((e) => e[2] === "已完成").length);
const task = ref(0),
  left = ref(0),
  running = ref(false),
  chosen = ref("咬指甲"),
  selected = ref(null);
watch(period, () => (selected.value = null));
const recommended = computed(() =>
  tasks.findIndex(
    (t) => !s.value.events.some((e) => e[1] === t[0] && e[2] === "已完成"),
  ),
);
function go(i) {
  page.value = i;
  modal.value = "";
  filter.value = "全部";
  period.value = 0;
  location.hash = i === 4 ? "watch" : "";
  scrollTo(0, 0);
}
function openTask(i) {
  task.value = i;
  left.value = tasks[i][1];
  running.value = false;
  modal.value = "任务引导";
}
setInterval(() => {
  if (running.value && modal.value === "任务引导" && --left.value <= 0)
    running.value = false;
}, 1000);
async function change(action, payload, apply) {
  if (busy.value) return;
  busy.value = true;
  try {
    if (live) s.value = await request(action, payload);
    else apply();
    modal.value = "";
  } catch {
    err.value = "操作未保存，请检查服务后重试";
  } finally {
    busy.value = false;
  }
}
function log(name, status) {
  s.value.events.unshift([now().toTimeString().slice(0, 5), name, status]);
}
function record(name, status) {
  change("record", { name, status }, () => log(name, status));
}
function toggle(key, value) {
  change("set", { key, value }, () => (s.value[key] = value));
}
function feedback(e, status) {
  change(
    "feedback",
    { index: s.value.events.indexOf(e), event: e, status },
    () => (e[2] = status),
  );
}
function detail(i) {
  metric.value = i;
  modal.value = cards[i][0];
}
function sample() {
  change("sample", chosen.value, () => {
    s.value.samples.push(chosen.value);
    log(chosen.value, "已标注");
  });
}
const modes = [
  "手机交互统计",
  "手表运动感知",
  "习惯动作识别",
  "摄像头辅助识别",
];
</script>
<template>
  <header>
    <div class="wrap row">
      <div class="brand">
        <span><Activity :size="26" /></span>知微 <strong>MicroSense</strong>
      </div>
      <nav>
        <button
          v-for="(n, i) in nav"
          :class="{ active: page === i }"
          @click="go(i)"
        >
          <component :is="icons[i]" />{{ n }}
        </button>
      </nav>
      <div class="row tools">
        <small>{{ live ? "在线联动·仿真" : "演示模式" }}</small><button
          aria-label="通知"
          class="bell"
          @click="modal = '行为提醒'"
        >
          <Bell /><i v-if="pending.length" /></button
        ><button class="avatar" aria-label="我的" @click="go(3)">林</button>
      </div>
    </div>
  </header>
  <main class="wrap">
    <p v-if="err">{{ err }}</p>
    <div class="row title">
      <h1>
        {{ ["今日概览", "行为分析", "改善中心", "我的", "手表端预览"][page] }}
      </h1>
      <small
        ><CalendarDays :size="17" />{{
          now().toLocaleDateString("zh-CN", {
            month: "long",
            day: "numeric",
            weekday: "long",
          })
        }}</small
      >
    </div>
    <section v-if="page === 0" class="hero">
      <div class="flex">
        今日监测时长 <em><i />{{ s.active ? "监测中" : "已暂停" }}</em>
      </div>
      <div class="duration">
        {{ Math.floor(s.minutes / 60) }}<b>小时</b>{{ s.minutes % 60
        }}<b>分钟</b>
      </div>
      <div class="flex devices">
        <button @click="modal = '设备管理'">
          <Smartphone />手机{{ s.modules[0] ? "已连接" : "未启用" }}</button
        ><button @click="modal = '设备管理'">
          <Watch />手表{{ s.connected ? "已连接" : "未连接"
          }}<ChevronRight :size="15" />
        </button>
      </div>
    </section>
    <div v-if="page === 1" class="flex tabs">
      <button
        v-for="(x, i) in ['日', '周', '月']"
        :class="{ active: period === i }"
        @click="period = i"
      >
        {{ x }}
      </button>
    </div>
    <div class="cards" v-if="page < 2">
      <button
        v-for="([n, icon, c, u], i) in cards"
        :style="{ '--c': c }"
        @click="detail(i)"
      >
        <div class="flex">
          <span class="tile"><component :is="icon" /></span>{{ n }}
        </div>
        <div class="value">
          {{ i === 2 ? Math.floor(stats[i] / 60) : stats[i]
          }}<small>{{ i === 2 ? "小时" : u }}</small
          ><template v-if="i === 2"
            >{{ stats[i] % 60 }}<small>分钟</small></template
          >
        </div>
        <svg
          v-if="!live && stats[i] && !period"
          viewBox="0 0 210 42"
          preserveAspectRatio="none"
        >
          <defs>
            <linearGradient :id="'g' + i" x2="0" y2="1">
              <stop stop-color="currentColor" stop-opacity=".22" />
              <stop offset="1" stop-color="currentColor" stop-opacity="0" />
            </linearGradient>
          </defs>
          <path
            :d="
              'M0 42 L' +
              lines[i].map((v, k) => k * 15 + ',' + (39 - v)).join(' ') +
              ' V42Z'
            "
            :fill="'url(#g' + i + ')'"
          />
          <polyline
            :points="lines[i].map((v, k) => k * 15 + ',' + (39 - v)).join(' ')"
            fill="none"
            stroke="currentColor"
            stroke-width="2.4"
            stroke-linejoin="round"
          />
        </svg>
      </button>
    </div>
    <div v-if="page < 2" class="grid">
      <section>
        <div class="row">
          <h2>操作活跃度趋势</h2>
          <button v-if="!page" class="link" @click="go(1)">
            行为分析<ChevronRight :size="16" />
          </button>
        </div>
        <small>交互事件（次/分）</small>
        <div class="plot">
          <div v-for="k in [3, 2, 1, 0]" class="axis">
            {{ k * Math.max(10, Math.ceil(Math.max(...bars) / 3)) }}
          </div>
          <div class="bars">
            <button
              v-for="(v, k) in bars"
              @click="selected = k"
              :class="{ pick: selected === k }"
              :aria-label="v + '次每分钟'"
            >
              <div
                :style="{
                  height:
                    (v / Math.max(30, Math.ceil(Math.max(...bars) / 3) * 3)) *
                      100 +
                    '%',
                }"
              />
              <small v-if="period === 1 || k % (period ? 5 : 4) === 0">{{
                period
                  ? "第" + (k + 1) + "天"
                  : String(k).padStart(2, "0") + ":00"
              }}</small><em v-if="selected === k">{{ v }}</em>
            </button>
          </div>
        </div>
      </section>
      <section v-if="!page">
        <div class="row">
          <h2>推荐改善</h2>
          <button class="link" @click="go(2)">
            全部任务<ChevronRight :size="16" />
          </button>
        </div>
        <div class="recommend">
          <h3>{{ tasks[Math.max(0, recommended)][0] }}</h3>
          <small
            ><Clock3 :size="15" />{{ tasks[Math.max(0, recommended)][1] }} 秒 ·
            放松一下</small
          ><button class="primary" @click="openTask(Math.max(0, recommended))">
            开始任务<ArrowRight :size="17" />
          </button>
          <svg viewBox="0 0 160 155">
            <ellipse cx="82" cy="140" rx="55" ry="6" fill="#c4e6d7" />
            <path fill="#49b696" d="M82 100Q29 96 14 40Q78 38 82 100" />
            <path fill="#8ccf8a" d="M78 85Q55 26 104 6Q118 60 78 85" />
            <path fill="#249e82" d="M84 105Q88 49 149 45Q140 98 84 105" />
            <path
              stroke="#197a62"
              fill="none"
              stroke-width="3"
              d="M82 109Q74 79 36 56M81 112Q76 69 95 30M82 115Q93 83 129 61"
            />
            <path fill="#fff" d="M50 96H115L107 133Q83 150 58 133Z" />
            <rect x="46" y="94" width="73" height="11" rx="4" fill="#f9fffb" />
          </svg>
        </div>
        <div class="row">
          <small>今日已完成 {{ done }} 项</small
          ><small>目标 {{ s.goal }} 项</small>
        </div>
        <progress :value="done" :max="s.goal" />
      </section>
      <section v-else>
        <h2>休息与干预</h2>
        <p>平均休息间隔　{{ stats[4] }} 分钟</p>
        <p>干预响应率　{{ stats[5] }}%</p>
        <small>按所选周期统计</small>
      </section>
    </div>
    <section v-if="page < 2">
      <div class="row">
        <h2>今日行为时间轴</h2>
        <button
          class="link"
          @click="filter = filter === '全部' ? '疑似' : '全部'"
        >
          {{
            filter === "全部"
              ? "疑似动作 " + pending.length + " 次"
              : "显示全部"
          }}
        </button>
      </div>
      <template
        v-for="e in s.events
          .filter((e) => filter === '全部' || e[2] === filter)
          .slice(0, page ? 999 : 3)"
        ><div class="row item">
          <div class="flex">
            <small>{{ e[0] }}</small>{{ e[1] }}
          </div>
          <button
            :disabled="e[2] !== '疑似'"
            @click="
              selected = e;
              modal = '识别反馈';
            "
          >
            {{ e[2] }}<ChevronRight v-if="e[2] === '疑似'" />
          </button></div
      ></template>
      <p v-if="!s.events.length || (filter === '疑似' && !pending.length)">
        暂无记录
      </p>
      <button v-if="!page" class="link" @click="go(1)">
        查看全部记录<ArrowRight />
      </button>
    </section>
    <section v-if="page === 2">
      <h2>本周计划 · 每日完成 {{ s.goal }} 项</h2>
      <p>今天已完成 {{ done }} 项</p>
      <progress :value="done" :max="s.goal" />
      <p>调整每日目标</p>
      <div class="flex">
        <button
          v-for="i in 4"
          :class="{ active: s.goal === i }"
          @click="toggle('goal', i)"
        >
          {{ i }} 项
        </button>
      </div>
      <div class="item row" v-for="([name, time, icon], i) in tasks">
        <div class="flex">
          <component :is="icon" />{{ name }} <small>{{ time }} 秒</small>
        </div>
        <button class="link" @click="openTask(i)">开始<ChevronRight /></button>
      </div>
      <button class="primary" @click="modal = '个人动作训练'">
        个人动作训练
      </button>
    </section>
    <section v-if="page === 3">
      <h2>林同学</h2>
      <button
        class="item row"
        v-for="(n, i) in ['设备管理', '监测与隐私', '手表端预览', '清除数据']"
        @click="i === 2 ? go(4) : (modal = n)"
      >
        <div class="flex">
          <component :is="[Settings2, ShieldCheck, Watch, Trash2][i]" />{{ n }}
        </div>
        <ChevronRight />
      </button>
      <button v-if="!live" class="link" @click="s = freshDemo()">
        重置演示数据
      </button>
    </section>
    <section v-if="page === 4" class="watch">
      <Watch />
      <h2>
        {{
          !s.connected
            ? "手表未连接"
            : s.active && s.modules[1]
              ? "监测中"
              : "监测已暂停"
        }}
      </h2>
      <button @click="modal = '行为提醒'">
        行为提醒 · {{ pending.length }}</button
      ><button @click="openTask(2)">休息一下</button
      ><button @click="openTask(3)">替代动作引导</button
      ><button @click="go(3)">返回手机</button>
    </section>
  </main>
  <div
    v-if="modal"
    class="shade"
    @click.self="modal = ''"
    @keydown.esc="modal = ''"
  >
    <section role="dialog" aria-modal="true">
      <div class="row">
        <h2>{{ modal }}</h2>
        <button aria-label="关闭" @click="modal = ''"><X /></button>
      </div>
      <template v-if="modal === cards[metric][0]"
        ><p>{{ cards[metric][4] }}</p>
        <h2>{{ stats[metric] }} {{ cards[metric][3] }}</h2>
        <button class="primary" @click="go(1)">查看行为分析</button></template
      >
      <template v-if="modal === '设备管理'"
        ><p>手机交互统计 · {{ s.modules[0] ? "已启用" : "已关闭" }}</p>
        <button class="link" @click="toggle('connected', !s.connected)">
          {{ s.connected ? "断开" : "连接" }}手表</button
        ><button class="primary" @click="toggle('active', !s.active)">
          {{ s.active ? "暂停" : "开始" }}监测</button
        ><button @click="modal = '监测与隐私'">管理监测模块</button></template
      >
      <template v-if="modal === '监测与隐私'"
        ><label class="row item" v-for="(n, i) in modes"
          >{{ n
          }}<input
            type="checkbox"
            :checked="s.modules[i]"
            @change="
              toggle(
                'modules',
                s.modules.map((v, k) => (k === i ? !v : v)),
              )
            "
        /></label>
        <p>
          网页仅保存监测偏好，不访问摄像头或采集屏幕内容。系统授权需在设备设置中撤销。
        </p>
        <button
          class="link"
          @click="
            toggle(
              'modules',
              modes.map(() => false),
            )
          "
        >
          关闭全部模块
        </button></template
      >
      <template v-if="modal === '清除数据'"
        ><p>清除全部监测记录、训练标注和偏好？此操作无法撤销。</p>
        <button
          class="primary"
          @click="change('clear', null, () => (s = blank()))"
        >
          确认清除
        </button></template
      >
      <template v-if="modal === '个人动作训练'"
        ><p>选择动作并完成一次，标注本次动作。当前为仿真/回放采样，不连接真实手表。</p>
        <select v-model="chosen">
          <option v-for="n in ['咬指甲', '抠嘴唇', '喝水', '托腮', '扶眼镜']">
            {{ n }}
          </option>
        </select>
        <p>已标注 {{ s.samples.filter((x) => x === chosen).length }} 次</p>
        <button class="primary" @click="sample">记录一次</button></template
      >
      <template v-if="modal === '行为提醒' || modal === '识别反馈'"
        ><template v-if="pending.length"
          ><div
            v-for="e in modal === '行为提醒' ? pending.slice(0, 1) : [selected]"
          >
            <p>{{ e[0] }} · 疑似{{ e[1] }}，是这个动作吗？</p>
            <div class="flex">
              <button class="active" @click="feedback(e, '已确认')">
                确认动作</button
              ><button @click="feedback(e, '已排除')">误报排除</button>
            </div>
          </div>
          <button class="primary" @click="openTask(3)">
            尝试替代动作
          </button></template
        >
        <p v-else>暂无待确认动作</p>
        <button @click="openTask(0)">手部放松</button></template
      >
      <template v-if="modal === '任务引导'"
        ><h3>{{ tasks[task][0] }}</h3>
        <p>{{ tasks[task][3] }}</p>
        <h1>{{ left }} 秒</h1>
        <button v-if="left" class="primary" @click="running = !running">
          {{
            running ? "暂停" : left === tasks[task][1] ? "开始计时" : "继续"
          }}</button><button
          v-else
          class="primary"
          @click="record(tasks[task][0], '已完成')"
        >
          确认完成</button
        ><button @click="record(tasks[task][0], '已跳过')">
          跳过任务
        </button></template
      >
    </section>
  </div>
</template>
