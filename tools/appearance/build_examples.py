"""生成并校验 P6 规定的 7 套真实示例 `.rebtheme` 主题包（零第三方依赖）。"""
import argparse
import json
import struct
import zlib
from pathlib import Path

import theme_pack


def _encode_png_rgba(width, height, rgba_rows):
    """纯标准库生成无版权依赖的标准 RGBA PNG 字节流（零第三方依赖）。"""
    def chunk(tag, data):
        crc = zlib.crc32(tag + data) & 0xFFFFFFFF
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", crc)

    raw = bytearray()
    for row in rgba_rows:
        raw.append(0)  # filter type 0
        raw.extend(row)
    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    return (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", ihdr)
        + chunk(b"IDAT", zlib.compress(bytes(raw), level=6))
        + chunk(b"IEND", b"")
    )


def _generate_cyber_horizon_png(size=480):
    """生成 480×480 深星夜底 × 电青细纬线 × 品红角标的赛博地平线背景图。"""
    bg_top = (0x05, 0x08, 0x11)
    bg_bot = (0x0B, 0x16, 0x2C)
    cyan_line = bytes((0x0A, 0x3D, 0x4E, 0xFF))
    pink_mark = bytes((0xFF, 0x2E, 0x93, 0xFF))
    cyan_mark = bytes((0x00, 0xF0, 0xFF, 0xFF))
    rows = []
    for y in range(size):
        t = y / float(size - 1)
        r = int(bg_top[0] + (bg_bot[0] - bg_top[0]) * t)
        g = int(bg_top[1] + (bg_bot[1] - bg_top[1]) * t)
        b = int(bg_top[2] + (bg_bot[2] - bg_top[2]) * t)
        base = bytes((r, g, b, 0xFF))
        row = bytearray()
        is_h = (y % 40 == 0)
        is_edge_y = (y < 4 or y >= size - 4)
        for x in range(size):
            is_v = (x % 40 == 0)
            is_edge_x = (x < 4 or x >= size - 4)
            if (x < 22 or x >= size - 22) and (y < 22 or y >= size - 22) and (is_edge_x or is_edge_y):
                row.extend(pink_mark if (x < 22) == (y < 22) else cyan_mark)
            elif is_h or is_v:
                row.extend(cyan_line)
            else:
                row.extend(base)
        rows.append(row)
    return _encode_png_rgba(size, size, rows)


def _svg_bytes(body):
    return ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">\n' + body + '\n</svg>\n').encode("utf-8")


def _generate_cyber_bolt_svg():
    return _svg_bytes(
        '  <path d="M13 2 L4 14 L11 14 L10 22 L20 10 L13 10 Z" fill="$primary" stroke="$secondary" stroke-width="1.2"/>'
    )


def _generate_cyber_menu_svg():
    return _svg_bytes(
        '  <rect x="3" y="3" width="7.5" height="7.5" rx="2" fill="$primary"/>\n'
        '  <rect x="13.5" y="3" width="7.5" height="7.5" rx="2" fill="$secondary"/>\n'
        '  <rect x="3" y="13.5" width="7.5" height="7.5" rx="2" fill="$secondary"/>\n'
        '  <rect x="13.5" y="13.5" width="7.5" height="7.5" rx="2" fill="$primary"/>'
    )


def _generate_cyber_search_svg():
    return _svg_bytes(
        '  <circle cx="10.5" cy="10.5" r="6.5" fill="none" stroke="$primary" stroke-width="2.2"/>\n'
        '  <line x1="15.5" y1="15.5" x2="21" y2="21" stroke="$secondary" stroke-width="2.4"/>'
    )


def _generate_cyber_vault_svg():
    return _svg_bytes(
        '  <rect x="4" y="4" width="16" height="16" rx="3" fill="none" stroke="$primary" stroke-width="2"/>\n'
        '  <line x1="7.5" y1="9.5" x2="16.5" y2="9.5" stroke="$secondary" stroke-width="2"/>\n'
        '  <line x1="7.5" y1="14.5" x2="13.5" y2="14.5" stroke="$primary" stroke-width="2"/>'
    )


def _generate_cyber_history_svg():
    return _svg_bytes(
        '  <circle cx="12" cy="12" r="8.5" fill="none" stroke="$primary" stroke-width="2"/>\n'
        '  <path d="M12 7 L12 12 L16 14.5" fill="none" stroke="$secondary" stroke-width="2"/>'
    )


def _generate_cyber_refresh_svg():
    return _svg_bytes(
        '  <path d="M19 12 A7 7 0 1 1 16.5 6.6 L19 4 L19 9.5 L13.5 9.5" fill="none" stroke="$primary" stroke-width="2"/>'
    )


def _generate_cyber_palette_svg():
    return _svg_bytes(
        '  <path d="M12 2 L21 12 L12 22 L3 12 Z" fill="none" stroke="$secondary" stroke-width="2"/>\n'
        '  <circle cx="12" cy="12" r="3.2" fill="$primary"/>'
    )


def _generate_cyber_more_svg():
    return _svg_bytes(
        '  <path d="M12 4 L14 6 L12 8 L10 6 Z" fill="$primary"/>\n'
        '  <path d="M12 10 L14 12 L12 14 L10 12 Z" fill="$secondary"/>\n'
        '  <path d="M12 16 L14 18 L12 20 L10 18 Z" fill="$primary"/>'
    )


def _json_bytes(obj):
    return json.dumps(obj, ensure_ascii=False, indent=2).encode("utf-8")


def _generate_cyber_video_card_layout():
    """彻底推倒重画的视频卡片：16:9 满宽霓虹海报 + 底部半透明渐变叠层 + 右上角品红时长胶囊 + 闪电 SVG。"""
    return _json_bytes({
        "dslVersion": 2,
        "target": "item.video_card",
        "root": {
            "type": "card",
            "id": "cyber_video_card",
            "width": "match",
            "height": "wrap",
            "marginHDp": 6,
            "marginVDp": 5,
            "radiusDp": 16,
            "strokeDp": 1.5,
            "strokeColor": "$primary",
            "bg": "#FF0C1424",
            "children": [
                {
                    "type": "stack",
                    "width": "match",
                    "aspectRatio": 1.7778,
                    "children": [
                        {
                            "type": "image",
                            "bind": "video.cover",
                            "width": "match",
                            "height": "match",
                            "scaleType": "center_crop",
                        },
                        {
                            "type": "row",
                            "width": "match",
                            "layoutGravity": "top",
                            "paddingDp": 6,
                            "gravity": "center_vertical",
                            "children": [
                                {
                                    "type": "row",
                                    "bg": "#B8050811",
                                    "radiusDp": 999,
                                    "paddingHDp": 6,
                                    "paddingVDp": 2,
                                    "strokeDp": 1,
                                    "strokeColor": "$primary",
                                    "gravity": "center_vertical",
                                    "children": [
                                        {
                                            "type": "svg",
                                            "svgAsset": "assets/icons/cyber_bolt.svg",
                                            "width": "11dp",
                                            "height": "11dp",
                                        },
                                        {
                                            "type": "text",
                                            "text": "NEON",
                                            "textSizeSp": 8.5,
                                            "bold": True,
                                            "textColor": "$primary",
                                            "marginStartDp": 3,
                                        },
                                    ],
                                },
                                {"type": "spacer", "width": "0dp", "height": "1dp", "weight": 1},
                                {
                                    "type": "text",
                                    "bind": "video.duration",
                                    "bg": "$secondary",
                                    "radiusDp": 8,
                                    "paddingHDp": 6,
                                    "paddingVDp": 2,
                                    "textSizeSp": 9.5,
                                    "bold": True,
                                    "textColor": "#FFFFFFFF",
                                    "singleLine": True,
                                },
                            ],
                        },
                        {
                            "type": "column",
                            "width": "match",
                            "layoutGravity": "bottom",
                            "paddingHDp": 8,
                            "paddingTopDp": 18,
                            "paddingBottomDp": 7,
                            "bg": "gradient:tb:#00050811->#CC050811->#F5050811",
                            "children": [
                                {
                                    "type": "text",
                                    "bind": "video.title",
                                    "width": "match",
                                    "maxLines": 2,
                                    "bold": True,
                                    "textSizeSp": 12.5,
                                    "textColor": "#FFF4FAFF",
                                },
                                {
                                    "type": "row",
                                    "width": "match",
                                    "marginTopDp": 3,
                                    "gravity": "center_vertical",
                                    "gapDp": 5,
                                    "children": [
                                        {
                                            "type": "text",
                                            "bind": "video.upName",
                                            "width": "0dp",
                                            "weight": 1,
                                            "singleLine": True,
                                            "textSizeSp": 10,
                                            "textColor": "$primary",
                                        },
                                        {
                                            "type": "text",
                                            "bind": "video.viewCount",
                                            "singleLine": True,
                                            "textSizeSp": 9.5,
                                            "textColor": "#CCF4FAFF",
                                        },
                                        {
                                            "type": "svg",
                                            "bind": "video.more",
                                            "svgAsset": "assets/icons/cyber_more.svg",
                                            "width": "18dp",
                                            "height": "18dp",
                                            "paddingDp": 2,
                                        },
                                    ],
                                },
                            ],
                        },
                    ],
                }
            ],
        },
    })


def _generate_cyber_home_layout():
    """彻底重画的首页推荐：脉冲渐变顶条 + 全屏流槽 + 底部悬浮 4 键霓虹胶囊 Dock。"""
    return _json_bytes({
        "dslVersion": 2,
        "target": "home.recommend",
        "root": {
            "type": "column",
            "id": "cyber_home_root",
            "width": "match",
            "height": "match",
            "bg": "$transparent",
            "children": [
                {
                    "type": "row",
                    "width": "match",
                    "paddingHDp": 8,
                    "paddingVDp": 5,
                    "marginHDp": 6,
                    "marginTopDp": 4,
                    "bg": "gradient:lr:#E60A192F->#E6240B36",
                    "radiusDp": 14,
                    "strokeDp": 1,
                    "strokeColor": "$primary",
                    "gravity": "center_vertical",
                    "gapDp": 5,
                    "children": [
                        {
                            "type": "svg",
                            "svgAsset": "assets/icons/cyber_bolt.svg",
                            "width": "16dp",
                            "height": "16dp",
                        },
                        {
                            "type": "text",
                            "text": "NEON // 推荐",
                            "width": "0dp",
                            "weight": 1,
                            "singleLine": True,
                            "bold": True,
                            "textSizeSp": 12.5,
                            "textColor": "$primary",
                        },
                        {
                            "type": "svg",
                            "svgAsset": "assets/icons/cyber_refresh.svg",
                            "action": "@action/refresh",
                            "width": "22dp",
                            "height": "22dp",
                            "paddingDp": 3,
                            "bg": "#4000F0FF",
                            "radiusDp": 999,
                        },
                        {
                            "type": "svg",
                            "svgAsset": "assets/icons/cyber_palette.svg",
                            "action": "@action/open_theme_manager",
                            "width": "22dp",
                            "height": "22dp",
                            "paddingDp": 3,
                            "bg": "#40FF2E93",
                            "radiusDp": 999,
                        },
                    ],
                },
                {
                    "type": "slot",
                    "slot": "feed_list",
                    "width": "match",
                    "height": "0dp",
                    "weight": 1,
                },
                {
                    "type": "row",
                    "id": "cyber_bottom_dock",
                    "width": "match",
                    "marginHDp": 6,
                    "marginBottomDp": 4,
                    "marginTopDp": 2,
                    "paddingHDp": 4,
                    "paddingVDp": 4,
                    "bg": "#EE0A1324",
                    "radiusDp": 18,
                    "strokeDp": 1.2,
                    "strokeColor": "$secondary",
                    "gapDp": 4,
                    "children": [
                        {
                            "type": "button",
                            "text": "菜单",
                            "svgAsset": "assets/icons/cyber_dock_menu.svg",
                            "action": "@action/open_menu",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 5,
                            "bg": "#2600F0FF",
                            "textColor": "#FFF4FAFF",
                            "textSizeSp": 10,
                            "radiusDp": 12,
                        },
                        {
                            "type": "button",
                            "text": "搜索",
                            "svgAsset": "assets/icons/cyber_dock_search.svg",
                            "action": "@action/open_search",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 5,
                            "bg": "#26FF2E93",
                            "textColor": "#FFF4FAFF",
                            "textSizeSp": 10,
                            "radiusDp": 12,
                        },
                        {
                            "type": "button",
                            "text": "缓存",
                            "svgAsset": "assets/icons/cyber_dock_vault.svg",
                            "action": "@action/open_downloads",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 5,
                            "bg": "#2600F0FF",
                            "textColor": "#FFF4FAFF",
                            "textSizeSp": 10,
                            "radiusDp": 12,
                        },
                        {
                            "type": "button",
                            "text": "历史",
                            "svgAsset": "assets/icons/cyber_dock_history.svg",
                            "action": "@action/open_history",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 5,
                            "bg": "#26FF2E93",
                            "textColor": "#FFF4FAFF",
                            "textSizeSp": 10,
                            "radiusDp": 12,
                        },
                    ],
                },
            ],
        },
    })


def _generate_cyber_menu_layout():
    """彻底重画的主菜单页：顶部霓虹控制台卡片 + 菜单滚动槽 + 底部快捷回首页/返回条。"""
    return _json_bytes({
        "dslVersion": 2,
        "target": "menu.main",
        "root": {
            "type": "column",
            "id": "cyber_menu_root",
            "width": "match",
            "height": "match",
            "bg": "$transparent",
            "children": [
                {
                    "type": "card",
                    "width": "match",
                    "marginHDp": 6,
                    "marginTopDp": 4,
                    "marginBottomDp": 4,
                    "radiusDp": 16,
                    "strokeDp": 1.2,
                    "strokeColor": "$secondary",
                    "bg": "gradient:lr:#F0091830->#F0260C3A",
                    "children": [
                        {
                            "type": "column",
                            "width": "match",
                            "paddingDp": 8,
                            "gapDp": 6,
                            "children": [
                                {
                                    "type": "row",
                                    "width": "match",
                                    "gravity": "center_vertical",
                                    "gapDp": 6,
                                    "children": [
                                        {
                                            "type": "svg",
                                            "svgAsset": "assets/icons/cyber_dock_menu.svg",
                                            "width": "18dp",
                                            "height": "18dp",
                                        },
                                        {
                                            "type": "text",
                                            "text": "TERMINAL OS // 导航中枢",
                                            "bold": True,
                                            "textSizeSp": 12.5,
                                            "textColor": "$primary",
                                            "singleLine": True,
                                        },
                                    ],
                                },
                                {
                                    "type": "row",
                                    "width": "match",
                                    "gapDp": 6,
                                    "children": [
                                        {
                                            "type": "button",
                                            "text": "直达搜索",
                                            "svgAsset": "assets/icons/cyber_dock_search.svg",
                                            "action": "@action/open_search",
                                            "width": "0dp",
                                            "weight": 1,
                                            "paddingVDp": 5,
                                            "bg": "$primary",
                                            "textColor": "#FF050811",
                                            "textSizeSp": 10.5,
                                            "radiusDp": 10,
                                        },
                                        {
                                            "type": "button",
                                            "text": "主题中心",
                                            "svgAsset": "assets/icons/cyber_palette.svg",
                                            "action": "@action/open_theme_manager",
                                            "width": "0dp",
                                            "weight": 1,
                                            "paddingVDp": 5,
                                            "bg": "$secondary",
                                            "textColor": "#FFFFFFFF",
                                            "textSizeSp": 10.5,
                                            "radiusDp": 10,
                                        },
                                    ],
                                },
                            ],
                        }
                    ],
                },
                {
                    "type": "slot",
                    "slot": "menu_items",
                    "width": "match",
                    "height": "0dp",
                    "weight": 1,
                },
                {
                    "type": "row",
                    "width": "match",
                    "marginHDp": 6,
                    "marginVDp": 4,
                    "gapDp": 6,
                    "children": [
                        {
                            "type": "button",
                            "text": "回推荐",
                            "action": "@action/open_recommend",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 6,
                            "bg": "#EE0C1B33",
                            "strokeDp": 1,
                            "strokeColor": "$primary",
                            "textColor": "$primary",
                            "textSizeSp": 11,
                            "radiusDp": 12,
                        },
                        {
                            "type": "button",
                            "text": "返回",
                            "action": "@action/back",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 6,
                            "bg": "#EE240C2E",
                            "strokeDp": 1,
                            "strokeColor": "$secondary",
                            "textColor": "#FFFFFFFF",
                            "textSizeSp": 11,
                            "radiusDp": 12,
                        },
                    ],
                },
            ],
        },
    })


def _generate_cyber_search_layout():
    """彻底重画的搜索页：顶部品红状态条 + 中间结果与历史槽 + 底部大拇指热区胶囊搜索框。"""
    return _json_bytes({
        "dslVersion": 2,
        "target": "search.main",
        "root": {
            "type": "column",
            "id": "cyber_search_root",
            "width": "match",
            "height": "match",
            "bg": "$transparent",
            "children": [
                {
                    "type": "row",
                    "width": "match",
                    "marginHDp": 6,
                    "marginTopDp": 4,
                    "paddingHDp": 8,
                    "paddingVDp": 5,
                    "bg": "gradient:lr:#E62A0B2E->#E60B1E36",
                    "radiusDp": 14,
                    "strokeDp": 1,
                    "strokeColor": "$secondary",
                    "gravity": "center_vertical",
                    "gapDp": 6,
                    "children": [
                        {
                            "type": "button",
                            "text": "←",
                            "action": "@action/back",
                            "paddingHDp": 8,
                            "paddingVDp": 2,
                            "bg": "$secondary",
                            "textColor": "#FFFFFFFF",
                            "textSizeSp": 12,
                            "radiusDp": 10,
                        },
                        {
                            "type": "text",
                            "text": "SEARCH // 底置检索",
                            "width": "0dp",
                            "weight": 1,
                            "singleLine": True,
                            "bold": True,
                            "textSizeSp": 12,
                            "textColor": "#FFF4FAFF",
                        },
                        {
                            "type": "svg",
                            "svgAsset": "assets/icons/cyber_dock_search.svg",
                            "width": "16dp",
                            "height": "16dp",
                        },
                    ],
                },
                {
                    "type": "slot",
                    "slot": "search_body",
                    "width": "match",
                    "height": "0dp",
                    "weight": 1,
                },
                {
                    "type": "column",
                    "width": "match",
                    "marginHDp": 6,
                    "marginBottomDp": 4,
                    "marginTopDp": 2,
                    "paddingDp": 4,
                    "bg": "#EE0A1526",
                    "radiusDp": 16,
                    "strokeDp": 1.5,
                    "strokeColor": "$primary",
                    "children": [
                        {
                            "type": "slot",
                            "slot": "search_bar",
                            "width": "match",
                            "height": "wrap",
                        }
                    ],
                },
            ],
        },
    })


def _generate_cyber_downloads_layout():
    """彻底重画的离线缓存页：顶部深海电青存储仪表头 + 列表多选槽 + 底部快捷回首页/返回条。"""
    return _json_bytes({
        "dslVersion": 2,
        "target": "downloads.list",
        "root": {
            "type": "column",
            "id": "cyber_downloads_root",
            "width": "match",
            "height": "match",
            "bg": "$transparent",
            "children": [
                {
                    "type": "row",
                    "width": "match",
                    "marginHDp": 6,
                    "marginTopDp": 4,
                    "paddingHDp": 8,
                    "paddingVDp": 6,
                    "bg": "gradient:lr:#F0052636->#F00E1330",
                    "radiusDp": 14,
                    "strokeDp": 1.2,
                    "strokeColor": "$primary",
                    "gravity": "center_vertical",
                    "gapDp": 6,
                    "children": [
                        {
                            "type": "svg",
                            "svgAsset": "assets/icons/cyber_dock_vault.svg",
                            "width": "18dp",
                            "height": "18dp",
                        },
                        {
                            "type": "text",
                            "bind": "page.title",
                            "width": "0dp",
                            "weight": 1,
                            "singleLine": True,
                            "bold": True,
                            "textSizeSp": 13,
                            "textColor": "$primary",
                        },
                        {
                            "type": "svg",
                            "svgAsset": "assets/icons/cyber_refresh.svg",
                            "action": "@action/refresh",
                            "width": "22dp",
                            "height": "22dp",
                            "paddingDp": 3,
                            "bg": "#3800F0FF",
                            "radiusDp": 999,
                        },
                    ],
                },
                {
                    "type": "slot",
                    "slot": "cache_list",
                    "width": "match",
                    "height": "0dp",
                    "weight": 1,
                },
                {
                    "type": "row",
                    "width": "match",
                    "marginHDp": 6,
                    "marginVDp": 4,
                    "gapDp": 6,
                    "children": [
                        {
                            "type": "button",
                            "text": "推荐流",
                            "action": "@action/open_recommend",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 5,
                            "bg": "#EE0A1A30",
                            "strokeDp": 1,
                            "strokeColor": "$primary",
                            "textColor": "$primary",
                            "textSizeSp": 10.5,
                            "radiusDp": 12,
                        },
                        {
                            "type": "button",
                            "text": "返回",
                            "action": "@action/back",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 5,
                            "bg": "$secondary",
                            "textColor": "#FFFFFFFF",
                            "textSizeSp": 10.5,
                            "radiusDp": 12,
                        },
                    ],
                },
            ],
        },
    })


def _generate_cyber_primary_generic_layout():
    """全站一级栏目通用模板（热门/排行/动态/关注/直播/番剧/消息等全部自动获得霓虹顶条 + 底部 4 键 Dock）。"""
    return _json_bytes({
        "dslVersion": 2,
        "target": "page.primary",
        "root": {
            "type": "column",
            "id": "cyber_primary_generic_root",
            "width": "match",
            "height": "match",
            "bg": "$transparent",
            "children": [
                {
                    "type": "row",
                    "width": "match",
                    "marginHDp": 6,
                    "marginTopDp": 4,
                    "paddingHDp": 8,
                    "paddingVDp": 5,
                    "bg": "gradient:lr:#E60A192F->#E61D0D33",
                    "radiusDp": 14,
                    "strokeDp": 1,
                    "strokeColor": "$primary",
                    "gravity": "center_vertical",
                    "gapDp": 5,
                    "children": [
                        {
                            "type": "svg",
                            "svgAsset": "assets/icons/cyber_bolt.svg",
                            "width": "15dp",
                            "height": "15dp",
                        },
                        {
                            "type": "text",
                            "bind": "page.title",
                            "width": "0dp",
                            "weight": 1,
                            "singleLine": True,
                            "bold": True,
                            "textSizeSp": 12.5,
                            "textColor": "$primary",
                        },
                        {
                            "type": "svg",
                            "svgAsset": "assets/icons/cyber_palette.svg",
                            "action": "@action/open_theme_manager",
                            "width": "20dp",
                            "height": "20dp",
                            "paddingDp": 2,
                            "bg": "#40FF2E93",
                            "radiusDp": 999,
                        },
                    ],
                },
                {
                    "type": "slot",
                    "slot": "page_body",
                    "width": "match",
                    "height": "0dp",
                    "weight": 1,
                },
                {
                    "type": "row",
                    "width": "match",
                    "marginHDp": 6,
                    "marginBottomDp": 4,
                    "marginTopDp": 2,
                    "paddingHDp": 4,
                    "paddingVDp": 4,
                    "bg": "#EE0A1324",
                    "radiusDp": 18,
                    "strokeDp": 1.2,
                    "strokeColor": "$primary",
                    "gapDp": 4,
                    "children": [
                        {
                            "type": "button",
                            "text": "菜单",
                            "svgAsset": "assets/icons/cyber_dock_menu.svg",
                            "action": "@action/open_menu",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 5,
                            "bg": "#2600F0FF",
                            "textColor": "#FFF4FAFF",
                            "textSizeSp": 10,
                            "radiusDp": 12,
                        },
                        {
                            "type": "button",
                            "text": "推荐",
                            "svgAsset": "assets/icons/cyber_bolt.svg",
                            "action": "@action/open_recommend",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 5,
                            "bg": "#26FF2E93",
                            "textColor": "#FFF4FAFF",
                            "textSizeSp": 10,
                            "radiusDp": 12,
                        },
                        {
                            "type": "button",
                            "text": "搜索",
                            "svgAsset": "assets/icons/cyber_dock_search.svg",
                            "action": "@action/open_search",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 5,
                            "bg": "#2600F0FF",
                            "textColor": "#FFF4FAFF",
                            "textSizeSp": 10,
                            "radiusDp": 12,
                        },
                        {
                            "type": "button",
                            "text": "我的",
                            "svgAsset": "assets/icons/cyber_dock_history.svg",
                            "action": "@action/open_myspace",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 5,
                            "bg": "#26FF2E93",
                            "textColor": "#FFF4FAFF",
                            "textSizeSp": 10,
                            "radiusDp": 12,
                        },
                    ],
                },
            ],
        },
    })


def _generate_cyber_secondary_generic_layout():
    """全站二级详情/列表/子设置通用模板（历史/收藏/评论/用户主页/专栏/设置子页等 60+ 页面统一换壳）。"""
    return _json_bytes({
        "dslVersion": 2,
        "target": "page.secondary",
        "root": {
            "type": "column",
            "id": "cyber_secondary_generic_root",
            "width": "match",
            "height": "match",
            "bg": "$transparent",
            "children": [
                {
                    "type": "row",
                    "width": "match",
                    "marginHDp": 6,
                    "marginTopDp": 4,
                    "paddingHDp": 6,
                    "paddingVDp": 4,
                    "bg": "gradient:lr:#E6230B2E->#E60B1D34",
                    "radiusDp": 13,
                    "strokeDp": 1,
                    "strokeColor": "$secondary",
                    "gravity": "center_vertical",
                    "gapDp": 6,
                    "children": [
                        {
                            "type": "button",
                            "text": "←",
                            "action": "@action/back",
                            "paddingHDp": 8,
                            "paddingVDp": 2,
                            "bg": "$secondary",
                            "textColor": "#FFFFFFFF",
                            "textSizeSp": 11.5,
                            "radiusDp": 10,
                        },
                        {
                            "type": "text",
                            "bind": "page.title",
                            "width": "0dp",
                            "weight": 1,
                            "singleLine": True,
                            "bold": True,
                            "textSizeSp": 12,
                            "textColor": "#FFF4FAFF",
                        },
                        {
                            "type": "svg",
                            "svgAsset": "assets/icons/cyber_bolt.svg",
                            "width": "14dp",
                            "height": "14dp",
                        },
                    ],
                },
                {
                    "type": "slot",
                    "slot": "page_body",
                    "width": "match",
                    "height": "0dp",
                    "weight": 1,
                },
                {
                    "type": "row",
                    "width": "match",
                    "marginHDp": 6,
                    "marginVDp": 3,
                    "gapDp": 6,
                    "children": [
                        {
                            "type": "button",
                            "text": "推荐",
                            "action": "@action/open_recommend",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 4,
                            "bg": "#DD0A172B",
                            "strokeDp": 1,
                            "strokeColor": "$primary",
                            "textColor": "$primary",
                            "textSizeSp": 10,
                            "radiusDp": 11,
                        },
                        {
                            "type": "button",
                            "text": "返回",
                            "action": "@action/back",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 4,
                            "bg": "#DD260B2C",
                            "strokeDp": 1,
                            "strokeColor": "$secondary",
                            "textColor": "#FFFFFFFF",
                            "textSizeSp": 10,
                            "radiusDp": 11,
                        },
                    ],
                },
            ],
        },
    })


def _generate_cyber_video_detail_layout():
    """视频/番剧详情专属重画：品红影院顶条 + ViewPager 完整内容槽 + 底部快捷回首页/搜索/返回。"""
    return _json_bytes({
        "dslVersion": 2,
        "target": "video.detail",
        "root": {
            "type": "column",
            "id": "cyber_video_detail_root",
            "width": "match",
            "height": "match",
            "bg": "$transparent",
            "children": [
                {
                    "type": "row",
                    "width": "match",
                    "marginHDp": 6,
                    "marginTopDp": 4,
                    "paddingHDp": 6,
                    "paddingVDp": 4,
                    "bg": "gradient:lr:#F0300A28->#F00B1C34",
                    "radiusDp": 14,
                    "strokeDp": 1.2,
                    "strokeColor": "$secondary",
                    "gravity": "center_vertical",
                    "gapDp": 5,
                    "children": [
                        {
                            "type": "button",
                            "text": "←",
                            "action": "@action/back",
                            "paddingHDp": 8,
                            "paddingVDp": 2,
                            "bg": "$secondary",
                            "textColor": "#FFFFFFFF",
                            "textSizeSp": 12,
                            "radiusDp": 10,
                        },
                        {
                            "type": "text",
                            "bind": "page.title",
                            "width": "0dp",
                            "weight": 1,
                            "singleLine": True,
                            "bold": True,
                            "textSizeSp": 12,
                            "textColor": "$primary",
                        },
                        {
                            "type": "svg",
                            "svgAsset": "assets/icons/cyber_dock_vault.svg",
                            "action": "@action/open_downloads",
                            "width": "20dp",
                            "height": "20dp",
                            "paddingDp": 2,
                            "bg": "#3800F0FF",
                            "radiusDp": 999,
                        },
                    ],
                },
                {
                    "type": "slot",
                    "slot": "page_body",
                    "width": "match",
                    "height": "0dp",
                    "weight": 1,
                },
                {
                    "type": "row",
                    "width": "match",
                    "marginHDp": 6,
                    "marginVDp": 3,
                    "gapDp": 5,
                    "children": [
                        {
                            "type": "button",
                            "text": "搜索",
                            "action": "@action/open_search",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 4,
                            "bg": "#DD0A172B",
                            "strokeDp": 1,
                            "strokeColor": "$primary",
                            "textColor": "$primary",
                            "textSizeSp": 10,
                            "radiusDp": 11,
                        },
                        {
                            "type": "button",
                            "text": "首页",
                            "action": "@action/open_recommend",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 4,
                            "bg": "#DD0A172B",
                            "strokeDp": 1,
                            "strokeColor": "$primary",
                            "textColor": "#FFF4FAFF",
                            "textSizeSp": 10,
                            "radiusDp": 11,
                        },
                        {
                            "type": "button",
                            "text": "返回",
                            "action": "@action/back",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 4,
                            "bg": "$secondary",
                            "textColor": "#FFFFFFFF",
                            "textSizeSp": 10,
                            "radiusDp": 11,
                        },
                    ],
                },
            ],
        },
    })


def _generate_cyber_myspace_layout():
    """个人空间专属重画：霓虹档案顶条（直达设置）+ 个人空间主体槽 + 底部 Dock。"""
    return _json_bytes({
        "dslVersion": 2,
        "target": "user.myspace",
        "root": {
            "type": "column",
            "id": "cyber_myspace_root",
            "width": "match",
            "height": "match",
            "bg": "$transparent",
            "children": [
                {
                    "type": "row",
                    "width": "match",
                    "marginHDp": 6,
                    "marginTopDp": 4,
                    "paddingHDp": 8,
                    "paddingVDp": 5,
                    "bg": "gradient:lr:#F00D1E3B->#F02C0E3B",
                    "radiusDp": 14,
                    "strokeDp": 1.2,
                    "strokeColor": "$primary",
                    "gravity": "center_vertical",
                    "gapDp": 6,
                    "children": [
                        {
                            "type": "svg",
                            "svgAsset": "assets/icons/cyber_palette.svg",
                            "width": "17dp",
                            "height": "17dp",
                        },
                        {
                            "type": "text",
                            "text": "PROFILE // 个人终端",
                            "width": "0dp",
                            "weight": 1,
                            "singleLine": True,
                            "bold": True,
                            "textSizeSp": 12,
                            "textColor": "$primary",
                        },
                        {
                            "type": "button",
                            "text": "设置",
                            "action": "@action/open_settings",
                            "paddingHDp": 8,
                            "paddingVDp": 2,
                            "bg": "$secondary",
                            "textColor": "#FFFFFFFF",
                            "textSizeSp": 10,
                            "radiusDp": 10,
                        },
                    ],
                },
                {
                    "type": "slot",
                    "slot": "page_body",
                    "width": "match",
                    "height": "0dp",
                    "weight": 1,
                },
                {
                    "type": "row",
                    "width": "match",
                    "marginHDp": 6,
                    "marginVDp": 4,
                    "paddingDp": 4,
                    "bg": "#EE0A1324",
                    "radiusDp": 16,
                    "strokeDp": 1,
                    "strokeColor": "$secondary",
                    "gapDp": 4,
                    "children": [
                        {
                            "type": "button",
                            "text": "菜单",
                            "action": "@action/open_menu",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 5,
                            "bg": "#2600F0FF",
                            "textColor": "#FFF4FAFF",
                            "textSizeSp": 10,
                            "radiusDp": 11,
                        },
                        {
                            "type": "button",
                            "text": "推荐",
                            "action": "@action/open_recommend",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 5,
                            "bg": "#26FF2E93",
                            "textColor": "#FFF4FAFF",
                            "textSizeSp": 10,
                            "radiusDp": 11,
                        },
                        {
                            "type": "button",
                            "text": "缓存",
                            "action": "@action/open_downloads",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 5,
                            "bg": "#2600F0FF",
                            "textColor": "#FFF4FAFF",
                            "textSizeSp": 10,
                            "radiusDp": 11,
                        },
                        {
                            "type": "button",
                            "text": "换肤",
                            "action": "@action/open_theme_manager",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 5,
                            "bg": "$secondary",
                            "textColor": "#FFFFFFFF",
                            "textSizeSp": 10,
                            "radiusDp": 11,
                        },
                    ],
                },
            ],
        },
    })


def _generate_cyber_settings_main_layout():
    """设置主页专属重画：系统控制中心顶卡（一键直达主题中心）+ 设置主体槽 + 底部快捷条。"""
    return _json_bytes({
        "dslVersion": 2,
        "target": "settings.main",
        "root": {
            "type": "column",
            "id": "cyber_settings_main_root",
            "width": "match",
            "height": "match",
            "bg": "$transparent",
            "children": [
                {
                    "type": "row",
                    "width": "match",
                    "marginHDp": 6,
                    "marginTopDp": 4,
                    "paddingHDp": 8,
                    "paddingVDp": 6,
                    "bg": "gradient:lr:#F0081B33->#F0260C38",
                    "radiusDp": 14,
                    "strokeDp": 1.2,
                    "strokeColor": "$primary",
                    "gravity": "center_vertical",
                    "gapDp": 6,
                    "children": [
                        {
                            "type": "svg",
                            "svgAsset": "assets/icons/cyber_palette.svg",
                            "width": "18dp",
                            "height": "18dp",
                        },
                        {
                            "type": "text",
                            "text": "SYSTEM // 控制中心",
                            "width": "0dp",
                            "weight": 1,
                            "singleLine": True,
                            "bold": True,
                            "textSizeSp": 12,
                            "textColor": "$primary",
                        },
                        {
                            "type": "button",
                            "text": "主题中心",
                            "action": "@action/open_theme_manager",
                            "paddingHDp": 8,
                            "paddingVDp": 3,
                            "bg": "$secondary",
                            "textColor": "#FFFFFFFF",
                            "textSizeSp": 10,
                            "radiusDp": 10,
                        },
                    ],
                },
                {
                    "type": "slot",
                    "slot": "page_body",
                    "width": "match",
                    "height": "0dp",
                    "weight": 1,
                },
                {
                    "type": "row",
                    "width": "match",
                    "marginHDp": 6,
                    "marginVDp": 4,
                    "gapDp": 6,
                    "children": [
                        {
                            "type": "button",
                            "text": "菜单",
                            "action": "@action/open_menu",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 5,
                            "bg": "#EE0A1A30",
                            "strokeDp": 1,
                            "strokeColor": "$primary",
                            "textColor": "$primary",
                            "textSizeSp": 10.5,
                            "radiusDp": 12,
                        },
                        {
                            "type": "button",
                            "text": "回推荐",
                            "action": "@action/open_recommend",
                            "width": "0dp",
                            "weight": 1,
                            "paddingVDp": 5,
                            "bg": "$primary",
                            "textColor": "#FF050811",
                            "textSizeSp": 10.5,
                            "radiusDp": 12,
                        },
                    ],
                },
            ],
        },
    })


def _generate_canary_grid_png(size=480):
    """生成 480×480 深祖母绿×翡翠网格+边角琥珀金标尺的诊断背景图。"""
    bg = bytes((0x08, 0x1C, 0x15, 0xFF))
    grid = bytes((0x1B, 0x5E, 0x43, 0xFF))
    gold = bytes((0xFF, 0xB7, 0x03, 0xFF))
    diag = bytes((0x11, 0x35, 0x28, 0xFF))
    rows = []
    for y in range(size):
        row = bytearray()
        is_h_grid = (y % 48 == 0)
        is_border = (y < 6 or y >= size - 6)
        for x in range(size):
            is_v_grid = (x % 48 == 0)
            is_corner = ((x < 28 or x >= size - 28) and (y < 28 or y >= size - 28) and (is_border or x < 6 or x >= size - 6))
            if is_corner:
                row.extend(gold)
            elif is_h_grid or is_v_grid:
                row.extend(grid)
            elif (x + y) % 96 < 2:
                row.extend(diag)
            else:
                row.extend(bg)
        rows.append(row)
    return _encode_png_rgba(size, size, rows)


def _generate_canary_star_svg():
    """生成高辨识度矢量四角星芒 SVG（使用 $primary/$secondary 动态随主题与单页变色）。"""
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">\n'
        '  <path d="M12 1.5 L14.8 9.2 L22.5 12 L14.8 14.8 L12 22.5 L9.2 14.8 L1.5 12 L9.2 9.2 Z"'
        ' fill="$primary" stroke="$secondary" stroke-width="1.2"/>\n'
        '  <circle cx="12" cy="12" r="2.2" fill="$textPrimary"/>\n'
        '</svg>\n'
    ).encode("utf-8")


def _generate_canary_card_corner_svg():
    """生成贴合卡片边角的矢量折线+棱星装饰 SVG（供无 SVG 卡片叠加 ViewOverlay）。"""
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 36 36">\n'
        '  <path d="M8 4 L32 4 L32 28" fill="none" stroke="$primary" stroke-width="2.2"/>\n'
        '  <path d="M16 9 L27 9 L27 20" fill="none" stroke="$secondary" stroke-width="1.2" opacity="0.8"/>\n'
        '  <path d="M22 10 L23.6 13.8 L27.4 15.4 L23.6 17 L22 20.8 L20.4 17 L16.6 15.4 L20.4 13.8 Z"'
        ' fill="$primary"/>\n'
        '</svg>\n'
    ).encode("utf-8")


def _generate_canary_star_icon_png(size=64):
    """生成 64×64 透明底明金棱星诊断图标。"""
    clear = bytes((0, 0, 0, 0))
    gold = bytes((0xFF, 0xB7, 0x03, 0xFF))
    core = bytes((0xFF, 0xF8, 0xDC, 0xFF))
    half = size / 2.0
    rows = []
    for y in range(size):
        row = bytearray()
        dy = abs(y - half)
        for x in range(size):
            dx = abs(x - half)
            # 四角星形状：|dx|^(0.65) + |dy|^(0.65) <= r
            dist = (dx ** 0.65) + (dy ** 0.65)
            if dist <= (half * 0.88) ** 0.65:
                row.extend(core if (dx + dy) < half * 0.25 else gold)
            else:
                row.extend(clear)
        rows.append(row)
    return _encode_png_rgba(size, size, rows)

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_OUT = ROOT / "outputs/theme-audit/example-themes"

EXAMPLE_SPECS = [
    (
        "01-minimal-primary",
        {
            "schemaVersion": 1,
            "id": "org.rebili.example.minimal_ocean",
            "name": "示例1·极简深海主色",
            "author": "RE:BiliClient",
            "version": "1.0.0",
            "extends": "builtin.material3",
            "requires": ["colors.semantic"],
            "optional": [],
            "supportedScopes": ["global"],
        },
        {
            "colors": {
                "primary": "#398BFF",
                "secondary": "#24C8D8",
            }
        },
    ),
    (
        "02-custom-components",
        {
            "schemaVersion": 1,
            "id": "org.rebili.example.custom_components",
            "name": "示例2·自定义组件风格",
            "author": "RE:BiliClient",
            "version": "1.0.0",
            "extends": "builtin.material3",
            "requires": ["shapes.radius", "shapes.stroke"],
            "optional": ["effects.glass"],
            "supportedScopes": ["global", "component"],
        },
        {
            "shapes": {
                "cardRadiusDp": "14dp",
                "buttonRadiusDp": "999dp",
                "dialogRadiusDp": "16dp",
                "cardStrokeDp": "2dp",
            },
            "typography": {
                "pageTitleSp": "13sp",
                "cardTitleSp": "12sp",
            },
        },
    ),
    (
        "03-full-light-dark",
        {
            "schemaVersion": 1,
            "id": "org.rebili.example.full_day_night",
            "name": "示例3·完整明暗琥珀",
            "author": "RE:BiliClient",
            "version": "1.0.0",
            "extends": "builtin.material3",
            "requires": ["colors.semantic", "shapes.radius"],
            "optional": ["effects.ambient_glow"],
            "supportedScopes": ["global"],
        },
        {
            "colors": {
                "primary": "#FF9F43",
                "primaryDark": "#D97B1E",
                "primaryLight": "#FFC078",
                "secondary": "#54A0FF",
                "background": "#161412",
                "surface": "#221E1A",
                "card": "#2B2520",
                "textPrimary": "#F5EFE8",
                "textSecondary": "#B8ADA2",
                "onPrimary": "#1A1208",
                "error": "#FF6B6B",
                "link": "#74B9FF",
            },
            "light": {
                "colors": {
                    "primary": "#D97706",
                    "primaryDark": "#B45309",
                    "primaryLight": "#F59E0B",
                    "secondary": "#2563EB",
                    "background": "#F6EFE4",
                    "surface": "#FBF6EE",
                    "card": "#FFFDF8",
                    "textPrimary": "#2B2118",
                    "textSecondary": "#6E5D4E",
                    "onPrimary": "#FFFFFF",
                    "error": "#DC2626",
                    "link": "#1D4ED8",
                }
            },
            "shapes": {"cardRadiusDp": "10dp", "cardStrokeDp": "1dp"},
        },
    ),
    (
        "04-video-detail-only",
        {
            "schemaVersion": 1,
            "id": "org.rebili.example.video_detail_compact",
            "name": "示例4·仅修改视频详情页",
            "author": "RE:BiliClient",
            "version": "1.0.0",
            "extends": "builtin.material3",
            "requires": ["scope.page", "layout.template"],
            "optional": [],
            "supportedScopes": ["page", "region"],
        },
        {
            "pages": {
                "video.detail": {
                    "region": "actions",
                    "template": "compact",
                    "colors": {"primary": "#00D2D3"},
                    "shapes": {"cardRadiusDp": "12dp", "cardStrokeDp": "1dp"},
                }
            }
        },
    ),
    (
        "05-card-component-only",
        {
            "schemaVersion": 1,
            "id": "org.rebili.example.card_mixin",
            "name": "示例5·仅卡片组件混搭包",
            "author": "RE:BiliClient",
            "version": "1.0.0",
            "requires": ["scope.component", "shapes.radius", "shapes.stroke"],
            "optional": [],
            "supportedScopes": ["component"],
        },
        {
            "colors": {"card": "#232B3A"},
            "shapes": {"cardRadiusDp": "16dp", "cardStrokeDp": "1.5dp"},
        },
    ),
    (
        "06-adaptive-round-compact",
        {
            "schemaVersion": 1,
            "id": "org.rebili.example.adaptive_watch",
            "name": "示例6·圆屏与紧凑屏自适应",
            "author": "RE:BiliClient",
            "version": "1.0.0",
            "extends": "builtin.material3",
            "requires": ["shapes.radius", "typography.scale"],
            "optional": [],
            "supportedScopes": ["global"],
        },
        {
            "shapes": {"cardRadiusDp": "8dp", "cardStrokeDp": "1dp"},
            "rules": [
                {
                    "id": "round_big_radius",
                    "when": {"shape": "round"},
                    "apply": {"shapes": {"cardRadiusDp": "16dp"}},
                },
                {
                    "id": "compact_screen_tight_title",
                    "when": {"maxWidthDp": 200},
                    "apply": {
                        "typography": {"pageTitleSp": "12sp", "cardTitleSp": "11sp"},
                        "shapes": {"cardRadiusDp": "6dp", "cardStrokeDp": "0dp"},
                    },
                },
                {
                    "id": "low_power_static",
                    "when": {"lowPowerOnly": True},
                    "apply": {"effects": {"glassEnabled": "@off", "ambientGlowEnabled": "@off"}},
                },
            ],
        },
    ),
    (
        "07-with-custom-settings",
        {
            "schemaVersion": 1,
            "id": "org.rebili.example.configurable",
            "name": "示例7·带独立设置项主题",
            "author": "RE:BiliClient",
            "version": "1.0.0",
            "extends": "builtin.material3",
            "requires": ["settings.declarative", "colors.semantic"],
            "optional": ["effects.glass"],
            "supportedScopes": ["global"],
        },
        {
            "colors": {"primary": "#7C5CFF", "secondary": "#38BDF8", "background": "#12101C"},
            "shapes": {"cardRadiusDp": "12dp", "cardStrokeDp": "1dp"},
            "settings": [
                {
                    "id": "section_visual",
                    "title": "外观微调（修改后实时预览生效）",
                    "type": "section",
                    "default": "",
                },
                {
                    "id": "accent_color",
                    "title": "主题强调主色",
                    "type": "color",
                    "default": "#7C5CFF",
                    "bindTarget": "colors.primary",
                },
                {
                    "id": "card_radius",
                    "title": "卡片圆角大小",
                    "type": "slider",
                    "min": 0,
                    "max": 24,
                    "default": 12,
                    "unit": "dp",
                    "bindTarget": "shapes.cardRadiusDp",
                },
                {
                    "id": "card_stroke",
                    "title": "卡片描边粗细",
                    "type": "number",
                    "min": 0,
                    "max": 4,
                    "default": 1,
                    "unit": "dp",
                    "bindTarget": "shapes.cardStrokeDp",
                },
                {
                    "id": "glass_switch",
                    "title": "启用玻璃质感",
                    "type": "switch",
                    "default": "false",
                    "bindTarget": "effects.glassEnabled",
                },
            ],
        },
    ),
    (
        "08-canary-full-audit",
        {
            "schemaVersion": 1,
            "id": "org.rebili.example.canary_full_audit",
            "name": "示例8·金丝雀全覆盖诊断",
            "author": "RE:BiliClient",
            "version": "1.0.0",
            "extends": "builtin.material3",
            "requires": [
                "colors.semantic",
                "typography.scale",
                "shapes.radius",
                "shapes.stroke",
                "layout.template",
                "settings.declarative",
                "scope.page",
                "scope.component",
            ],
            "optional": ["effects.glass", "effects.ambient_glow"],
            "supportedScopes": ["global", "page", "region", "component"],
        },
        {
            "colors": {
                "primary": "#FFB703",
                "primaryDark": "#FB8500",
                "primaryLight": "#FFD166",
                "secondary": "#00F5D4",
                "background": "#081C15",
                "surface": "#102A22",
                "card": "#1B4332",
                "textPrimary": "#FFF8DC",
                "textSecondary": "#74C69D",
                "onPrimary": "#1A1200",
                "error": "#FF4D6D",
                "link": "#00F5D4",
            },
            "light": {
                "colors": {
                    "primary": "#5B21B6",
                    "primaryDark": "#4C1D95",
                    "primaryLight": "#8B5CF6",
                    "secondary": "#0284C7",
                    "background": "#E8ECFF",
                    "surface": "#F4F6FF",
                    "card": "#FFFFFF",
                    "textPrimary": "#1E1B4B",
                    "textSecondary": "#6366F1",
                    "onPrimary": "#FFFFFF",
                    "error": "#DC2626",
                    "link": "#0284C7",
                }
            },
            "typography": {
                "pageTitleSp": "15sp",
                "cardTitleSp": "13sp",
                "lineSpacingMultiplier": 1.28,
            },
            "shapes": {
                "cardRadiusDp": "20dp",
                "buttonRadiusDp": "999dp",
                "dialogRadiusDp": "20dp",
                "cardStrokeDp": "2.5dp",
            },
            "effects": {
                "glassEnabled": "@off",
                "backgroundAsset": "assets/backgrounds/canary_grid.png",
            },
            "icons": {
                "canary_badge": "assets/icons/canary_star.svg",
                "btn_more": "assets/icons/canary_star.svg",
                "button_icon": "assets/icons/canary_star.svg",
                "icon_like": "assets/icons/canary_star.svg",
                "icon_fav": "assets/icons/canary_star.svg",
            },
            "cardSvg": {
                "asset": "assets/icons/canary_card_corner.svg",
                "gravity": "top_end",
                "sizeDp": 30,
                "alpha": 0.42,
                "tint": "primary",
            },
            "pages": {
                "video.detail": {
                    "template": "compact",
                    "colors": {
                        "primary": "#FF2E93",
                        "background": "#1E0B1A",
                        "card": "#33122C",
                    },
                    "shapes": {"cardRadiusDp": "16dp", "cardStrokeDp": "2dp"},
                    "cardSvg": {
                        "asset": "assets/icons/canary_card_corner.svg",
                        "gravity": "bottom_end",
                        "sizeDp": 32,
                        "alpha": 0.55,
                        "tint": "#FF2E93",
                    },
                },
                "downloads.list": {
                    "template": "compact",
                    "hiddenComponents": ["topbar_clock"],
                    "colors": {
                        "primary": "#00E5FF",
                        "background": "#061B24",
                        "card": "#0D2F3F",
                    },
                    "shapes": {"cardRadiusDp": "18dp", "cardStrokeDp": "2dp"},
                    "cardSvg": {
                        "asset": "assets/icons/canary_card_corner.svg",
                        "gravity": "top_end",
                        "sizeDp": 32,
                        "alpha": 0.55,
                        "tint": "#00E5FF",
                    },
                },
            },
            "rules": [
                {
                    "id": "canary_round_watch",
                    "when": {"shape": "round"},
                    "apply": {"shapes": {"cardRadiusDp": "22dp"}},
                },
                {
                    "id": "canary_tiny_watch",
                    "when": {"maxWidthDp": 200},
                    "apply": {"shapes": {"cardRadiusDp": "12dp", "cardStrokeDp": "1.5dp"}},
                },
                {
                    "id": "canary_low_power",
                    "when": {"lowPowerOnly": True},
                    "apply": {"effects": {"glassEnabled": "@off", "ambientGlowEnabled": "@off"}},
                },
            ],
            "settings": [
                {
                    "id": "sec_colors",
                    "title": "诊断配色（实时改色排查未覆盖区域）",
                    "type": "section",
                    "default": "",
                },
                {
                    "id": "canary_primary",
                    "title": "强调主色（默认琥珀金）",
                    "type": "color",
                    "default": "#FFB703",
                    "bindTarget": "colors.primary",
                },
                {
                    "id": "canary_bg",
                    "title": "窗口底色（默认深祖母绿）",
                    "type": "color",
                    "default": "#081C15",
                    "bindTarget": "colors.background",
                },
                {
                    "id": "canary_card",
                    "title": "卡片底色（默认翠绿）",
                    "type": "color",
                    "default": "#1B4332",
                    "bindTarget": "colors.card",
                },
                {
                    "id": "sec_shape",
                    "title": "极端几何与排版（排查方角/行距漏网控件）",
                    "type": "section",
                    "default": "",
                },
                {
                    "id": "canary_radius",
                    "title": "卡片圆角（默认 20dp）",
                    "type": "slider",
                    "min": 0,
                    "max": 24,
                    "default": 20,
                    "unit": "dp",
                    "bindTarget": "shapes.cardRadiusDp",
                },
                {
                    "id": "canary_stroke",
                    "title": "卡片描边（默认 2.5dp）",
                    "type": "number",
                    "min": 0,
                    "max": 4,
                    "default": 2.5,
                    "unit": "dp",
                    "bindTarget": "shapes.cardStrokeDp",
                },
                {
                    "id": "canary_spacing",
                    "title": "正文行距倍数（默认 1.28）",
                    "type": "slider",
                    "min": 0.85,
                    "max": 1.5,
                    "default": 1.28,
                    "unit": "x",
                    "bindTarget": "typography.lineSpacingMultiplier",
                },
                {
                    "id": "canary_bg_asset",
                    "title": "包内网格背景图（切默认可看纯色底）",
                    "type": "image",
                    "options": ["assets/backgrounds/canary_grid.png"],
                    "default": "assets/backgrounds/canary_grid.png",
                    "bindTarget": "effects.backgroundAsset",
                },
                {
                    "id": "canary_glass",
                    "title": "叠加玻璃质感",
                    "type": "switch",
                    "default": "false",
                    "bindTarget": "effects.glassEnabled",
                },
            ],
        },
    ),
    (
        "09-dsl-redesign-cyber",
        {
            "schemaVersion": 1,
            "id": "org.rebili.example.dsl_redesign_cyber",
            "name": "示例9·彻底重画·霓虹终端Pro",
            "author": "RE:BiliClient",
            "version": "2.0.0",
            "extends": "builtin.material3",
            "requires": [
                "colors.semantic",
                "shapes.radius",
                "shapes.stroke",
                "layout.dsl_v2",
                "settings.declarative",
                "scope.page",
            ],
            "optional": ["effects.glass"],
            "supportedScopes": ["global", "page", "component"],
        },
        {
            "colors": {
                "primary": "#00F0FF",
                "primaryDark": "#00B8D4",
                "primaryLight": "#80F8FF",
                "secondary": "#FF2E93",
                "background": "#050811",
                "surface": "#0A1222",
                "card": "#0E1A30",
                "textPrimary": "#F4FAFF",
                "textSecondary": "#7DD3FC",
                "onPrimary": "#041019",
                "error": "#FF4D6D",
                "link": "#00F0FF",
            },
            "light": {
                "colors": {
                    "primary": "#0066FF",
                    "primaryDark": "#0047B3",
                    "primaryLight": "#66A3FF",
                    "secondary": "#E11D48",
                    "background": "#EEF5FF",
                    "surface": "#F8FBFF",
                    "card": "#FFFFFF",
                    "textPrimary": "#0F172A",
                    "textSecondary": "#475569",
                    "onPrimary": "#FFFFFF",
                    "error": "#DC2626",
                    "link": "#0066FF",
                }
            },
            "typography": {
                "pageTitleSp": "14sp",
                "cardTitleSp": "13sp",
                "lineSpacingMultiplier": 1.15,
            },
            "shapes": {
                "cardRadiusDp": "16dp",
                "buttonRadiusDp": "14dp",
                "dialogRadiusDp": "18dp",
                "cardStrokeDp": "1.5dp",
            },
            "effects": {
                "glassEnabled": "@off",
                "backgroundAsset": "assets/backgrounds/cyber_horizon.png",
            },
            "icons": {
                "btn_more": "assets/icons/cyber_more.svg",
                "button_icon": "assets/icons/cyber_bolt.svg",
            },
            "cardSvg": {
                "asset": "assets/icons/canary_card_corner.svg",
                "gravity": "top_end",
                "sizeDp": 26,
                "alpha": 0.45,
                "tint": "primary",
            },
            "layouts": {
                "item.video_card": "layouts/video_card.json",
                "home.recommend": "layouts/home.recommend.json",
                "menu.main": "layouts/menu.main.json",
                "search.main": "layouts/search.main.json",
                "downloads.list": "layouts/downloads.list.json",
                "video.detail": "layouts/video.detail.json",
                "user.myspace": "layouts/user.myspace.json",
                "settings.main": "layouts/settings.main.json",
                "page.primary": "layouts/page.primary.json",
                "page.secondary": "layouts/page.secondary.json",
            },
            "settings": [
                {
                    "id": "sec_neon",
                    "title": "霓虹终端 Pro 实时微调",
                    "type": "section",
                    "default": "",
                },
                {
                    "id": "cyber_primary",
                    "title": "电光主色（联动 SVG 与卡片描边）",
                    "type": "color",
                    "default": "#00F0FF",
                    "bindTarget": "colors.primary",
                },
                {
                    "id": "cyber_secondary",
                    "title": "霓虹副色（联动时长胶囊与 Dock）",
                    "type": "color",
                    "default": "#FF2E93",
                    "bindTarget": "colors.secondary",
                },
                {
                    "id": "cyber_radius",
                    "title": "通用卡片圆角",
                    "type": "slider",
                    "min": 0,
                    "max": 24,
                    "default": 16,
                    "unit": "dp",
                    "bindTarget": "shapes.cardRadiusDp",
                },
                {
                    "id": "cyber_stroke",
                    "title": "通用描边粗细",
                    "type": "number",
                    "min": 0,
                    "max": 4,
                    "default": 1.5,
                    "unit": "dp",
                    "bindTarget": "shapes.cardStrokeDp",
                },
                {
                    "id": "cyber_bg_asset",
                    "title": "深空网格背景图",
                    "type": "image",
                    "options": ["assets/backgrounds/cyber_horizon.png"],
                    "default": "assets/backgrounds/cyber_horizon.png",
                    "bindTarget": "effects.backgroundAsset",
                },
                {
                    "id": "cyber_glass",
                    "title": "叠加玻璃质感",
                    "type": "switch",
                    "default": "false",
                    "bindTarget": "effects.glassEnabled",
                },
            ],
        },
    ),
]


EXTRA_EXAMPLE_ASSETS = {
    "08-canary-full-audit": {
        "assets/backgrounds/canary_grid.png": _generate_canary_grid_png,
        "assets/icons/canary_star.png": _generate_canary_star_icon_png,
        "assets/icons/canary_star.svg": _generate_canary_star_svg,
        "assets/icons/canary_card_corner.svg": _generate_canary_card_corner_svg,
    },
    "09-dsl-redesign-cyber": {
        "assets/backgrounds/cyber_horizon.png": _generate_cyber_horizon_png,
        "assets/icons/cyber_bolt.svg": _generate_cyber_bolt_svg,
        "assets/icons/cyber_dock_menu.svg": _generate_cyber_menu_svg,
        "assets/icons/cyber_dock_search.svg": _generate_cyber_search_svg,
        "assets/icons/cyber_dock_vault.svg": _generate_cyber_vault_svg,
        "assets/icons/cyber_dock_history.svg": _generate_cyber_history_svg,
        "assets/icons/cyber_refresh.svg": _generate_cyber_refresh_svg,
        "assets/icons/cyber_palette.svg": _generate_cyber_palette_svg,
        "assets/icons/cyber_more.svg": _generate_cyber_more_svg,
        "assets/icons/canary_card_corner.svg": _generate_canary_card_corner_svg,
        "layouts/video_card.json": _generate_cyber_video_card_layout,
        "layouts/home.recommend.json": _generate_cyber_home_layout,
        "layouts/menu.main.json": _generate_cyber_menu_layout,
        "layouts/search.main.json": _generate_cyber_search_layout,
        "layouts/downloads.list.json": _generate_cyber_downloads_layout,
        "layouts/video.detail.json": _generate_cyber_video_detail_layout,
        "layouts/user.myspace.json": _generate_cyber_myspace_layout,
        "layouts/settings.main.json": _generate_cyber_settings_main_layout,
        "layouts/page.primary.json": _generate_cyber_primary_generic_layout,
        "layouts/page.secondary.json": _generate_cyber_secondary_generic_layout,
    },
}


def build_all_examples(out_dir=DEFAULT_OUT):
    out = Path(out_dir)
    src_root = out / "src"
    pkg_root = out / "packages"
    src_root.mkdir(parents=True, exist_ok=True)
    pkg_root.mkdir(parents=True, exist_ok=True)
    summary = []
    for slug, manifest, theme in EXAMPLE_SPECS:
        d = src_root / slug
        d.mkdir(parents=True, exist_ok=True)
        (d / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
        (d / "theme.json").write_text(json.dumps(theme, ensure_ascii=False, indent=2), encoding="utf-8")
        for rel_asset, gen_fn in EXTRA_EXAMPLE_ASSETS.get(slug, {}).items():
            target = d / rel_asset
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(gen_fn())
        pkg = pkg_root / f"{slug}.rebtheme"
        res = theme_pack.pack_directory(d, pkg)
        summary.append(dict(slug=slug, id=res["manifest"]["id"], file=str(pkg), ok=res["ok"]))
    return summary


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", default=str(DEFAULT_OUT))
    args = parser.parse_args()
    summary = build_all_examples(args.out)
    print(json.dumps(summary, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
