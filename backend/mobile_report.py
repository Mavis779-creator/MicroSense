"""Summarize user-selected phone exports offline. Does not open or modify demo state."""
import argparse
from collections import Counter
import json
from pathlib import Path
from statistics import mean


def require(condition, reason):
    if not condition:
        raise ValueError(reason)


def natural(value):
    return type(value) is int and value >= 0


def session_data(row):
    require(row["synthetic"] is False, "请将仿真记录与手机实验分开")
    require(row["mode"] in ("FREE", "TAP20", "SWIPE20", "IDLE60"), "未知实验类型")
    duration = row["duration_ms"]
    require(natural(duration), "时长无效")
    counts, log, answered = {}, {}, set()
    feedback = Counter()
    delay = []
    last = offers = 0
    for event in row["events"]:
        t, eid, typ = event["elapsed_ms"], event["id"], event["type"]
        ref, payload = event.get("ref"), event["payload"]
        require(isinstance(eid, str) and eid and eid not in log, "事件标识重复或缺失")
        require(natural(t) and last <= t <= max(1, duration), "时间顺序异常")
        if typ == "interaction_summary":
            kind, n = payload["kind"], payload["count"]
            require(natural(payload["window_ms"]) and payload["window_ms"] > 0, "无效窗口")
            if kind in ("ui_click_event", "ui_scroll_event"):
                require(n is None and payload["missing_reason"], "系统事件来源不明")
            else:
                require(natural(n), "手势数量无效")
                if kind != "continuous_gesture":
                    require(kind not in counts, "重复汇总")
                    counts[kind] = n
        elif typ == "reminder":
            require(ref in log and log[ref]["type"] == "interaction_summary", "缺少触发依据")
            offers += 1
        elif typ == "feedback":
            require(ref in log and log[ref]["type"] == "reminder" and ref not in answered, "反馈引用错误")
            require(payload["latency_ms"] == t - log[ref]["elapsed_ms"], "响应时长错误")
            require(payload["response"] in ("accept","ignore","snooze","false_positive"), "未知反馈")
            delay.append(payload["latency_ms"])
            answered.add(ref)
            feedback[payload["response"]] += 1
        else:
            require(typ == "timer", "未知事件类型")
        last, log[eid] = t, event
    require("tap" in counts and "swipe" in counts, "手势汇总不完整")
    return counts, offers, feedback, delay


def analyze(files):
    rounds = {}
    duplicates = 0
    for path in files:
        with Path(path).open(encoding="utf-8-sig") as stream:
            doc = json.load(stream)
        require(doc["schema"] == "microsense-lab-1", "导出版本不匹配")
        for row in doc["sessions"]:
            key = row["session_id"]
            require(isinstance(key, str) and key, "缺失会话标识")
            if key in rounds:
                require(rounds[key] == row, "同一标识有不同记录，请只保留最终导出")
                duplicates += 1
            rounds[key] = row

    lines = ["# 知微手机实验汇总", "", f"共 {len(rounds)} 轮，排除重复 {duplicates} 轮。"]
    valid, responses = Counter(), Counter()
    excluded = offers = 0
    delays = []
    for i, row in enumerate(rounds.values(), 1):
        n, count, feedback, latency = session_data(row)
        mode = row["mode"]
        if not row["closed"] or (mode != "FREE" and not row["protocol_completed"]):
            excluded += 1
            continue
        if mode == "IDLE60":
            require(row["duration_ms"] == 60000, "静置时长与协议不符")
        valid[mode] += 1
        offers += count
        responses.update(feedback)
        delays.extend(latency)
        taps, swipes = n["tap"], n["swipe"]
        label = {"FREE":"自由实验", "TAP20":"点击", "SWIPE20":"滑动", "IDLE60":"静置"}[mode]
        result = ""
        if mode in ("TAP20","SWIPE20"):
            result = f"，与目标差 {(taps if mode=='TAP20' else swipes)-20:+d}"
        elif mode == "IDLE60":
            result = f"，误触 {taps+swipes} 次"
        lines.append(f"\n- 第 {i} 轮 {label}，点击 {taps}，滑动 {swipes}{result}")
    lines.extend(["", f"未完成或中断快照 {excluded} 轮，未纳入统计。",
                  f"完成轮数为点击 {valid['TAP20']}/3、滑动 {valid['SWIPE20']}/3、静置 {valid['IDLE60']}/3。",
                  f"提醒 {offers} 次，接受 {responses['accept']}，延后 {responses['snooze']}，"
                  f"忽略 {responses['ignore']}，误报 {responses['false_positive']}，未知 {offers-len(delays)}。"])
    if delays:
        lines.append(f"有响应记录的平均耗时为 {mean(delays):.0f} 毫秒。")
    lines.extend(["", "20 次目标由操作者自行核对。系统控件事件未采集，无法计算跨应用误差。"
                  "接受提醒和计时结束均不能证明实际休息。"])
    return "\n".join(lines)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("files", nargs="+", type=Path)
    args = parser.parse_args()
    try:
        print(analyze(args.files))
    except (ValueError, TypeError, KeyError, OSError, AttributeError) as exc:
        parser.error(f"无法读取实验记录 {exc}")
