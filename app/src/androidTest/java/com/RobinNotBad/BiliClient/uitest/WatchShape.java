package com.RobinNotBad.BiliClient.uitest;

/** 与产品算法独立的几何判定，坐标为整块显示屏上的物理像素。 */
final class WatchShape {
    static boolean point(float x, float y, int w, int h, boolean circle) {
        final float slack = 1f;
        if (!(x >= -slack && y >= -slack && x <= w + slack && y <= h + slack)) return false;
        if (!circle) return true;
        final float dx = x - w / 2f, dy = y - h / 2f;
        final float radius = Math.min(w, h) / 2f + slack;
        return dx * dx + dy * dy <= radius * radius;
    }

    static boolean box(float l, float t, float r, float b, int w, int h, boolean circle) {
        return r > l && b > t && point(l, t, w, h, circle) && point(r, t, w, h, circle)
                && point(l, b, w, h, circle) && point(r, b, w, h, circle);
    }
}
