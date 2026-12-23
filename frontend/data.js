export const live = import.meta.env.VITE_LIVE === "true";
export const demo = {
  minutes: 382,
  connected: true,
  active: true,
  modules: [true, true, true, false],
  goal: 3,
  periods: [
    [
      36,
      48,
      216,
      3,
      42,
      86,
      [
        4, 7, 11, 6, 14, 18, 11, 7, 13, 22, 29, 24, 15, 10, 7, 16, 22, 19, 13,
        8, 14, 0, 0, 0,
      ],
    ],
    [32, 64, 1460, 20, 39, 78, [28, 37, 24, 31, 40, 29, 36]],
    [
      30,
      72,
      6120,
      89,
      45,
      81,
      [
        29, 25, 31, 35, 27, 33, 30, 24, 32, 28, 34, 32, 30, 35, 25, 32, 29, 31,
        25, 27, 29, 26, 31, 28, 37, 24, 31, 40, 29, 36,
      ],
    ],
  ],
  events: [
    ["14:32", "咬指甲", "疑似"],
    ["14:20", "连续操作 48 分钟", "提醒"],
    ["14:15", "抠嘴唇", "疑似"],
    ["13:40", "低活动 52 分钟", "识别"],
    ["12:30", "起身活动", "已完成"],
    ["11:48", "咬指甲", "已排除"],
    ["11:20", "用眼休息", "已完成"],
    ["10:28", "咬指甲", "已确认"],
    ["09:45", "低活动 40 分钟", "识别"],
    ["09:10", "低活动 36 分钟", "识别"],
  ],
  samples: [],
};
export function connect(update, error) {
  const ws = new WebSocket(
    (location.protocol === "https:" ? "wss" : "ws") +
      "://" +
      location.host +
      "/ws/events",
  );
  ws.onmessage = (e) => update(JSON.parse(e.data));
  ws.onclose = () => error("实时连接已断开，请刷新重试");
}
export async function request(action, payload) {
  const res = await fetch(
    "/api/state",
    action
      ? {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ action, payload }),
        }
      : {},
  );
  if (!res.ok) throw Error("服务不可用");
  return res.json();
}
