"""P1 主题离线审计引擎：计划生成、静态/设备规则校验、覆盖率统计与三视图对比。"""
import argparse
import hashlib
import json
import math
import subprocess
from datetime import datetime
from pathlib import Path

import inventory
import pairwise
import report_html

PROTOCOL_VERSION = 1
ROOT = Path(__file__).resolve().parents[2]
DEFAULT_OUT_ROOT = ROOT / "outputs/theme-audit"

VALID_STATUSES = ("pass", "fail", "review", "blocked", "not_run", "not_applicable")

# 合法风格差异白名单：防止跨风格审计把预期设计差异误报为失败（§3.5）
ALLOWED_STYLE_DIFFERENCES = {
    ("card", "strokeDp", "m3", "energy"): "能量风格默认卡片 1dp 描边，M3 默认 0dp",
    ("card", "strokeDp", "m3", "classic"): "经典风格默认卡片 1dp 描边，M3 默认 0dp",
    ("switch", "widgetClass", "m3", "classic"): "经典风格按设计替换为 SwitchMaterial，M3 为 MaterialSwitch",
    ("switch", "widgetClass", "energy", "classic"): "经典风格按设计替换为 SwitchMaterial，能量为 MaterialSwitch",
    ("button", "cornerRadiusDp", "m3", "energy"): "能量风格按钮为 999dp 胶囊，M3 为 @dimen/card_round",
    ("window", "backgroundColor", "dark", "light"): "亮暗模式底色按设计不同",
}


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def build_plan(sources=None, styles=None, layouts=None, device_profiles=None, seed=20261216):
    """基于当前源码注册表动态构建审计计划（核心 168+ 组合、两两组合、高风险交互与基线线索）。"""
    if sources is None:
        sources = {
            p.relative_to(inventory.JAVA).as_posix(): p.read_text(encoding="utf-8")
            for p in sorted(inventory.JAVA.rglob("*"))
            if p.suffix in {".kt", ".java"}
        }
    if styles is None or layouts is None:
        styles, layouts = inventory.resources()

    settings = inventory.settings_inventory(sources)
    core_matrix = inventory.matrix(sources)
    pw = pairwise.generate_pairwise(seed=seed)

    checks = []
    seen_ids = set()

    def add_check(check):
        cid = check["checkId"]
        if cid in seen_ids:
            raise ValueError(f"重复检查 ID：{cid}")
        seen_ids.add(cid)
        checks.append(check)

    # 1. L0 注册表完整性检查（防止漏注册）
    add_check(dict(
        checkId="L0.registry.settings_mapped",
        ruleRef="R-REG-001",
        layer="static",
        category="settings_role",
        scene="registry",
        widgetId="AppearanceTree",
        property="unmappedNodes",
        state="default",
        config=dict(scope="global"),
        expected=0,
        tolerance=0,
        exemption=None,
    ))
    add_check(dict(
        checkId="L0.registry.snapshot_completeness",
        ruleRef="R-REG-002",
        layer="static",
        category="settings_role",
        scene="registry",
        widgetId="AppearanceManager.Appearance",
        property="missingInSnapshot",
        state="default",
        config=dict(scope="global"),
        expected=0,
        tolerance=0,
        exemption="T03 已知历史缺口，P2 统一模型收口前标为 review",
    ))

    # 2. L0 核心组合矩阵动态注册检查（当前 7×3×2×4=168，新增配色自动 +24）
    for idx, combo in enumerate(core_matrix):
        cid = (
            f"L0.core.{idx:03d}.{combo['ColorScheme']}.{combo['UiStyle']}"
            f".{combo['ColorMode']}.{combo['GlassPreset']}"
        )
        add_check(dict(
            checkId=cid,
            ruleRef="R-CORE-001",
            layer="static",
            category="core_matrix",
            scene="core_theme_matrix",
            widgetId="ThemeOverlayChain",
            property="overlayResolution",
            state="default",
            config=combo,
            expected="resolvable",
            tolerance=None,
            exemption=None,
        ))

    # 3. L1 必测设备检查项（§1.1 T01-T04 与 §3.2 高风险交互）
    device_checks = [
        dict(
            checkId="L1.T01.downloads.pageTitle.energy.dark",
            ruleRef="R-TYPO-001",
            layer="device",
            category="real_page",
            scene="downloads",
            widgetId="pageName",
            property="textSizePx",
            state="default",
            config=dict(uiStyle="energy", colorMode="dark", glassPreset="off"),
            expected="declaredPx",
            tolerance=0.5,
            exemption=None,
        ),
        dict(
            checkId="L1.T02.settings.card.energy.glass",
            ruleRef="R-OVERLAY-001",
            layer="device",
            category="component_state",
            scene="settings_visual",
            widgetId="firstSwitchCard",
            property="cardBackgroundColor",
            state="default",
            config=dict(uiStyle="energy", colorMode="dark", glassPreset="balanced"),
            expected="changed_from_non_glass",
            tolerance=None,
            exemption="H02 风格取舍待人工确认，未确认前可标 review",
        ),
        dict(
            checkId="L1.T03.settings.stroke.restore",
            ruleRef="R-INTERACT-STROKE",
            layer="device",
            category="settings_role",
            scene="settings_theme",
            widgetId="firstSettingCard",
            property="strokePxAfterRestore",
            state="restored",
            config=dict(sequence="theme->bold->theme"),
            expected="baselineStrokePx",
            tolerance=0,
            exemption=None,
        ),
        dict(
            checkId="L1.T03.settings.spacing.restore",
            ruleRef="R-INTERACT-SPACING",
            layer="device",
            category="settings_role",
            scene="settings_theme",
            widgetId="firstSettingTitle",
            property="lineSpacingAfterRestore",
            state="restored",
            config=dict(sequence="standard->compact->standard"),
            expected=1.0,
            tolerance=0.01,
            exemption=None,
        ),
        dict(
            checkId="L1.T04.switch.classic.class",
            ruleRef="R-STYLE-SWITCH",
            layer="device",
            category="component_state",
            scene="settings_visual",
            widgetId="setting_switch",
            property="widgetClass",
            state="default",
            config=dict(uiStyle="classic", colorMode="dark"),
            expected="SwitchMaterial",
            tolerance=None,
            exemption=None,
        ),
        dict(
            checkId="L1.GEOM.round.font2x.bounds",
            ruleRef="R-GEOM-ROUND",
            layer="device",
            category="real_page",
            scene="downloads_and_bars",
            widgetId="actionBar",
            property="insideRoundSafeArea",
            state="font_2.0",
            config=dict(screenShape="round", roundAdapt=True, fontScale=2.0),
            expected=True,
            tolerance=0,
            exemption=None,
        ),
        dict(
            checkId="L1.LIGHT.player.forceDark",
            ruleRef="R-PLAYER-DARK",
            layer="device",
            category="real_page",
            scene="player",
            widgetId="playerRoot",
            property="nightMode",
            state="light_global",
            config=dict(colorMode="light", scene="player"),
            expected="UI_MODE_NIGHT_YES",
            tolerance=0,
            exemption=None,
        ),
    ]
    for item in device_checks:
        add_check(item)

    # 4. L2 人工主观取舍项（§1.1 & 交接单 H01-H03）
    manual_checks = [
        dict(
            checkId="L2.H01.energy.title.hierarchy",
            ruleRef="R-MANUAL-H01",
            layer="manual",
            category="real_page",
            scene="downloads_and_settings",
            widgetId="pageName",
            property="visualHierarchy",
            state="energy_vs_m3",
            config=dict(compare="m3_vs_energy"),
            expected="human_decision",
            tolerance=None,
            exemption=None,
        ),
        dict(
            checkId="L2.H02.energy.glass.legibility",
            ruleRef="R-MANUAL-H02",
            layer="manual",
            category="component_state",
            scene="settings_and_dialogs",
            widgetId="buttons_cards_dialogs",
            property="legibilityAndStyle",
            state="glass_presets",
            config=dict(uiStyle="energy", glassPresets=["off", "balanced", "steady", "crystal"]),
            expected="human_decision",
            tolerance=None,
            exemption=None,
        ),
        dict(
            checkId="L2.H03.watch.real_device_perf",
            ruleRef="R-MANUAL-H03",
            layer="manual",
            category="real_page",
            scene="cold_start_and_scroll",
            widgetId="real_watch",
            property="frameP95AndSmoothness",
            state="4_profiles",
            config=dict(device="physical_watch"),
            expected="baseline_recorded",
            tolerance=None,
            exemption=None,
        ),
    ]
    for item in manual_checks:
        add_check(item)

    return dict(
        protocolVersion=PROTOCOL_VERSION,
        coreCount=len(core_matrix),
        pairwise=pw,
        highRisk=pairwise.HIGH_RISK_COMBINATIONS,
        settingsCount=len(settings),
        deviceProfiles=device_profiles or [],
        checks=checks,
    )


def check_round_bounds(window_w, window_h, bounds, margin_px=0):
    """纯数学检验控件矩形四角是否落在圆屏（椭圆）安全区内，且不越出窗口。"""
    x, y, w, h = bounds
    if w <= 0 or h <= 0:
        return False, "控件宽高非正"
    if x < 0 or y < 0 or x + w > window_w or y + h > window_h:
        return False, f"越出窗口边界 ({x},{y},{w},{h}) vs {window_w}x{window_h}"
    a = (window_w / 2.0) - margin_px
    b = (window_h / 2.0) - margin_px
    if a <= 0 or b <= 0:
        return False, "安全区半轴非正"
    cx, cy = window_w / 2.0, window_h / 2.0
    corners = [(x, y), (x + w, y), (x, y + h), (x + w, y + h)]
    for px, py in corners:
        norm = ((px - cx) / a) ** 2 + ((py - cy) / b) ** 2
        if norm > 1.0001:
            return False, f"角点 ({px},{py}) 超出圆屏安全椭圆 (norm={norm:.3f})"
    return True, "ok"


def check_widgets_no_overlap(rects):
    """检查同一操作栏/区域内多个可见控件两两不重叠。"""
    for i in range(len(rects)):
        ax, ay, aw, ah = rects[i]["bounds"]
        for j in range(i + 1, len(rects)):
            bx, by, bw, bh = rects[j]["bounds"]
            overlap_x = min(ax + aw, bx + bw) - max(ax, bx)
            overlap_y = min(ay + ah, by + bh) - max(ay, by)
            if overlap_x > 0 and overlap_y > 0:
                return False, f"{rects[i]['id']} 与 {rects[j]['id']} 发生重叠 ({overlap_x}x{overlap_y}px)"
    return True, "ok"


def evaluate_style_difference(widget_role, prop, style_a, val_a, style_b, val_b):
    """区分「合法风格差异」与「非预期属性差异」，防止误报（§3.5）。"""
    if val_a == val_b:
        return "pass", "两套风格取值一致"
    reason = (
        ALLOWED_STYLE_DIFFERENCES.get((widget_role, prop, style_a, style_b))
        or ALLOWED_STYLE_DIFFERENCES.get((widget_role, prop, style_b, style_a))
    )
    if reason:
        return "pass", f"合法风格差异：{reason} ({style_a}={val_a}, {style_b}={val_b})"
    return "fail", f"未声明的属性差异：{widget_role}.{prop} 在 {style_a}={val_a}，在 {style_b}={val_b}"


def _verify_evidence_files(evidence_paths, base_dir=None):
    """核验设备观测声明的证据文件（如截图 PNG / JSON）是否存在且有效。"""
    missing = []
    invalid = []
    for raw_path in evidence_paths:
        p = Path(raw_path)
        if not p.is_absolute() and base_dir is not None:
            p = Path(base_dir) / p
        if not p.is_file():
            missing.append(str(raw_path))
            continue
        if p.suffix.lower() == ".png":
            head = p.read_bytes()[:8]
            if head != b"\x89PNG\r\n\x1a\n":
                invalid.append(f"{raw_path}(PNG文件头无效)")
        elif p.suffix.lower() == ".json":
            try:
                json.loads(p.read_text(encoding="utf-8"))
            except Exception as exc:
                invalid.append(f"{raw_path}(JSON无效:{exc})")
    return missing, invalid


def evaluate_audit(plan, sources=None, styles=None, layouts=None, device_observations=None,
                   evidence_base_dir=None, manual_decisions=None):
    """
    执行静态检查并合入设备观测与人工结论，返回结构化 results、metrics 与覆盖率汇总。
    绝不用静态通过抵消设备缺失；漏注册/确定性违规/重复 ID 导致 batchStatus=FAILED；
    缺少必要截图或设备观测导致 evidenceIncomplete=True 且不可为 PASS。
    """
    if sources is None:
        sources = {
            p.relative_to(inventory.JAVA).as_posix(): p.read_text(encoding="utf-8")
            for p in sorted(inventory.JAVA.rglob("*"))
            if p.suffix in {".kt", ".java"}
        }
    if styles is None or layouts is None:
        styles, layouts = inventory.resources()

    settings = inventory.settings_inventory(sources)
    findings = inventory.analyze_findings(sources, styles, layouts)
    obs_map = device_observations or {}
    manual_map = manual_decisions or {}

    results = []
    seen_result_ids = set()
    evidence_incomplete_reasons = []

    # 样式解析助手：核查核心组合的各覆盖层在 styles.xml 中是否存在
    scheme_to_glass = {
        "theme_bilibili_pink": "Pink",
        "theme_zhihu_blue": "Zhihu",
        "theme_iqiyi_green": "IQIYI",
        "theme_purple_fantasy": "PurpleFantasy",
        "theme_rainbow_fantasy": "Rainbow",
        "theme_classic_gray": "ClassicGray",
        "theme_classic_terminal": "Terminal",
    }
    preset_to_suffix = {"steady": "Steady", "crystal": "Crystal"}
    style_to_overlay = {
        "m3": None,
        "energy": "ThemeOverlay.ReBili.UiStyle.Energy",
        "classic": "ThemeOverlay.ReBili.UiStyle.Classic",
    }

    for check in plan["checks"]:
        cid = check["checkId"]
        if cid in seen_result_ids:
            raise ValueError(f"结果中出现重复检查 ID：{cid}")
        seen_result_ids.add(cid)

        layer = check["layer"]
        if layer == "static":
            if cid == "L0.registry.settings_mapped":
                unmapped = [name for name, item in settings.items() if not item["role"]]
                status = "pass" if not unmapped else "fail"
                reason = "40 项外观节点均已映射到角色与对照" if not unmapped else f"发现未映射设置节点：{unmapped}"
                results.append(dict(
                    checkId=cid, layer="static", category=check["category"], ruleRef=check["ruleRef"],
                    actual=len(unmapped), unit="count", source="inventory.settings_inventory",
                    status=status, reason=reason, evidence=[], steps=["运行 tools/appearance/inventory.py"],
                    originTrace=[dict(layer="static_registry", value=len(settings))],
                ))
            elif cid == "L0.registry.snapshot_completeness":
                missing_fields = [x["expectedField"] for x in findings["t03"]["missingInSnapshot"]]
                if not missing_fields:
                    status, reason = "pass", "AppearanceManager.snapshot() 覆盖所有 setter"
                elif check.get("exemption"):
                    status = "review"
                    reason = f"T03 已知历史缺口：{missing_fields}（待 P2 收口）"
                else:
                    status, reason = "fail", f"快照缺失字段：{missing_fields}"
                results.append(dict(
                    checkId=cid, layer="static", category=check["category"], ruleRef=check["ruleRef"],
                    actual=missing_fields, unit="fields", source="AppearanceManager.kt",
                    status=status, reason=reason, evidence=[], steps=["检查 AppearanceManager.snapshot()"],
                    originTrace=[dict(layer="AppearanceManager", missing=missing_fields)],
                ))
            elif cid.startswith("L0.core."):
                cfg = check["config"]
                scheme = cfg["ColorScheme"]
                ui_style = cfg["UiStyle"]
                color_mode = cfg["ColorMode"]
                glass = cfg["GlassPreset"]
                missing_overlays = []
                trace = [dict(layer="scheme", value=scheme)]
                style_ov = style_to_overlay.get(ui_style)
                if style_ov:
                    ov_name = f"{style_ov}.Light" if color_mode == "light" else style_ov
                    if ov_name not in styles:
                        missing_overlays.append(ov_name)
                    trace.append(dict(layer="uiStyle", overlay=ov_name, present=(ov_name in styles)))
                if glass != "off":
                    suffix = scheme_to_glass.get(scheme)
                    if not suffix:
                        missing_overlays.append(f"UnknownSchemeGlass({scheme})")
                    else:
                        base_g = f"GlassOverlay.{suffix}"
                        if base_g not in styles:
                            missing_overlays.append(base_g)
                        trace.append(dict(layer="glass", overlay=base_g, present=(base_g in styles)))
                        if glass in preset_to_suffix:
                            preset_g = f"GlassPresetOverlay.{suffix}.{preset_to_suffix[glass]}"
                            if preset_g not in styles:
                                missing_overlays.append(preset_g)
                            trace.append(dict(layer="glassPreset", overlay=preset_g, present=(preset_g in styles)))
                status = "pass" if not missing_overlays else "fail"
                reason = "覆盖层解析完整" if not missing_overlays else f"缺少主题覆盖层：{missing_overlays}"
                results.append(dict(
                    checkId=cid, layer="static", category=check["category"], ruleRef=check["ruleRef"],
                    actual="resolvable" if not missing_overlays else missing_overlays,
                    unit="overlay", source="res/values*/themes*.xml",
                    status=status, reason=reason, evidence=[],
                    steps=[f"静态核验 {scheme}/{ui_style}/{color_mode}/{glass}"],
                    originTrace=trace,
                ))
            continue

        if layer == "manual":
            dec = manual_map.get(cid)
            if dec:
                results.append(dict(
                    checkId=cid, layer="manual", category=check["category"], ruleRef=check["ruleRef"],
                    actual=dec.get("actual"), unit="decision", source="manual_review",
                    status=dec.get("status", "review"), reason=dec.get("reason", ""),
                    evidence=dec.get("evidence", []), steps=dec.get("steps", []),
                    originTrace=[dict(layer="manual", reviewer=dec.get("reviewer", "unknown"))],
                ))
            else:
                results.append(dict(
                    checkId=cid, layer="manual", category=check["category"], ruleRef=check["ruleRef"],
                    actual=None, unit="decision", source="appearance-p0-handoff.md",
                    status="blocked", reason="需人工判断或实体手表采样，见交接单",
                    evidence=[], steps=["按 docs/review/appearance-p0-handoff.md 人工验收"],
                    originTrace=[],
                ))
            continue

        # layer == "device"
        obs = obs_map.get(cid)
        if obs is None:
            evidence_incomplete_reasons.append(f"{cid}: 缺少设备观测数据")
            results.append(dict(
                checkId=cid, layer="device", category=check["category"], ruleRef=check["ruleRef"],
                actual=None, unit=obs.get("unit", "") if isinstance(obs, dict) else "",
                source="device_missing", status="not_run", reason="尚未采集设备实测数据",
                evidence=[], steps=check.get("steps", [f"在隔离测试设备上采集 {cid}"]),
                originTrace=[],
            ))
            continue

        ev_paths = obs.get("evidence", [])
        require_screenshot = obs.get("requireScreenshot", False)
        missing_ev, invalid_ev = _verify_evidence_files(ev_paths, evidence_base_dir)
        if require_screenshot and not any(str(p).lower().endswith(".png") for p in ev_paths):
            missing_ev.append("screenshot.png(未声明)")
        if missing_ev or invalid_ev:
            msg = f"证据不完整：缺失={missing_ev} 无效={invalid_ev}"
            evidence_incomplete_reasons.append(f"{cid}: {msg}")
            results.append(dict(
                checkId=cid, layer="device", category=check["category"], ruleRef=check["ruleRef"],
                actual=obs.get("actual"), unit=obs.get("unit", ""), source=obs.get("source", "device"),
                status="blocked", reason=msg, evidence=ev_paths,
                steps=obs.get("steps", []), originTrace=obs.get("originTrace", []),
            ))
            continue

        # 按规则 ID 执行机器断言
        rule = check["ruleRef"]
        status = "pass"
        reason = "观测符合规则"
        actual = obs.get("actual")

        if rule == "R-TYPO-001":
            declared = obs.get("declaredPx")
            tol = check.get("tolerance", 0.5)
            if declared is None or actual is None:
                status, reason = "blocked", "缺少 declaredPx 或 actual"
            elif abs(float(actual) - float(declared)) > tol:
                status = "fail"
                reason = f"字号被覆盖：声明 {declared}px，实测 {actual}px（偏差 {float(actual) - float(declared):+.1f}px）"
        elif rule == "R-OVERLAY-001":
            baseline_color = obs.get("nonGlassColor")
            if baseline_color is None or actual is None:
                status, reason = "blocked", "缺少对照颜色"
            elif actual == baseline_color:
                status, reason = "fail", f"开启玻璃后卡片底色未变化（仍为 {actual}）"
            else:
                status = obs.get("statusOverride", "review")
                reason = f"玻璃生效（{baseline_color} -> {actual}），风格保留边界待 H02 人工确认"
        elif rule == "R-INTERACT-STROKE":
            baseline = obs.get("baselineStrokePx")
            if baseline is None or actual is None:
                status, reason = "blocked", "缺少基线描边值"
            elif int(actual) != int(baseline):
                status = "fail"
                reason = f"描边恢复失败：期望回到 {baseline}px，实测残留 {actual}px"
        elif rule == "R-INTERACT-SPACING":
            tol = check.get("tolerance", 0.01)
            if actual is None:
                status, reason = "blocked", "缺少行距实测值"
            elif abs(float(actual) - float(check["expected"])) > tol:
                status = "fail"
                reason = f"行距恢复失败：期望 {check['expected']}，实测 {actual}"
        elif rule == "R-STYLE-SWITCH":
            if actual != check["expected"]:
                status = "fail"
                reason = f"经典开关类型错误：期望 {check['expected']}，实测 {actual}"
        elif rule == "R-GEOM-ROUND":
            ok_bounds, msg_bounds = check_round_bounds(
                obs["windowWidth"], obs["windowHeight"], obs["bounds"], obs.get("marginPx", 0)
            )
            ok_overlap, msg_overlap = check_widgets_no_overlap(obs.get("siblings", []))
            if not ok_bounds:
                status, reason = "fail", f"圆屏越界：{msg_bounds}"
            elif not ok_overlap:
                status, reason = "fail", f"控件遮挡：{msg_overlap}"
            else:
                actual = True
        elif rule == "R-PLAYER-DARK":
            if actual != check["expected"]:
                status, reason = "fail", f"播放器未保持恒暗：实测 {actual}"

        results.append(dict(
            checkId=cid, layer="device", category=check["category"], ruleRef=rule,
            actual=actual, unit=obs.get("unit", ""), source=obs.get("source", "device"),
            status=status, reason=reason, evidence=ev_paths,
            steps=obs.get("steps", []), originTrace=obs.get("originTrace", []),
        ))

    coverage = compute_coverage(plan, results, evidence_incomplete_reasons)
    return dict(results=results, coverage=coverage)


def compute_coverage(plan, results, evidence_incomplete_reasons=None):
    """按 §3.4 计算分栏覆盖率与批次门禁结论（静态/设备/人工严格分栏）。"""
    incomplete = list(evidence_incomplete_reasons or [])

    def bucket_stats(items):
        applicable = [r for r in items if r["status"] != "not_applicable"]
        denom = len(applicable)
        executed = sum(1 for r in applicable if r["status"] in ("pass", "fail", "review"))
        passed = sum(1 for r in applicable if r["status"] == "pass")
        failed = sum(1 for r in applicable if r["status"] == "fail")
        review = sum(1 for r in applicable if r["status"] == "review")
        blocked = sum(1 for r in applicable if r["status"] in ("blocked", "not_run"))
        return dict(
            applicable=denom,
            executed=executed,
            passed=passed,
            failed=failed,
            review=review,
            blocked=blocked,
            executionRate=(round(executed / denom, 4) if denom else None),
            passRate=(round(passed / denom, 4) if denom else None),
            label=("无适用项" if denom == 0 else f"{passed}/{denom} 通过（执行 {executed}/{denom}）"),
        )

    by_layer = {
        layer: bucket_stats([r for r in results if r["layer"] == layer])
        for layer in ("static", "device", "manual")
    }
    by_category = {
        cat: bucket_stats([r for r in results if r["category"] == cat])
        for cat in ("core_matrix", "component_state", "settings_role", "real_page")
    }
    pw = plan["pairwise"]
    pairwise_cov = dict(
        totalValidPairs=pw["totalValidPairs"],
        coveredValidPairs=pw["coveredValidPairs"],
        uncoveredCount=len(pw["uncoveredPairs"]),
        rate=(round(pw["coveredValidPairs"] / pw["totalValidPairs"], 4) if pw["totalValidPairs"] else None),
    )

    total_fail = sum(1 for r in results if r["status"] == "fail")
    total_review = sum(1 for r in results if r["status"] == "review")
    if total_fail > 0:
        verdict = "FAILED"
    elif incomplete or by_layer["device"]["blocked"] > 0:
        verdict = "INCOMPLETE"
    elif total_review > 0 or by_layer["manual"]["blocked"] > 0:
        verdict = "NEEDS_REVIEW"
    else:
        verdict = "PASS"

    return dict(
        verdict=verdict,
        total=bucket_stats(results),
        byLayer=by_layer,
        byCategory=by_category,
        pairwise=pairwise_cov,
        evidenceIncomplete=bool(incomplete),
        evidenceIncompleteReasons=incomplete,
    )


def import_baseline_capture(capture_dir):
    """把既有 AppearanceBaselineTest 采集目录转成 audit_engine 可消费的 device_observations。"""
    cap = Path(capture_dir)
    obs = {}
    energy_dl = cap / "energy-downloads.json"
    energy_dl_png = cap / "energy-downloads.png"
    if energy_dl.is_file():
        data = json.loads(energy_dl.read_text(encoding="utf-8"))
        obs["L1.T01.downloads.pageTitle.energy.dark"] = dict(
            actual=data.get("titlePx"),
            declaredPx=data.get("declaredPx"),
            unit="px",
            source="TextView.getTextSize",
            requireScreenshot=True,
            evidence=[str(energy_dl), str(energy_dl_png)],
            steps=["启动 DownloadListActivity（energy/dark）", "读取 pageName 实际与声明字号"],
            originTrace=[
                dict(layer="ThemeOverlay.ReBili.UiStyle.Energy", prop="reBiliTextSizePageTitle", value=data.get("declaredPx")),
                dict(layer="TextView.getTextSize", value=data.get("titlePx")),
            ],
        )
    energy_set = cap / "energy-settings.json"
    glass_set = cap / "glass-settings.json"
    glass_set_png = cap / "glass-settings.png"
    if energy_set.is_file() and glass_set.is_file():
        e_data = json.loads(energy_set.read_text(encoding="utf-8"))
        g_data = json.loads(glass_set.read_text(encoding="utf-8"))
        obs["L1.T02.settings.card.energy.glass"] = dict(
            actual=g_data.get("cardColor"),
            nonGlassColor=e_data.get("cardColor"),
            unit="argb",
            source="MaterialCardView.getCardBackgroundColor",
            requireScreenshot=True,
            evidence=[str(energy_set), str(glass_set), str(glass_set_png)],
            steps=["对比 energy 关玻璃与开玻璃时的首张设置卡片底色"],
        )
    classic_set = cap / "classic-settings.json"
    classic_set_png = cap / "classic-settings.png"
    if classic_set.is_file():
        c_data = json.loads(classic_set.read_text(encoding="utf-8"))
        obs["L1.T04.switch.classic.class"] = dict(
            actual=c_data.get("switch"),
            unit="class",
            source="View.getClass().getSimpleName()",
            requireScreenshot=True,
            evidence=[str(classic_set), str(classic_set_png)],
            steps=["切至经典风格启动视觉设置页", "读取 setting_switch 控件类名"],
        )
    default_set = cap / "default-settings.json"
    restore_set = cap / "restore-settings.json"
    restore_set_png = cap / "restore-settings.png"
    if default_set.is_file() and restore_set.is_file():
        d_data = json.loads(default_set.read_text(encoding="utf-8"))
        r_data = json.loads(restore_set.read_text(encoding="utf-8"))
        obs["L1.T03.settings.stroke.restore"] = dict(
            actual=r_data.get("strokePx"),
            baselineStrokePx=d_data.get("strokePx"),
            unit="px",
            source="MaterialCardView.getStrokeWidth",
            requireScreenshot=True,
            evidence=[str(default_set), str(restore_set), str(restore_set_png)],
            steps=["切换 override(bold) 后恢复 default", "核对首张设置卡片描边回到基线"],
        )
        obs["L1.T03.settings.spacing.restore"] = dict(
            actual=r_data.get("lineSpacing"),
            unit="multiplier",
            source="TextView.getLineSpacingMultiplier",
            requireScreenshot=True,
            evidence=[str(default_set), str(restore_set), str(restore_set_png)],
            steps=["切换 override(compact) 后恢复 default", "核对标题行距回到 1.0"],
        )
    return obs


def write_audit_bundle(out_dir, plan, eval_result, metrics=None, baseline_id=None,
                       environment=None, cross_views=None):
    """按 §3.4 写入 manifest.json / plan.json / results.jsonl / metrics.jsonl / index.html。"""
    out = Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    (out / "images").mkdir(exist_ok=True)

    plan_bytes = json.dumps(plan, ensure_ascii=False, indent=2, sort_keys=True).encode("utf-8")
    (out / "plan.json").write_bytes(plan_bytes)

    results_lines = [json.dumps(r, ensure_ascii=False, sort_keys=True) for r in eval_result["results"]]
    results_bytes = ("\n".join(results_lines) + ("\n" if results_lines else "")).encode("utf-8")
    (out / "results.jsonl").write_bytes(results_bytes)

    metrics_list = list(metrics or [])
    metrics_lines = [json.dumps(m, ensure_ascii=False, sort_keys=True) for m in metrics_list]
    metrics_bytes = ("\n".join(metrics_lines) + ("\n" if metrics_lines else "")).encode("utf-8")
    (out / "metrics.jsonl").write_bytes(metrics_bytes)

    try:
        commit = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
    except Exception:
        commit = "unknown"

    manifest = dict(
        protocolVersion=PROTOCOL_VERSION,
        runId=out.name,
        commit=commit,
        baselineId=baseline_id,
        environment=environment or dict(host="local", mode="static_and_imported"),
        sampleVersion="2026-12-16",
        coverage=eval_result["coverage"],
        sha256=dict(
            plan=sha256_bytes(plan_bytes),
            results=sha256_bytes(results_bytes),
            metrics=sha256_bytes(metrics_bytes),
        ),
    )
    manifest_bytes = json.dumps(manifest, ensure_ascii=False, indent=2).encode("utf-8")
    (out / "manifest.json").write_bytes(manifest_bytes)

    html = report_html.render_html(
        manifest=manifest,
        plan=plan,
        results=eval_result["results"],
        metrics=metrics_list,
        cross_views=cross_views or {},
    )
    (out / "index.html").write_text(html, encoding="utf-8")
    return manifest


def import_showcase_sample(sample_json_path):
    """导入 AppearanceShowcaseActivity 导出的 JSON 样本，同时产出 L1 观测与 T04 metrics 记录。"""
    p = Path(sample_json_path)
    data = json.loads(p.read_text(encoding="utf-8"))
    cfg = data.get("config", {})
    m = data.get("measured", {})
    perf = data.get("perfT04", {})

    obs = {}
    if cfg.get("uiStyle") == "energy" and not cfg.get("glassEnabled"):
        obs["L1.T01.downloads.pageTitle.energy.dark"] = dict(
            actual=m.get("titleActualPx"),
            declaredPx=m.get("titleDeclaredPx"),
            unit="px",
            source="AppearanceShowcaseActivity.pageName",
            requireScreenshot=False,
            evidence=[str(p)],
            steps=["启动 AppearanceShowcaseActivity (energy/dark)", "读取 pageName 实测与声明字号"],
        )
    if cfg.get("uiStyle") == "classic":
        obs["L1.T04.switch.classic.class"] = dict(
            actual=m.get("switchWidgetClass"),
            unit="class",
            source="AppearanceShowcaseActivity.setting_switch",
            requireScreenshot=False,
            evidence=[str(p)],
            steps=["启动 AppearanceShowcaseActivity (classic)", "读取 setting_switch 类名"],
        )
    metrics = []
    if perf:
        metrics.append(dict(
            scene="AppearanceShowcaseActivity",
            config=cfg,
            api=data.get("api"),
            model=data.get("model"),
            unit="ns",
            samples=1,
            resolveTotalNs=perf.get("resolveTotalNs", 0),
            traverseTotalNs=perf.get("traverseTotalNs", 0),
            totalRuntimeNs=perf.get("totalRuntimeNs", 0),
            visitedViews=perf.get("visitedViews", 0),
            hookedGroups=perf.get("hookedGroups", 0),
            replacedSwitches=perf.get("replacedSwitches", 0),
        ))
    return obs, metrics


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", help="输出目录（默认 outputs/theme-audit/audit-<timestamp>）")
    parser.add_argument("--capture-dir", help="导入 AppearanceBaselineTest 采集目录作为 L1 观测")
    parser.add_argument("--showcase-json", action="append", default=[], help="导入 AppearanceShowcaseActivity 导出的 JSON 样本")
    parser.add_argument("--baseline-id", default=None, help="对比基线 ID")
    args = parser.parse_args()

    out_dir = Path(args.out) if args.out else (
        DEFAULT_OUT_ROOT / ("audit-" + datetime.now().strftime("%Y%m%d-%H%M%S"))
    )
    plan = build_plan()
    device_obs = import_baseline_capture(args.capture_dir) if args.capture_dir else {}
    metrics = []
    for sj in args.showcase_json:
        s_obs, s_metrics = import_showcase_sample(sj)
        device_obs.update(s_obs)
        metrics.extend(s_metrics)
    eval_result = evaluate_audit(plan, device_observations=device_obs)
    manifest = write_audit_bundle(out_dir, plan, eval_result, metrics=metrics, baseline_id=args.baseline_id)
    print(json.dumps(dict(out=str(out_dir), verdict=manifest["coverage"]["verdict"],
                          coreCount=plan["coreCount"],
                          metricsCount=len(metrics),
                          pairwise=manifest["coverage"]["pairwise"],
                          byLayer=manifest["coverage"]["byLayer"]),
                     ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
