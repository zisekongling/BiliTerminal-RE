"""`.rebtheme` 主题包作者工具链（Schema v1，零第三方依赖）。

子命令：validate（校验）、pack（打包）、init（生成骨架）、inspect（查看摘要）、
diff（比较两个主题）、unpack（解包为可编辑目录）。
"""
from native_modules import GLYPH_CAP, VALIDATORS as NATIVE_CAPS, validate_glyph, validate_modules
from module_mix import validate_module_exports
from dashboard import CAPABILITY as DASHBOARD_CAPABILITY, validate_dashboard
from list_surface import CAPABILITY as LIST_SURFACE_CAPABILITY, validate_list_surface
from native_frame import CAPABILITY as NATIVE_FRAME_CAPABILITY, validate_native_frame
from corner_shortcuts import CAPABILITY as CORNER_SHORTCUTS_CAPABILITY, validate_corner_shortcuts
from in_app_notice import CAPABILITY as IN_APP_NOTICE_CAPABILITY, SHAKE as NOTICE_SHAKE_CAPABILITY, validate_notice
from dialog_presentation import CAPABILITY as DIALOG_CAPABILITY, validate_dialog_presentation
from message_composer import CAPABILITY as MESSAGE_COMPOSER_CAPABILITY, validate_message_composer
from settings_form import validate_settings_form
from scroll_overlay import CAPABILITY as SCROLL_OVERLAY_CAPABILITY, validate_scroll_overlay
from hardware_input import CAPABILITY as HARDWARE_INPUT_CAPABILITY, validate_hardware_input
from watch_comfort import check_watch_comfort
from menu_surface import CAPABILITY as MENU_SURFACE_CAPABILITY, FAN_CAPABILITY, validate_menu_surface
from player_hud import CONTROL_ACTIONS, CONTROL_CAP, HUD_ACTIONS, HUD_CAPABILITY, valid_control_targets, validate_hud_layout
from layout_variants import CAPABILITY as VARIANTS_CAPABILITY, branches as variant_branches

import argparse
import hashlib
import io
import json
import re
import shutil
import zipfile
from pathlib import Path

SUPPORTED_SCHEMA_VERSION = 1
MAX_ENTRIES = 256
MAX_SINGLE_FILE_BYTES = 4 * 1024 * 1024
MAX_TOTAL_UNCOMPRESSED_BYTES = 16 * 1024 * 1024
MAX_COMPRESSION_RATIO = 50.0
MAX_JSON_DEPTH = 16

FORBIDDEN_EXTENSIONS = {
    ".dex", ".apk", ".so", ".jar", ".class", ".js", ".mjs", ".cjs",
    ".lua", ".sh", ".bat", ".cmd", ".ps1", ".py", ".exe", ".dll", ".dylib",
}
SENSITIVE_TOKENS = ("SESSDATA", "bili_jct", "DedeUserID", "/storage/emulated/", "/data/user/", "C:\\Users\\")
ID_RE = re.compile(r"^[a-z0-9]+(\.[a-z0-9_-]+)+$")
COLOR_RE = re.compile(r"^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")
SPECIAL_SEMANTICS = {"@inherit", "@follow", "@off", "@reset"}

KNOWN_HOST_CAPABILITIES = {
    *NATIVE_CAPS, GLYPH_CAP,
    "colors.semantic",
    "typography.scale",
    "shapes.radius",
    "shapes.stroke",
    "effects.glass",
    "effects.ambient_glow",
    "effects.background_scrim",
    IN_APP_NOTICE_CAPABILITY,
    NOTICE_SHAKE_CAPABILITY,
    "layout.template",
    "layout.dsl_v2",
    "theme.partial_v1",
    HUD_CAPABILITY,
    CONTROL_CAP,
    MENU_SURFACE_CAPABILITY,
    FAN_CAPABILITY,
    DIALOG_CAPABILITY,
    CORNER_SHORTCUTS_CAPABILITY,
    MESSAGE_COMPOSER_CAPABILITY,
    SCROLL_OVERLAY_CAPABILITY,
    HARDWARE_INPUT_CAPABILITY,
    "watch.comfort_v1",
    LIST_SURFACE_CAPABILITY,
    NATIVE_FRAME_CAPABILITY,
    DASHBOARD_CAPABILITY,
    VARIANTS_CAPABILITY,
    "motion.transition",
    "settings.declarative",
    "settings.form_v1",
    "theme.module_mix_v1",
    "scope.page",
    "scope.component",
}

ALLOWED_SCOPES = {"global", "module", "page", "region", "component"}
ALLOWED_SETTING_TYPES = {"switch", "single_choice", "slider", "number", "color", "image", "font", "section"}
ALLOWED_DSL_NODE_TYPES = {
    "column", "row", "stack", "grid", "radial", "seek", "card", "text", "image", "svg", "button", "spacer", "slot"
}
ALLOWED_DSL_ACTIONS = {
    "@action/back",
    "@action/open_menu",
    "@action/open_search",
    "@action/open_recommend",
    "@action/open_history",
    "@action/open_downloads",
    "@action/open_dynamic",
    "@action/open_myspace",
    "@action/open_settings",
    "@action/open_theme_manager",
    "@action/refresh",
}
MAX_DSL_DEPTH = 12
MAX_DSL_NODES = 80


def _validate_dsl_layout(doc, file_label, errors, declared=(), target=""):
    if not isinstance(doc, dict):
        errors.append(f"{file_label}: Layout DSL 必须是 JSON 对象")
        return
    ver = doc.get("dslVersion", 2)
    if ver not in (1, 2):
        errors.append(f"{file_label}: 不支持的 dslVersion={ver!r}")
    root = doc.get("root", doc)
    counter = [0]

    def walk(node, depth, path):
        if depth > MAX_DSL_DEPTH:
            errors.append(f"{file_label}:{path}: 深度超过上限 {MAX_DSL_DEPTH}")
            return
        if not isinstance(node, dict):
            errors.append(f"{file_label}:{path}: 节点必须是对象")
            return
        errors.extend(validate_glyph(node, target, declared))
        counter[0] += 1
        if counter[0] > MAX_DSL_NODES:
            errors.append(f"{file_label}:{path}: 节点总数超过上限 {MAX_DSL_NODES}")
            return
        ntype = str(node.get("type", "")).strip().lower()
        if ntype not in ALLOWED_DSL_NODE_TYPES:
            errors.append(f"{file_label}:{path}: 不支持的节点类型 {ntype!r}")
            return
        act = node.get("action")
        if act is not None and str(act).strip() not in ("", *ALLOWED_DSL_ACTIONS, *CONTROL_ACTIONS):
            errors.append(f"{file_label}:{path}: 不允许的宿主动作 {act!r}")
        svg_asset = node.get("svgAsset")
        if svg_asset is not None:
            s = str(svg_asset).strip()
            if s and (not s.startswith("assets/icons/") or ".." in s or not s.lower().endswith(".svg")):
                errors.append(f"{file_label}:{path}: 非法 svgAsset 路径 {s!r}")
        if ntype == "slot" and not str(node.get("slot", "")).strip():
            errors.append(f"{file_label}:{path}: slot 节点缺少 slot 字段")
        children = node.get("children") or []
        if not isinstance(children, list):
            errors.append(f"{file_label}:{path}: children 必须是数组")
            return
        for idx, ch in enumerate(children):
            walk(ch, depth + 1, f"{path}.children[{idx}]")

    walk(root, 1, "root")


def _json_depth(obj, depth=0):
    if depth > MAX_JSON_DEPTH:
        return depth
    if isinstance(obj, dict):
        return max((_json_depth(v, depth + 1) for v in obj.values()), default=depth + 1)
    if isinstance(obj, list):
        return max((_json_depth(v, depth + 1) for v in obj), default=depth + 1)
    return depth


def _check_color(val, path, errors):
    if isinstance(val, str) and (val in SPECIAL_SEMANTICS or val.startswith("$color.") or val.startswith("$setting.")):
        return
    if not isinstance(val, str) or not COLOR_RE.match(val):
        errors.append(f"{path}: 非法颜色值 {val!r}")


def _check_dp_range(val, low, high, path, errors):
    if isinstance(val, str) and (val in SPECIAL_SEMANTICS or val.startswith("$setting.")):
        return
    if isinstance(val, str) and val.endswith("dp"):
        raw = val[:-2]
        try:
            num = float(raw)
        except ValueError:
            errors.append(f"{path}: 非法 dp 数值 {val!r}")
            return
    elif isinstance(val, (int, float)) and not isinstance(val, bool):
        num = float(val)
    else:
        errors.append(f"{path}: 期望数值或 dp，实际 {val!r}")
        return
    if num < low or num > high:
        errors.append(f"{path}: 超出允许范围 [{low}, {high}]，实际 {num}")


def _check_sp_range(val, low, high, path, errors):
    if isinstance(val, str) and (val in SPECIAL_SEMANTICS or val.startswith("$setting.")):
        return
    if isinstance(val, str) and val.endswith("sp"):
        try:
            num = float(val[:-2])
        except ValueError:
            errors.append(f"{path}: 非法 sp 数值 {val!r}")
            return
    elif isinstance(val, (int, float)) and not isinstance(val, bool):
        num = float(val)
    else:
        errors.append(f"{path}: 期望数值或 sp，实际 {val!r}")
        return
    if num < low or num > high:
        errors.append(f"{path}: 超出允许范围 [{low}, {high}]，实际 {num}")


def _validate_design_tokens(tokens, prefix, errors):
    """校验一组 DesignTokens（顶层暗色、light 亮色、pages.<id> 共用）。

    取值范围与宿主 ThemeValidator.validateTokens 保持一致；`@inherit` 等语义值与
    `$setting.` 绑定不做数值检查。
    """
    if not isinstance(tokens, dict):
        errors.append(f"{prefix}: 必须是 JSON 对象")
        return
    colors = tokens.get("colors")
    if isinstance(colors, dict):
        for k, v in colors.items():
            _check_color(v, f"{prefix}.colors.{k}", errors)
    elif colors is not None:
        errors.append(f"{prefix}.colors: 必须是 JSON 对象")
    shapes = tokens.get("shapes")
    if isinstance(shapes, dict):
        for k, v in shapes.items():
            if "stroke" in k.lower():
                _check_dp_range(v, 0, 8, f"{prefix}.shapes.{k}", errors)
            else:
                _check_dp_range(v, 0, 999, f"{prefix}.shapes.{k}", errors)
    elif shapes is not None:
        errors.append(f"{prefix}.shapes: 必须是 JSON 对象")
    typography = tokens.get("typography")
    if isinstance(typography, dict):
        for k, v in typography.items():
            if k == "lineSpacingMultiplier":
                if isinstance(v, str) and (v in SPECIAL_SEMANTICS or v.startswith("$setting.")):
                    continue
                if isinstance(v, bool) or not isinstance(v, (int, float)) or not (0.7 <= float(v) <= 2.0):
                    errors.append(f"{prefix}.typography.lineSpacingMultiplier 超出 [0.7, 2.0]: {v!r}")
            elif k.endswith("Sp"):
                _check_sp_range(v, 8, 32, f"{prefix}.typography.{k}", errors)
    elif typography is not None:
        errors.append(f"{prefix}.typography: 必须是 JSON 对象")
    effects = tokens.get("effects")
    if isinstance(effects, dict):
        for k in ("glassEnabled", "ambientGlowEnabled"):
            v = effects.get(k)
            if v is None or (isinstance(v, str) and v in SPECIAL_SEMANTICS):
                continue
            if not isinstance(v, bool):
                errors.append(f"{prefix}.effects.{k}: 期望布尔值或语义值，实际 {v!r}")
        if "backgroundScrimPercent" in effects:
            v = effects.get("backgroundScrimPercent")
            if not (isinstance(v, str) and (v in SPECIAL_SEMANTICS or v.startswith("$setting."))):
                if isinstance(v, bool) or not isinstance(v, int) or not (0 <= v <= 100):
                    errors.append(f"{prefix}.effects.backgroundScrimPercent 超出 [0, 100] 整数范围: {v!r}")
        bg = effects.get("backgroundAsset")
        if isinstance(bg, str) and bg and bg not in SPECIAL_SEMANTICS and not bg.startswith("$setting."):
            if not bg.startswith("assets/") or ".." in bg or "\\" in bg:
                errors.append(f"{prefix}.effects.backgroundAsset 路径非法: {bg!r}")
    elif effects is not None:
        errors.append(f"{prefix}.effects: 必须是 JSON 对象")
    components = tokens.get("components")
    if components is not None and not isinstance(components, dict):
        errors.append(f"{prefix}.components: 必须是 JSON 对象")


def validate_manifest_and_theme(manifest, theme, known_capabilities=None, allowed_pages=None):
    """校验解码后的 manifest 与 theme JSON，返回 (errors, warnings)。"""
    errors, warnings = [], []
    caps = known_capabilities if known_capabilities is not None else KNOWN_HOST_CAPABILITIES

    if not isinstance(manifest, dict):
        return ["manifest.json 必须是 JSON 对象"], warnings
    if not isinstance(theme, dict):
        return ["theme.json 必须是 JSON 对象"], warnings

    errors.extend(validate_modules(manifest, theme))
    errors.extend(check_watch_comfort(manifest, theme))
    if _json_depth(manifest) > MAX_JSON_DEPTH or _json_depth(theme) > MAX_JSON_DEPTH:
        errors.append(f"JSON 嵌套深度超过上限 {MAX_JSON_DEPTH}")

    errors.extend(validate_message_composer(theme, manifest.get("requires", [])))
    errors.extend(validate_scroll_overlay(theme, manifest.get("requires", [])))

    # manifest 校验
    if manifest.get("schemaVersion") != SUPPORTED_SCHEMA_VERSION:
        errors.append(f"不支持的 schemaVersion: {manifest.get('schemaVersion')!r}")
    tid = manifest.get("id", "")
    if not isinstance(tid, str) or not ID_RE.match(tid):
        errors.append(f"非法主题 id: {tid!r}")
    for field in ("name", "author", "version"):
        v = manifest.get(field)
        if not isinstance(v, str) or not (1 <= len(v.strip()) <= 64):
            errors.append(f"manifest.{field} 缺失或长度非法")

    extends = manifest.get("extends")
    if isinstance(manifest.get("requires"), list) and "theme.partial_v1" in manifest["requires"] and not extends:
        errors.append("局部覆盖包必须声明 manifest.extends")
    if isinstance(manifest.get("optional"), list) and "theme.partial_v1" in manifest["optional"]:
        errors.append("局部覆盖须声明为 requires，不能静默降级")
    if extends is not None:
        if not isinstance(extends, str) or not ID_RE.match(extends):
            errors.append(f"manifest.extends 非法: {extends!r}")
        elif extends == tid:
            errors.append(f"循环继承：主题 {tid} 不能继承自身")

    for req in manifest.get("requires", []):
        if req not in caps:
            errors.append(f"未知必需能力: {req}")
    for opt in manifest.get("optional", []):
        if opt not in caps:
            warnings.append(f"未知可选能力（将静态回退）: {opt}")

    errors.extend(validate_module_exports(manifest, theme))
    scopes = manifest.get("supportedScopes", [])
    if scopes:
        bad_scopes = [s for s in scopes if s not in ALLOWED_SCOPES]
        if bad_scopes:
            errors.append(f"非法作用域声明: {bad_scopes}")

    errors.extend(validate_dialog_presentation(manifest, theme))

    # theme 校验（暗色 tokens；light 存在时同样按宿主规则校验亮色 tokens）
    validate_hardware_input(manifest, theme, errors)
    errors.extend(validate_dashboard(manifest, theme))
    _validate_design_tokens(theme, "theme", errors)
    if "light" in theme and theme["light"] is not None:
        _validate_design_tokens(theme["light"], "light", errors)

    errors.extend(validate_corner_shortcuts(theme, manifest))
    errors.extend(validate_notice(manifest, theme))

    # 主题专属设置校验
    errors.extend(validate_settings_form(theme.get("settings"), manifest.get("requires", [])))
    setting_ids = set()
    for idx, item in enumerate(theme.get("settings") or []):
        sid = item.get("id")
        stype = item.get("type")
        if not isinstance(sid, str) or not re.match(r"^[a-zA-Z0-9_.-]+$", sid):
            errors.append(f"settings[{idx}].id 非法: {sid!r}")
        elif sid in setting_ids:
            errors.append(f"settings[{idx}].id 重复: {sid}")
        else:
            setting_ids.add(sid)
        if stype not in ALLOWED_SETTING_TYPES:
            errors.append(f"settings[{idx}].type 不支持: {stype!r}")
        if stype == "slider":
            lo, hi, default = item.get("min"), item.get("max"), item.get("default")
            if not all(isinstance(x, (int, float)) for x in (lo, hi, default)) or lo >= hi or not (lo <= default <= hi):
                errors.append(f"settings[{idx}] slider 范围或默认值非法")
        bind = item.get("bindTarget", "")
        if isinstance(bind, str) and (bind.startswith("global.") or bind.startswith("prefs.")):
            errors.append(f"settings[{idx}] 禁止直接绑定宿主全局偏好: {bind}")

    # 页面覆盖边界检查（禁止跨页动作或隐藏必留入口）
    for page_id, page_def in (theme.get("pages") or {}).items():
        if allowed_pages is not None and page_id not in allowed_pages:
            errors.append(f"pages.{page_id}: 未登记的页面 ID")
        if not isinstance(page_def, dict):
            errors.append(f"pages.{page_id}: 必须是对象")
            continue
        if page_def.get("addActions") or page_def.get("newEntries"):
            errors.append(f"pages.{page_id}: 首版主题禁止新增功能入口或跨页操作")
        hidden = set(page_def.get("hiddenComponents") or [])
        if "back_button" in hidden or "topbar_back" in hidden:
            errors.append(f"pages.{page_id}: 禁止隐藏必留返回入口")
        # 页面级 tokens 与顶层同构，同样做范围校验
        _validate_design_tokens(page_def, f"pages.{page_id}", errors)

    # 敏感信息脱敏检查
    dumped = json.dumps(manifest, ensure_ascii=False) + "\n" + json.dumps(theme, ensure_ascii=False)
    for token in SENSITIVE_TOKENS:
        if token in dumped:
            errors.append(f"包含禁止导出的敏感字段或本机绝对路径: {token}")

    return errors, warnings


def validate_rebtheme_zip(zip_path_or_bytes):
    """校验 `.rebtheme` ZIP 容器安全与协议合规性，返回 dict(ok, errors, warnings, manifest, theme)。"""
    errors, warnings = [], []
    src = io.BytesIO(zip_path_or_bytes) if isinstance(zip_path_or_bytes, (bytes, bytearray)) else zip_path_or_bytes
    try:
        zf = zipfile.ZipFile(src, "r")
    except zipfile.BadZipFile as exc:
        return dict(ok=False, errors=[f"损坏的 ZIP 包: {exc}"], warnings=[], manifest=None, theme=None)

    with zf:
        infos = zf.infolist()
        if len(infos) > MAX_ENTRIES:
            return dict(ok=False, errors=[f"条目数量超限: {len(infos)} > {MAX_ENTRIES}"],
                        warnings=[], manifest=None, theme=None)

        seen_names = set()
        total_uncompressed = 0
        payloads = {}

        for info in infos:
            name = info.filename
            if name.endswith("/"):
                continue
            # 路径安全：拒绝绝对路径、反斜杠、.. 穿越、重复路径
            if name.startswith("/") or name.startswith("\\") or "\\" in name or re.match(r"^[a-zA-Z]:", name):
                errors.append(f"非法路径（绝对路径或反斜杠）: {name}")
                continue
            parts = name.split("/")
            if any(p in ("", ".", "..") for p in parts):
                errors.append(f"非法路径穿越: {name}")
                continue
            if name in seen_names:
                errors.append(f"ZIP 内存在重复条目: {name}")
                continue
            seen_names.add(name)

            ext = Path(name).suffix.lower()
            if ext in FORBIDDEN_EXTENSIONS:
                errors.append(f"禁止携带可执行或脚本文件: {name}")
                continue

            if info.file_size > MAX_SINGLE_FILE_BYTES:
                errors.append(f"单文件声明体积超限: {name} ({info.file_size} bytes)")
                continue
            if info.compress_size > 0 and (info.file_size / info.compress_size) > MAX_COMPRESSION_RATIO:
                errors.append(f"疑似压缩炸弹（压缩比过高）: {name}")
                continue

            # 实际读取时再次按字节上限防伪造头信息
            with zf.open(info, "r") as fp:
                chunk = fp.read(MAX_SINGLE_FILE_BYTES + 1)
            if len(chunk) > MAX_SINGLE_FILE_BYTES:
                errors.append(f"单文件实际解压超限: {name}")
                continue
            if ext == ".svg":
                svg_low = chunk.decode("utf-8", errors="replace").lower()
                if "<svg" not in svg_low or any(
                    bad in svg_low for bad in ("<!doctype", "<!entity", "<script", "<foreignobject", "javascript:")
                ):
                    errors.append(f"SVG 文件包含非法标签或脚本: {name}")
                    continue
            total_uncompressed += len(chunk)
            if total_uncompressed > MAX_TOTAL_UNCOMPRESSED_BYTES:
                errors.append(f"总解压体积超过上限 {MAX_TOTAL_UNCOMPRESSED_BYTES} bytes")
                break
            payloads[name] = chunk

    if "manifest.json" not in payloads:
        errors.append("缺少必填文件 manifest.json")
    if "theme.json" not in payloads:
        errors.append("缺少必填文件 theme.json")
    if errors:
        return dict(ok=False, errors=errors, warnings=warnings, manifest=None, theme=None)

    try:
        manifest = json.loads(payloads["manifest.json"].decode("utf-8"))
        theme = json.loads(payloads["theme.json"].decode("utf-8"))
    except Exception as exc:
        return dict(ok=False, errors=[f"JSON 解析失败: {exc}"], warnings=warnings, manifest=None, theme=None)

    m_errors, m_warnings = validate_manifest_and_theme(manifest, theme)
    errors.extend(m_errors)
    warnings.extend(m_warnings)

    # 校验 theme.json 声明的 layouts/*.json 存在且满足 Layout DSL v2 安全规范
    if not valid_control_targets(theme.get("layouts") or {}):
        errors.append("播放器控制层必须完整声明四个画面")
    for target_key, rel_path in (theme.get("layouts") or {}).items():
        if not isinstance(rel_path, str) or not rel_path.startswith("layouts/") or not rel_path.endswith(".json") or ".." in rel_path:
            errors.append(f"layouts.{target_key}: 路径非法 {rel_path!r}")
            continue
        if rel_path not in payloads:
            errors.append(f"layouts.{target_key}: 缺少布局文件 {rel_path}")
            continue
        try:
            dsl_doc = json.loads(payloads[rel_path].decode("utf-8"))
        except Exception as exc:
            errors.append(f"layouts.{target_key} ({rel_path}): JSON 解析失败: {exc}")
            continue
        req = manifest.get("requires", [])
        req = req if isinstance(req, list) else []
        opt = manifest.get("optional", [])
        settings = theme.get("settings", [])
        for name, view in variant_branches(dsl_doc, req + (opt if isinstance(opt, list) else []), errors):
            _validate_dsl_layout(view, rel_path if name is None else f"{rel_path}#{name}", errors,
                                 set(req) | set(manifest.get("optional", [])), target_key)
            errors.extend(validate_list_surface(view, target_key, req))
            errors.extend(validate_native_frame(view, target_key, req))
            errors.extend(validate_menu_surface(view, target_key, req))
            errors.extend(validate_hud_layout(view, target_key, req, settings if isinstance(settings, list) else []))

    return dict(ok=(len(errors) == 0), errors=errors, warnings=warnings, manifest=manifest, theme=theme)


def pack_directory(source_dir, output_file):
    """将主题源码目录打包为 `.rebtheme` 并立即自校验。"""
    src = Path(source_dir)
    out = Path(output_file)
    out.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(out, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        for file in sorted(src.rglob("*")):
            if file.is_file():
                arcname = file.relative_to(src).as_posix()
                zf.write(file, arcname=arcname)
    result = validate_rebtheme_zip(out)
    if not result["ok"]:
        out.unlink(missing_ok=True)
        raise ValueError("打包自校验失败: " + "; ".join(result["errors"]))
    return result


# ---------------------------------------------------------------------------
# 作者工具链：init / inspect / diff / unpack
# ---------------------------------------------------------------------------


def _zip_directory_bytes(source_dir):
    """把主题目录按打包口径读成内存 ZIP 字节，供目录校验与摘要复用。"""
    buf = io.BytesIO()
    src = Path(source_dir)
    with zipfile.ZipFile(buf, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        for file in sorted(src.rglob("*")):
            if file.is_file():
                zf.write(file, arcname=file.relative_to(src).as_posix())
    return buf.getvalue()


def _is_rebtheme_file(path):
    p = Path(path)
    return p.is_file() and p.suffix.lower() == ".rebtheme"


def validate_theme_path(path):
    """校验 `.rebtheme` 文件或主题源码目录，返回与 validate_rebtheme_zip 相同的 dict。"""
    p = Path(path)
    if p.is_dir():
        return validate_rebtheme_zip(_zip_directory_bytes(p))
    return validate_rebtheme_zip(p)


def init_theme(target_dir, theme_id, name, author, version="1.0.0",
               extends="builtin.material3", force=False):
    """在 target_dir 生成一个可通过校验的最小主题骨架（manifest.json + theme.json）。

    目录非空且未指定 force 时拒绝写入，避免覆盖作者已有文件。
    """
    out = Path(target_dir)
    manifest_path = out / "manifest.json"
    theme_path = out / "theme.json"
    if out.exists() and not out.is_dir():
        raise ValueError(f"目标路径不是目录: {out}")
    if not force and (manifest_path.exists() or theme_path.exists()):
        raise FileExistsError(f"目标目录已存在主题文件，使用 --force 覆盖: {out}")
    manifest = {
        "schemaVersion": SUPPORTED_SCHEMA_VERSION,
        "id": theme_id,
        "name": name,
        "author": author,
        "version": version,
        "extends": extends,
        "requires": ["colors.semantic"],
        "optional": [],
        "supportedScopes": ["global"],
    }
    theme = {
        "colors": {
            "primary": "#398BFF",
            "secondary": "#24C8D8",
        },
        "shapes": {
            "cardRadiusDp": "12dp",
        },
    }
    errors, warnings = validate_manifest_and_theme(manifest, theme)
    if errors:
        raise ValueError("生成的骨架未通过校验: " + "; ".join(errors))
    out.mkdir(parents=True, exist_ok=True)
    manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    theme_path.write_text(json.dumps(theme, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return dict(ok=True, dir=str(out), files=[manifest_path.name, theme_path.name],
                id=theme_id, warnings=warnings)


def _read_manifest_theme(path):
    """读取主题文件或目录里的 manifest/theme 原文与文件清单（不做校验）。"""
    p = Path(path)
    files = {}
    if p.is_dir():
        for f in sorted(p.rglob("*")):
            if f.is_file():
                files[f.relative_to(p).as_posix()] = f.read_bytes()
    else:
        try:
            with zipfile.ZipFile(p, "r") as zf:
                for info in zf.infolist():
                    if info.is_dir():
                        continue
                    with zf.open(info, "r") as fp:
                        files[info.filename] = fp.read()
        except (zipfile.BadZipFile, OSError):
            return {}, None, None
    try:
        manifest = json.loads(files["manifest.json"].decode("utf-8")) if "manifest.json" in files else None
        theme = json.loads(files["theme.json"].decode("utf-8")) if "theme.json" in files else None
    except (ValueError, UnicodeDecodeError):
        return files, None, None
    return files, manifest, theme


def inspect_theme(path):
    """返回主题摘要：校验结果、清单字段、各分区条目计数与素材清单。"""
    p = Path(path)
    res = validate_theme_path(p)
    files, manifest, theme = _read_manifest_theme(p)
    manifest = manifest or {}
    theme = theme or {}

    def _count(key):
        v = theme.get(key)
        return len(v) if isinstance(v, (dict, list)) else 0

    layouts = theme.get("layouts") if isinstance(theme.get("layouts"), dict) else {}
    icons = theme.get("icons") if isinstance(theme.get("icons"), dict) else {}
    pages = theme.get("pages") if isinstance(theme.get("pages"), dict) else {}
    assets = []
    for name in sorted(files):
        if name.startswith("assets/"):
            raw = files[name]
            assets.append(dict(path=name, bytes=len(raw),
                               sha256=hashlib.sha256(raw).hexdigest()[:12]))
    return dict(
        ok=res["ok"],
        errors=res["errors"],
        warnings=res["warnings"],
        format="directory" if p.is_dir() else "rebtheme",
        manifest=manifest,
        id=manifest.get("id", ""),
        name=manifest.get("name", ""),
        version=manifest.get("version", ""),
        author=manifest.get("author", ""),
        extends=manifest.get("extends"),
        requires=list(manifest.get("requires") or []),
        optional=list(manifest.get("optional") or []),
        counts=dict(
            colors=_count("colors"),
            shapes=_count("shapes"),
            typography=_count("typography"),
            effects=_count("effects"),
            hasLight=isinstance(theme.get("light"), dict),
            pages=len(pages),
            rules=_count("rules"),
            settings=_count("settings"),
            icons=len(icons),
            layouts=len(layouts),
            assets=len(assets),
        ),
        pages=sorted(pages.keys()),
        layouts=dict(sorted(layouts.items())),
        settings=[s.get("id") for s in (theme.get("settings") or []) if isinstance(s, dict)],
        assets=assets,
        files=sorted(files.keys()),
    )


_MISSING = "<缺失>"


def _diff_json(a, b, path, out):
    """递归比较两个 JSON 值，把叶子差异以 path/a/b 追加到 out。"""
    if type(a) is not type(b) and not (isinstance(a, (int, float)) and isinstance(b, (int, float))
                                       and not isinstance(a, bool) and not isinstance(b, bool)):
        out.append(dict(path=path, a=a, b=b))
        return
    if isinstance(a, dict):
        for k in sorted(set(a.keys()) | set(b.keys()), key=str):
            sub = f"{path}.{k}" if path else str(k)
            if k not in a:
                out.append(dict(path=sub, a=_MISSING, b=b[k]))
            elif k not in b:
                out.append(dict(path=sub, a=a[k], b=_MISSING))
            else:
                _diff_json(a[k], b[k], sub, out)
        return
    if isinstance(a, list):
        if a != b:
            out.append(dict(path=path, a=a, b=b))
        return
    if a != b:
        out.append(dict(path=path, a=a, b=b))


def diff_themes(path_a, path_b):
    """比较两个主题（目录或 .rebtheme）的清单、theme.json、布局文件与素材。"""
    files_a, manifest_a, theme_a = _read_manifest_theme(path_a)
    files_b, manifest_b, theme_b = _read_manifest_theme(path_b)
    changes = []
    if manifest_a != manifest_b:
        _diff_json(manifest_a or {}, manifest_b or {}, "manifest", changes)
    if theme_a != theme_b:
        _diff_json(theme_a or {}, theme_b or {}, "theme", changes)

    def _partition(files):
        layouts = {k: v for k, v in files.items() if k.startswith("layouts/")}
        assets = {k: v for k, v in files.items() if k.startswith("assets/")}
        return layouts, assets

    layouts_a, assets_a = _partition(files_a)
    layouts_b, assets_b = _partition(files_b)
    layout_changes = []
    for name in sorted(set(layouts_a) | set(layouts_b)):
        if name not in layouts_a:
            layout_changes.append(dict(path=name, status="added"))
        elif name not in layouts_b:
            layout_changes.append(dict(path=name, status="removed"))
        elif layouts_a[name] != layouts_b[name]:
            layout_changes.append(dict(path=name, status="changed"))
    asset_changes = []
    for name in sorted(set(assets_a) | set(assets_b)):
        if name not in assets_a:
            asset_changes.append(dict(path=name, status="added", bytes=len(assets_b[name])))
        elif name not in assets_b:
            asset_changes.append(dict(path=name, status="removed", bytes=len(assets_a[name])))
        elif assets_a[name] != assets_b[name]:
            asset_changes.append(dict(path=name, status="changed",
                                      bytesA=len(assets_a[name]), bytesB=len(assets_b[name])))
    other_a = set(files_a) - set(layouts_a) - set(assets_a) - {"manifest.json", "theme.json"}
    other_b = set(files_b) - set(layouts_b) - set(assets_b) - {"manifest.json", "theme.json"}
    other_changes = []
    for name in sorted(other_a | other_b):
        if name not in other_a:
            other_changes.append(dict(path=name, status="added"))
        elif name not in other_b:
            other_changes.append(dict(path=name, status="removed"))
        elif files_a[name] != files_b[name]:
            other_changes.append(dict(path=name, status="changed"))
    identical = not (changes or layout_changes or asset_changes or other_changes)
    return dict(identical=identical, changes=changes, layoutChanges=layout_changes,
                assetChanges=asset_changes, otherChanges=other_changes)


def unpack_rebtheme(package, target_dir, force=False):
    """校验通过后把 `.rebtheme` 安全解包为可编辑的主题源码目录。"""
    res = validate_rebtheme_zip(package)
    if not res["ok"]:
        raise ValueError("主题包未通过校验，拒绝解包: " + "; ".join(res["errors"]))
    out = Path(target_dir)
    if out.exists() and not out.is_dir():
        raise ValueError(f"目标路径不是目录: {out}")
    if out.is_dir() and any(out.iterdir()) and not force:
        raise FileExistsError(f"目标目录非空，使用 --force 覆盖: {out}")
    out.mkdir(parents=True, exist_ok=True)
    root = out.resolve()
    extracted = []
    with zipfile.ZipFile(package, "r") as zf:
        for info in zf.infolist():
            if info.is_dir():
                continue
            dest = (out / info.filename).resolve()
            if root not in dest.parents and dest != root:
                raise ValueError(f"非法路径穿越: {info.filename}")
            dest.parent.mkdir(parents=True, exist_ok=True)
            with zf.open(info, "r") as src, open(dest, "wb") as fp:
                shutil.copyfileobj(src, fp)
            extracted.append(info.filename)
    return dict(ok=True, dir=str(out), files=sorted(extracted))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="cmd", required=True)
    p_val = sub.add_parser("validate", help="校验 .rebtheme 文件或主题源码目录")
    p_val.add_argument("file")
    p_pack = sub.add_parser("pack", help="将目录打包为 .rebtheme")
    p_pack.add_argument("src_dir")
    p_pack.add_argument("out_file")
    p_init = sub.add_parser("init", help="生成一个最小主题源码骨架")
    p_init.add_argument("dir")
    p_init.add_argument("--id", required=True, dest="theme_id", help="主题 id，例如 org.example.ocean")
    p_init.add_argument("--name", required=True, help="主题显示名")
    p_init.add_argument("--author", required=True, help="作者")
    p_init.add_argument("--version", default="1.0.0")
    p_init.add_argument("--extends", default="builtin.material3", help="父主题 id")
    p_init.add_argument("--force", action="store_true", help="覆盖已存在的 manifest.json / theme.json")
    p_insp = sub.add_parser("inspect", help="查看主题摘要（校验结果、分区计数、素材）")
    p_insp.add_argument("path")
    p_diff = sub.add_parser("diff", help="比较两个主题的差异（有差异时退出码 1）")
    p_diff.add_argument("a")
    p_diff.add_argument("b")
    p_unpack = sub.add_parser("unpack", help="把 .rebtheme 解包为可编辑目录")
    p_unpack.add_argument("file")
    p_unpack.add_argument("dir")
    p_unpack.add_argument("--force", action="store_true", help="目标目录非空时仍解包")
    args = parser.parse_args()
    def _dump(obj):
        print(json.dumps(obj, ensure_ascii=False, indent=2))

    if args.cmd == "validate":
        res = validate_theme_path(args.file)
        _dump(dict(ok=res["ok"], errors=res["errors"], warnings=res["warnings"]))
        raise SystemExit(0 if res["ok"] else 1)
    if args.cmd == "pack":
        try:
            res = pack_directory(args.src_dir, args.out_file)
        except ValueError as exc:
            _dump(dict(ok=False, errors=[str(exc)]))
            raise SystemExit(1)
        _dump(dict(ok=res["ok"], warnings=res["warnings"], id=res["manifest"]["id"]))
        return
    if args.cmd == "init":
        try:
            res = init_theme(args.dir, args.theme_id, args.name, args.author,
                             version=args.version, extends=args.extends, force=args.force)
        except (ValueError, FileExistsError, OSError) as exc:
            _dump(dict(ok=False, errors=[str(exc)]))
            raise SystemExit(1)
        _dump(res)
        return
    if args.cmd == "inspect":
        res = inspect_theme(args.path)
        _dump(res)
        raise SystemExit(0 if res["ok"] else 1)
    if args.cmd == "diff":
        res = diff_themes(args.a, args.b)
        _dump(res)
        raise SystemExit(0 if res["identical"] else 1)
    if args.cmd == "unpack":
        try:
            res = unpack_rebtheme(args.file, args.dir, force=args.force)
        except (ValueError, FileExistsError, OSError, zipfile.BadZipFile) as exc:
            _dump(dict(ok=False, errors=[str(exc)]))
            raise SystemExit(1)
        _dump(res)
        return


if __name__ == "__main__":
    main()
