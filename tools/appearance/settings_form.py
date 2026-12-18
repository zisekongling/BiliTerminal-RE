"""settings.form_v1：受控分组与排序，字段只供宿主原生表单使用。"""
import re

CAPABILITY = "settings.form_v1"
SCOPES = ("global", "list", "player")


def validate_settings_form(settings, requires):
    if not isinstance(settings, list):
        return []
    rows = [row for row in settings if isinstance(row, dict)]
    if CAPABILITY not in (requires if isinstance(requires, list) else []):
        return ["settings.scope/orderGroup 需要声明 " + CAPABILITY] if any(
            "scope" in row or "orderGroup" in row for row in rows) else []
    errors = []
    if len(settings) > 64:
        errors.append("专属设置最多 64 项")
    groups = {}
    for row in rows:
        if "scope" in row and row["scope"] not in SCOPES:
            errors.append("设置 scope 非法")
        title, sid = row.get("title"), row.get("id")
        if not isinstance(title, str) or not title.strip() or len(title.encode("utf-16-le", "surrogatepass")) > 256 or not isinstance(sid, str) or len(sid) > 64:
            errors.append("设置标题或 ID 过长或为空")
        if "orderGroup" in row:
            group = row["orderGroup"]
            if not isinstance(group, str) or not re.fullmatch(r"[a-zA-Z0-9_-]{1,32}", group):
                errors.append("设置 orderGroup 非法")
                continue
            groups.setdefault(group, []).append(row)
    for name, members in groups.items():
        ranks = []
        for row in members:
            raw = str(row.get("default", ""))
            if re.fullmatch(r"[+\-]?[0-9]{1,10}", raw):
                ranks.append(int(raw))
        def valid_range(row):
            lo, hi = row.get("min"), row.get("max")
            return all(type(n) in (int, float) and -1e38 <= n <= 1e38 for n in (lo, hi)) and all(lo <= n <= hi for n in ranks)
        if (not 2 <= len(members) <= 12 or
                any(row.get("scope", "global") != members[0].get("scope", "global") for row in members) or
                len(set(ranks)) != len(members) or any(n < 0 or n > 1000 for n in ranks) or
                any(row.get("type") != "number" or "bindTarget" in row or not valid_range(row) for row in members)):
            errors.append(f"专属设置排序组 {name} 非法")
    return errors
