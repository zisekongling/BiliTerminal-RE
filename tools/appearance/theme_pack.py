"""`.rebtheme` 主题包校验与打包工具（Schema v1，零第三方依赖）。"""
import argparse
import io
import json
import re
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
    "colors.semantic",
    "typography.scale",
    "shapes.radius",
    "shapes.stroke",
    "effects.glass",
    "effects.ambient_glow",
    "effects.background_scrim",
    "layout.template",
    "layout.dsl_v2",
    "motion.transition",
    "settings.declarative",
    "scope.page",
    "scope.component",
}

ALLOWED_SCOPES = {"global", "module", "page", "region", "component"}
ALLOWED_SETTING_TYPES = {"switch", "single_choice", "slider", "number", "color", "image", "font", "section"}
ALLOWED_DSL_NODE_TYPES = {
    "column", "row", "stack", "grid", "card", "text", "image", "svg", "button", "spacer", "slot"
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


def _validate_dsl_layout(doc, file_label, errors):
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
        counter[0] += 1
        if counter[0] > MAX_DSL_NODES:
            errors.append(f"{file_label}:{path}: 节点总数超过上限 {MAX_DSL_NODES}")
            return
        ntype = str(node.get("type", "")).strip().lower()
        if ntype not in ALLOWED_DSL_NODE_TYPES:
            errors.append(f"{file_label}:{path}: 不支持的节点类型 {ntype!r}")
            return
        act = node.get("action")
        if act is not None and str(act).strip() not in ("", *ALLOWED_DSL_ACTIONS):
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
    if val in SPECIAL_SEMANTICS or (isinstance(val, str) and (val.startswith("$color.") or val.startswith("$setting."))):
        return
    if not isinstance(val, str) or not COLOR_RE.match(val):
        errors.append(f"{path}: 非法颜色值 {val!r}")


def _check_dp_range(val, low, high, path, errors):
    if val in SPECIAL_SEMANTICS or (isinstance(val, str) and val.startswith("$setting.")):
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
    if val in SPECIAL_SEMANTICS or (isinstance(val, str) and val.startswith("$setting.")):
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


def validate_manifest_and_theme(manifest, theme, known_capabilities=None, allowed_pages=None):
    """校验解码后的 manifest 与 theme JSON，返回 (errors, warnings)。"""
    errors, warnings = [], []
    caps = known_capabilities if known_capabilities is not None else KNOWN_HOST_CAPABILITIES

    if not isinstance(manifest, dict):
        return ["manifest.json 必须是 JSON 对象"], warnings
    if not isinstance(theme, dict):
        return ["theme.json 必须是 JSON 对象"], warnings

    if _json_depth(manifest) > MAX_JSON_DEPTH or _json_depth(theme) > MAX_JSON_DEPTH:
        errors.append(f"JSON 嵌套深度超过上限 {MAX_JSON_DEPTH}")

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

    scopes = manifest.get("supportedScopes", [])
    if scopes:
        bad_scopes = [s for s in scopes if s not in ALLOWED_SCOPES]
        if bad_scopes:
            errors.append(f"非法作用域声明: {bad_scopes}")

    # theme 校验
    for k, v in (theme.get("colors") or {}).items():
        _check_color(v, f"colors.{k}", errors)
    for k, v in (theme.get("shapes") or {}).items():
        if "stroke" in k.lower():
            _check_dp_range(v, 0, 8, f"shapes.{k}", errors)
        else:
            _check_dp_range(v, 0, 999, f"shapes.{k}", errors)
    for k, v in (theme.get("typography") or {}).items():
        if k == "lineSpacingMultiplier":
            if v not in SPECIAL_SEMANTICS:
                if not isinstance(v, (int, float)) or not (0.7 <= float(v) <= 2.0):
                    errors.append(f"typography.lineSpacingMultiplier 超出 [0.7, 2.0]: {v!r}")
        elif k.endswith("Sp"):
            _check_sp_range(v, 8, 32, f"typography.{k}", errors)

    # 主题专属设置校验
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
        _validate_dsl_layout(dsl_doc, rel_path, errors)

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


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="cmd", required=True)
    p_val = sub.add_parser("validate", help="校验 .rebtheme 文件")
    p_val.add_argument("file")
    p_pack = sub.add_parser("pack", help="将目录打包为 .rebtheme")
    p_pack.add_argument("src_dir")
    p_pack.add_argument("out_file")
    args = parser.parse_args()
    if args.cmd == "validate":
        res = validate_rebtheme_zip(args.file)
        print(json.dumps(dict(ok=res["ok"], errors=res["errors"], warnings=res["warnings"]),
                         ensure_ascii=False, indent=2))
        raise SystemExit(0 if res["ok"] else 1)
    res = pack_directory(args.src_dir, args.out_file)
    print(json.dumps(dict(ok=res["ok"], warnings=res["warnings"], id=res["manifest"]["id"]),
                     ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
