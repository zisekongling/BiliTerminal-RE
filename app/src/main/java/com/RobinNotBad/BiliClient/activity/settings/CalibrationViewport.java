package com.RobinNotBad.BiliClient.activity.settings;

/** 校准数据永远采用旋转后的显示器像素。窗口只决定如何展示，绝不作为存档尺寸。 */
final class CalibrationViewport {
    enum Mode { PHYSICAL, FITTED, OFFER_FITTED, RESTRICTED }
    final Mode mode;
    final float scale, dx, dy;
    private CalibrationViewport(Mode mode, float s, float dx, float dy) {
        this.mode = mode;
        this.scale = s;
        this.dx = dx;
        this.dy = dy;
    }

    /** stable 四边为系统栏/缺口可能保留的像素，不以正好覆盖第一帧作为全屏判据。 */
    static CalibrationViewport measure(int sw, int sh, int x, int y, int w, int h,
                                        int l, int t, int r, int b, boolean multiWindow) {
        final int epsilon = 2;
        int right = sw - x - w, bottom = sh - y - h;
        boolean inside = sw > 0 && sh > 0 && w > 0 && h > 0 && x >= -epsilon && y >= -epsilon
                && right >= -epsilon && bottom >= -epsilon;
        if (!multiWindow && inside && x <= epsilon && right <= epsilon && y <= epsilon && bottom <= epsilon)
            return new CalibrationViewport(Mode.PHYSICAL, 1f, -x, -y);
        // 只信有系统 inset 依据的缺口；显示器的大部分都不在窗口时，不把小窗当封闭轮廓。
        boolean accounted = !multiWindow && inside && w >= sw * .70f && h >= sh * .70f
                && x <= l + epsilon && y <= t + epsilon && right <= r + epsilon && bottom <= b + epsilon;
        float s = (w > 0 && h > 0 && sw > 0 && sh > 0) ? Math.min((float)w / sw, (float)h / sh) : 1f;
        // 有些全屏 ROM 不报告系统栏 inset。接近整屏时可以明确选择缩放示意，不静默放行。
        boolean offer = !multiWindow && inside && w >= sw * .85f && h >= sh * .85f;
        return new CalibrationViewport(accounted ? Mode.FITTED : (offer ? Mode.OFFER_FITTED : Mode.RESTRICTED),
                s, (w - sw * s) / 2f, (h - sh * s) / 2f);
    }

    int physicalDrag(float localDelta) { return Math.round(localDelta / scale); }
}
