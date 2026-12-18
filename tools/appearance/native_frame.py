"""原生外框的公开稳定契约；不枚举扩展提供方，只接受其主动声明的稳定逻辑 ID。"""
from __future__ import annotations

import re

CAPABILITY = "page.native_frame_v1"
PREFIX = "native.frame."
PROVIDER = re.compile(r"ext\.[a-z][a-z0-9_]{0,31}\.[a-z][a-z0-9_]{0,47}")
PAGES = (
    "video.detail", "search.main", "message.center", "user.profile", "user.myspace", "downloads.list",
    "home.recommend", "dynamic.feed", "favorite.folders", "favorite.videos", "user.history",
    "home.popular", "home.ranking", "home.precious", "home.hotsearch", "home.live", "home.bangumi",
    "home.follow", "home.watch_later", "home.timeline", "dynamic.detail", "reply.detail", "article.detail", "live.detail",
)
DOCKABLE = ("video.detail", "user.profile", "user.myspace", "message.center", "dynamic.detail")
COLORS = ("$background", "$surface", "$card")


def inventory():
    return {"requires": CAPABILITY, "prefix": PREFIX, "pages": [
        {"id": p, "regions": ["header", "body"], "bottomHeader": p in DOCKABLE} for p in PAGES
    ], "syntheticProvider": "ext.example.catalog", "extensionPattern": PROVIDER.pattern,
        "headerOptions": {"gravity": ["start", "center", "end"], "minHeightDp": [28, 48]},
        "missingProvider": "native", "contentSource": "host-only"}


def validate_native_frame(doc, key, requires):
    actual = doc.get("target") if isinstance(doc, dict) else None
    if not key.startswith(PREFIX) and not (isinstance(actual,str) and actual.startswith(PREFIX)):
        return []

    def fields(o, allowed):
        if not isinstance(o,dict) or not o.keys() <= set(allowed):
            raise ValueError("未知字段或对象类型错误")

    def style(o):
        if "paddingHDp" in o:
            v = o["paddingHDp"]
            if type(v) not in (int, float) or not 0 <= v <= 12:
                raise ValueError("水平留白须为 0–12dp")
        if "bg" in o and o["bg"] not in COLORS:
            raise ValueError("只接受语义背景色")

    try:
        fields(doc,("dslVersion","target","root"))
        p = key[len(PREFIX):]
        if key != actual or CAPABILITY not in requires or type(doc.get("dslVersion")) is not int or doc["dslVersion"] != 2:
            raise ValueError("目标、能力或版本不匹配")
        if p not in PAGES and not PROVIDER.fullmatch(p):
            raise ValueError("页面不支持")
        r=doc.get("root")
        fields(r,("type","bg","paddingHDp","children")); style(r)
        nodes=r.get("children")
        if r.get("type") != "column" or not isinstance(nodes,list) or len(nodes)!=2:
            raise ValueError("须保留 header 和 body")
        order=[]
        for n in nodes:
            if isinstance(n,dict) and n.get("slot") == "header":
                fields(n,("type","slot","bg","paddingHDp","gravity","minHeightDp")); style(n)
                if "minHeightDp" in n and (type(n["minHeightDp"]) not in (int,float) or not 28 <= n["minHeightDp"] <= 48):
                    raise ValueError("页头最小高度须为 28–48dp")
                if "gravity" in n and n["gravity"] not in ("start","center","end"):
                    raise ValueError("标题对齐不支持")
            else:
                fields(n,("type","slot"))
            if n.get("type") != "slot" or n.get("slot") not in ("header","body"):
                raise ValueError("必须为原生槽位")
            order.append(n["slot"])
        if len(set(order))!=2 or (order[0]=="body" and p not in DOCKABLE):
            raise ValueError("重复槽位或页面不支持底部停靠")
    except ValueError as e:
        return [f"{key}: {e}"]
    return []
