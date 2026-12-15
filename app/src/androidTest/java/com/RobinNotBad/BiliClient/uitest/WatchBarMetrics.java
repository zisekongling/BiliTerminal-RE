package com.RobinNotBad.BiliClient.uitest;

import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.List;

/**
 * 圆屏底栏的竖向留白检查（26.12.15）。
 *
 * <p>圆屏适配后按钮会改成「文字 + 上下小内边距」的紧凑高度，但原来布局里的
 * {@code minHeight} 或伸进屏幕圆角的 padding 会继续把整条撑高：文字仍只有一行，
 * 栏却高出十几个到几十 dp，底栏看上去浮在屏幕中间。这里不看资源名、不写死 dp，
 * 直接比较控件**实际高度**与它的文字行框加内边距；多出来的就是虚高。</p>
 *
 * <p>只查圆屏且 {@code UI_ROUND=true} 的页面：方屏沿用原始 48dp 触控高度，
 * 那是设计值，不是缺陷。只查横向操作条的直接 TextView 子控件；被「⋯ 更多」
 * 收起的按钮宽度为 0，已经没有可见占位，跳过。</p>
 */
final class WatchBarMetrics {
    private WatchBarMetrics() {}

    /**
     * @param bar     底栏容器（manageBar / multiEntryBar / multiSelectBar / cache_bottom_bar）
     * @param adapted 本页是否处于圆屏适配态；方屏或未适配直接跳过
     * @param label   页面/状态的日志名称
     * @param fixture 当前分辨率、字号等完整用例名
     * @param out     本用例的失败收集器
     */
    static void checkCompact(View bar, boolean adapted, String label, String fixture, List<String> out) {
        if (!adapted || !(bar instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) bar;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE || !child.isShown()
                    || child.getWidth() <= 0 || child.getHeight() <= 0) continue;
            // 只量普通文字按钮；MaterialButton 等自带造型的控件不属于这套紧凑规则。
            if (child.getClass() != TextView.class) continue;
            TextView text = (TextView) child;
            CharSequence content = text.getText();
            if (content == null || content.length() == 0) continue;
            ViewGroup.LayoutParams lp = text.getLayoutParams();
            // 固定高度是显式设计值；本规则只约束 wrap_content 被 minHeight 撑高的情况。
            if (lp == null || lp.height != ViewGroup.LayoutParams.WRAP_CONTENT) continue;
            Layout layout = text.getLayout();
            if (layout == null || layout.getLineCount() == 0) continue;

            int padding = text.getTotalPaddingTop() + text.getTotalPaddingBottom();
            int contentHeight = layout.getHeight();
            int excess = text.getHeight() - contentHeight - padding;
            if (text.getMinimumHeight() == 0 && excess <= 1) continue;
            out.add(fixture + "：" + label + "底栏「" + content + "」竖向虚高：实际 "
                    + text.getHeight() + "px，文字 " + contentHeight + "px + 上下内边距 "
                    + padding + "px，多余 " + excess + "px，minHeight="
                    + text.getMinimumHeight() + "px");
        }
    }
}
