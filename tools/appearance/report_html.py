"""P1 离线交互式 HTML 审计报告生成器（零外部依赖，支持三视图与多维筛选）。"""
import json


def render_html(manifest, plan, results, metrics=None, cross_views=None):
    """生成单文件离线 index.html，支持按层级/状态/页面/类别筛选与三视图切换。"""
    payload = dict(
        manifest=manifest,
        summary=dict(
            coreCount=plan.get("coreCount", 0),
            pairwise=plan.get("pairwise", {}),
            highRiskCount=len(plan.get("highRisk", [])),
        ),
        results=results,
        metrics=metrics or [],
        crossViews=cross_views or dict(
            crossVersion=[],
            crossTheme=[],
            crossScreen=[],
        ),
    )
    # 防止 JSON 内嵌 script 闭合标签注入
    safe_json = json.dumps(payload, ensure_ascii=False).replace("</", "<\\/")
    return f"""<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>RE:哔哩终端 外观主题审计报告 - {manifest.get('runId', '')}</title>
<style>
:root {{
  --bg: #12141a; --card: #1b1f29; --border: #2b3242; --text: #e8ecf4; --muted: #98a3b8;
  --pass: #2ecc71; --fail: #ff5c70; --review: #f5b041; --blocked: #9b59b6; --notrun: #7f8c8d;
  --accent: #4aa8ff;
}}
* {{ box-sizing: border-box; }}
body {{ margin: 0; font-family: system-ui, -apple-system, "Segoe UI", sans-serif; background: var(--bg); color: var(--text); font-size: 14px; line-height: 1.5; }}
header {{ padding: 16px 20px; border-bottom: 1px solid var(--border); background: #161922; display: flex; flex-wrap: wrap; justify-content: space-between; align-items: center; gap: 12px; }}
h1 {{ margin: 0; font-size: 18px; }}
.meta {{ color: var(--muted); font-size: 12px; }}
.badge {{ display: inline-block; padding: 3px 10px; border-radius: 999px; font-weight: 600; font-size: 12px; }}
.badge-PASS {{ background: rgba(46,204,113,.18); color: var(--pass); border: 1px solid var(--pass); }}
.badge-FAILED {{ background: rgba(255,92,112,.18); color: var(--fail); border: 1px solid var(--fail); }}
.badge-INCOMPLETE {{ background: rgba(155,89,182,.18); color: #d39ef2; border: 1px solid var(--blocked); }}
.badge-NEEDS_REVIEW {{ background: rgba(245,176,65,.18); color: var(--review); border: 1px solid var(--review); }}
main {{ max-width: 1320px; margin: 0 auto; padding: 16px 20px; }}
.grid {{ display: grid; grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); gap: 12px; margin-bottom: 16px; }}
.card {{ background: var(--card); border: 1px solid var(--border); border-radius: 10px; padding: 12px 14px; }}
.card h3 {{ margin: 0 0 6px; font-size: 13px; color: var(--muted); font-weight: 500; }}
.big {{ font-size: 20px; font-weight: 700; }}
.tabs {{ display: flex; gap: 8px; flex-wrap: wrap; margin-bottom: 14px; }}
.tab {{ background: var(--card); color: var(--text); border: 1px solid var(--border); padding: 7px 14px; border-radius: 8px; cursor: pointer; }}
.tab.active {{ border-color: var(--accent); background: rgba(74,168,255,.15); color: #fff; }}
.filters {{ display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 12px; align-items: center; }}
select, input {{ background: #141821; color: var(--text); border: 1px solid var(--border); border-radius: 6px; padding: 6px 10px; font-size: 13px; }}
table {{ width: 100%; border-collapse: collapse; background: var(--card); border: 1px solid var(--border); border-radius: 10px; overflow: hidden; }}
th, td {{ padding: 8px 10px; border-bottom: 1px solid var(--border); text-align: left; vertical-align: top; font-size: 13px; }}
th {{ background: #161a24; color: var(--muted); font-weight: 600; }}
.st-pass {{ color: var(--pass); font-weight: 600; }}
.st-fail {{ color: var(--fail); font-weight: 600; }}
.st-review {{ color: var(--review); font-weight: 600; }}
.st-blocked {{ color: #d39ef2; font-weight: 600; }}
.st-not_run {{ color: var(--notrun); }}
details summary {{ cursor: pointer; color: var(--accent); }}
pre {{ background: #0f1218; padding: 8px; border-radius: 6px; overflow: auto; font-size: 12px; margin: 6px 0 0; }}
.warn-box {{ background: rgba(255,92,112,.1); border: 1px solid rgba(255,92,112,.4); padding: 10px 12px; border-radius: 8px; margin-bottom: 14px; }}
.hidden {{ display: none; }}
</style>
</head>
<body>
<header>
  <div>
    <h1>RE:哔哩终端 外观主题离线审计报告</h1>
    <div class="meta" id="hdr-meta"></div>
  </div>
  <div id="hdr-verdict"></div>
</header>
<main>
  <div id="incomplete-banner" class="warn-box hidden"></div>
  <div class="grid" id="summary-cards"></div>
  <div class="tabs">
    <button class="tab active" data-view="checks">全部检查项</button>
    <button class="tab" data-view="crossTheme">同组件跨主题</button>
    <button class="tab" data-view="crossScreen">同主题跨屏幕</button>
    <button class="tab" data-view="crossVersion">同主题跨版本</button>
    <button class="tab" data-view="metrics">性能指标</button>
  </div>

  <section id="view-checks">
    <div class="filters">
      <select id="f-layer"><option value="">全部层级</option><option value="static">L0 静态</option><option value="device">L1 设备</option><option value="manual">L2 人工</option></select>
      <select id="f-status"><option value="">全部状态</option><option value="pass">pass</option><option value="fail">fail</option><option value="review">review</option><option value="blocked">blocked</option><option value="not_run">not_run</option></select>
      <select id="f-category"><option value="">全部分类</option><option value="core_matrix">core_matrix</option><option value="settings_role">settings_role</option><option value="component_state">component_state</option><option value="real_page">real_page</option></select>
      <input id="f-query" type="search" placeholder="搜索 checkId / 规则 / 原因...">
      <span class="meta" id="f-count"></span>
    </div>
    <table>
      <thead><tr><th>检查 ID</th><th>层级</th><th>规则</th><th>状态</th><th>实测</th><th>说明与证据</th></tr></thead>
      <tbody id="checks-body"></tbody>
    </table>
  </section>

  <section id="view-crossTheme" class="hidden"><div class="card" id="crossTheme-box"></div></section>
  <section id="view-crossScreen" class="hidden"><div class="card" id="crossScreen-box"></div></section>
  <section id="view-crossVersion" class="hidden"><div class="card" id="crossVersion-box"></div></section>
  <section id="view-metrics" class="hidden"><div class="card" id="metrics-box"></div></section>
</main>
<script>
const DATA = {safe_json};
const cov = DATA.manifest.coverage;
document.getElementById('hdr-meta').textContent =
  `Run: ${{DATA.manifest.runId}} | Commit: ${{DATA.manifest.commit}} | Baseline: ${{DATA.manifest.baselineId || '无'}} | 协议 v${{DATA.manifest.protocolVersion}}`;
document.getElementById('hdr-verdict').innerHTML =
  `<span class="badge badge-${{cov.verdict}}">结论：${{cov.verdict}}</span>`;

if (cov.evidenceIncomplete) {{
  const b = document.getElementById('incomplete-banner');
  b.classList.remove('hidden');
  b.innerHTML = '<strong>证据不完整：</strong><ul>' +
    cov.evidenceIncompleteReasons.map(r => `<li>${{r}}</li>`).join('') + '</ul>';
}}

const cards = [
  ['L0 静态覆盖', cov.byLayer.static.label, `失败 ${{cov.byLayer.static.failed}} | 待复核 ${{cov.byLayer.static.review}}`],
  ['L1 设备覆盖', cov.byLayer.device.label, `失败 ${{cov.byLayer.device.failed}} | 阻塞/未跑 ${{cov.byLayer.device.blocked}}`],
  ['L2 人工验收', cov.byLayer.manual.label, `待人工判定 ${{cov.byLayer.manual.blocked}}`],
  ['核心矩阵 / 两两组合', `${{DATA.summary.coreCount}} 组`, `合法值对 ${{cov.pairwise.coveredValidPairs}}/${{cov.pairwise.totalValidPairs}} (漏 ${{cov.pairwise.uncoveredCount}})`],
];
document.getElementById('summary-cards').innerHTML = cards.map(([t, v, s]) =>
  `<div class="card"><h3>${{t}}</h3><div class="big">${{v}}</div><div class="meta">${{s}}</div></div>`
).join('');

function esc(s) {{
  return String(s ?? '').replace(/[&<>"]/g, c => ({{'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}}[c]));
}}

function renderChecks() {{
  const layer = document.getElementById('f-layer').value;
  const status = document.getElementById('f-status').value;
  const cat = document.getElementById('f-category').value;
  const q = document.getElementById('f-query').value.trim().toLowerCase();
  const rows = DATA.results.filter(r =>
    (!layer || r.layer === layer) &&
    (!status || r.status === status) &&
    (!cat || r.category === cat) &&
    (!q || (r.checkId + ' ' + r.ruleRef + ' ' + r.reason).toLowerCase().includes(q))
  );
  document.getElementById('f-count').textContent = `显示 ${{rows.length}} / ${{DATA.results.length}} 项`;
  document.getElementById('checks-body').innerHTML = rows.map(r => {{
    const detail = JSON.stringify({{source: r.source, evidence: r.evidence, steps: r.steps, originTrace: r.originTrace}}, null, 2);
    return `<tr>
      <td><code>${{esc(r.checkId)}}</code></td>
      <td>${{esc(r.layer)}}</td>
      <td>${{esc(r.ruleRef)}}</td>
      <td class="st-${{esc(r.status)}}">${{esc(r.status)}}</td>
      <td><code>${{esc(typeof r.actual === 'object' ? JSON.stringify(r.actual) : r.actual)}} ${{esc(r.unit)}}</code></td>
      <td>${{esc(r.reason)}}<details><summary>来源与复现</summary><pre>${{esc(detail)}}</pre></details></td>
    </tr>`;
  }}).join('');
}}

['f-layer','f-status','f-category','f-query'].forEach(id =>
  document.getElementById(id).addEventListener('input', renderChecks)
);
renderChecks();

function renderList(elId, title, list) {{
  const el = document.getElementById(elId);
  if (!list || !list.length) {{
    el.innerHTML = `<h3>${{title}}</h3><p class="meta">当前批次暂无此视图对比样本（需同环境或多屏幕/多版本输入）。</p>`;
    return;
  }}
  el.innerHTML = `<h3>${{title}}（${{list.length}} 条）</h3><pre>${{esc(JSON.stringify(list, null, 2))}}</pre>`;
}}
renderList('crossTheme-box', '同组件跨主题视图（共享规则与允许差异）', DATA.crossViews.crossTheme);
renderList('crossScreen-box', '同主题跨屏幕视图（几何与安全区约束）', DATA.crossViews.crossScreen);
renderList('crossVersion-box', '同主题跨版本视图（仅同环境同样本回归）', DATA.crossViews.crossVersion);
renderList('metrics-box', '性能采样指标（metrics.jsonl）', DATA.metrics);

document.querySelectorAll('.tab').forEach(btn => btn.addEventListener('click', () => {{
  document.querySelectorAll('.tab').forEach(b => b.classList.remove('active'));
  btn.classList.add('active');
  const view = btn.dataset.view;
  ['checks','crossTheme','crossScreen','crossVersion','metrics'].forEach(v =>
    document.getElementById('view-' + v).classList.toggle('hidden', v !== view)
  );
}}));
</script>
</body>
</html>
"""
