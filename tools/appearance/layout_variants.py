"""同一布局的有界环境变体；只在已校验、同一目标下的视图树之间选择。"""
import re

CAPABILITY = "layout.variants_v1"
MAX_VARIANTS = 8
ALLOWED = {
    "shape": ("round", "square", "rect"),
    "orientation": ("portrait", "landscape", "square"),
    "text": ("normal", "large"),
    "power": ("normal", "saving"),
}


def branches(doc, declared, errors):
    """返回默认根和同目标替代根，供原有 DSL/动作/资源校验器逐个校验。"""
    if not isinstance(doc, dict) or "variants" not in doc:
        return [(None, doc)]
    if CAPABILITY not in declared:
        errors.append("布局变体必须在 manifest.requires 或 optional 声明 " + CAPABILITY)
    if (type(doc.get("dslVersion", 2)) is not int or doc.get("dslVersion", 2) != 2
            or not isinstance(doc.get("root"), dict)):
        errors.append("布局变体需要 DSL v2 和显式默认 root")
    vs = doc["variants"]
    if not isinstance(vs, list) or not 1 <= len(vs) <= MAX_VARIANTS:
        errors.append("variants 只能含 1–8 个变体")
        return []
    def slot_ids(root):
        stack, found, count = [root], set(), 0
        while stack and count <= 80:
            n = stack.pop()
            count += 1
            if not isinstance(n, dict):
                continue
            if n.get("type") == "slot" and isinstance(n.get("slot"), str):
                found.add(n["slot"])
            if isinstance(n.get("children"), list):
                stack.extend(n["children"][:32])
        return found
    base_slots = slot_ids(doc.get("root"))
    base = {k: v for k, v in doc.items() if k != "variants"}
    out, ids, predicates = [(None, base)], set(), set()
    for item in vs:
        if not isinstance(item, dict) or set(item) != {"id", "when", "root"}:
            errors.append("变体必须且仅包含 id、when、root")
            continue
        name, cond, root = item["id"], item["when"], item["root"]
        if (not isinstance(name, str) or not re.fullmatch("[a-z][a-z0-9_-]{0,31}", name)
                or name == "default" or name in ids):
            errors.append("无效或重复的布局变体 ID")
            continue
        ids.add(name)
        if (not isinstance(cond, dict) or not cond or any(
            k not in ALLOWED or v not in ALLOWED[k] for k, v in cond.items()
        )):
            errors.append(f"{name}: 无效的变体条件")
            continue
        predicate = tuple(sorted(cond.items()))
        if predicate in predicates:
            errors.append(f"{name}: 重复的变体条件")
        predicates.add(predicate)
        if not isinstance(root, dict):
            errors.append(f"{name}: root 必须是布局节点")
            continue
        if not base_slots.issubset(slot_ids(root)):
            errors.append(f"{name}: 变体必须保留默认布局的原生插槽")
        out.append((name, {**base, "root": root}))
    return out


def select(doc, *, shape, width, height, font_scale, low_power):
    """首个匹配项胜出，否则默认根。方向使用窗口宽高、不是物理 PPI 或可变边距。"""
    env = {"shape": shape, "text": "large" if font_scale >= 1.30 else "normal",
           "power": "saving" if low_power else "normal",
           "orientation": "landscape" if width > height else "portrait" if width < height else "square"}
    for item in doc.get("variants", ()):
        if all(env.get(k) == v for k, v in item["when"].items()):
            return item["id"], item["root"]
    return "default", doc.get("root", doc)
