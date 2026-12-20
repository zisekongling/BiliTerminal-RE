/*
 * Bilibili Protobuf Danmaku Parser
 * 用于解析新版 protobuf 格式的弹幕数据
 */

package master.flame.danmaku.danmaku.parser.android;

import android.graphics.Color;

import java.lang.reflect.Field;
import java.util.List;

import master.flame.danmaku.danmaku.model.BaseDanmaku;
import master.flame.danmaku.danmaku.model.IDisplayer;
import master.flame.danmaku.danmaku.model.android.DanmakuFactory;
import master.flame.danmaku.danmaku.model.android.Danmakus;
import master.flame.danmaku.danmaku.parser.BaseDanmakuParser;
import master.flame.danmaku.danmaku.util.DanmakuUtils;

/**
 * Bilibili 新版 Protobuf 格式弹幕解析器
 */
public class BiliProtobufDanmakuParser extends BaseDanmakuParser {

    private float mDispScaleX;
    private float mDispScaleY;
    private List<?> mDanmakuSegments; // 存储 DmSegMobileReply 列表

    public BiliProtobufDanmakuParser() {
    }

    /**
     * 设置弹幕分段数据
     * 
     * @param segments DmSegMobileReply 列表
     */
    public void setDanmakuSegments(List<?> segments) {
        this.mDanmakuSegments = segments;
    }

    @Override
    public Danmakus parse() {
        if (mDanmakuSegments == null || mDanmakuSegments.isEmpty()) {
            return new Danmakus();
        }

        Danmakus result = new Danmakus();
        int index = 0;
        final boolean forceScroll;
        try {
            forceScroll = sharedPreferences != null
                    && sharedPreferences.getBoolean("player_danmaku_forceR2L", false);
        } catch (Exception e) {
            e.printStackTrace();
            return result;
        }

        // 字段只在本次解析内复用。遇到不同模型重新解析，坏分段或坏条目只跳过自身。
        Field elemsField = null;
        Class<?> segmentType = null;
        ElementFields fields = null;
        for (Object segmentObj : mDanmakuSegments) {
            if (segmentObj == null) continue;
            List<?> elems;
            try {
                if (segmentType != segmentObj.getClass()) {
                    elemsField = segmentObj.getClass().getField("elems");
                    segmentType = segmentObj.getClass();
                }
                elems = (List<?>) elemsField.get(segmentObj);
            } catch (Exception e) {
                e.printStackTrace();
                continue;
            }
            if (elems == null) continue;
            for (Object elem : elems) {
                int itemIndex = index++;
                if (elem == null) continue;
                try {
                    if (fields == null || fields.type != elem.getClass()) {
                        fields = new ElementFields(elem.getClass());
                    }
                    BaseDanmaku item = parseDanmakuElem(elem, fields, itemIndex, forceScroll);
                    if (item != null) result.addItem(item);
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }

        return result;
    }

    private static final class ElementFields {
        final Class<?> type;
        final Field progress, mode, fontsize, color, content, midHash;

        ElementFields(Class<?> type) throws NoSuchFieldException {
            this.type = type;
            progress = type.getField("progress");
            mode = type.getField("mode");
            fontsize = type.getField("fontsize");
            color = type.getField("color");
            content = type.getField("content");
            midHash = type.getField("midHash");
        }
    }

    private BaseDanmaku parseDanmakuElem(Object elem, ElementFields fields, int index,
                                         boolean forceScroll) throws IllegalAccessException {
        int mode = fields.mode.getInt(elem);
        if (mode == 7 || mode == 8) return null;
        String content = (String) fields.content.get(elem);
        if (content == null || content.isEmpty()) return null;

        BaseDanmaku item = mContext.mDanmakuFactory.createDanmaku(forceScroll ? 1 : mode, mContext);
        if (item == null) return null;

        item.time = fields.progress.getInt(elem);
        DanmakuUtils.fillText(item, content);
        item.index = index;
        // 发送者标识供本人弹幕边框和黑名单过滤使用，字段值可以为空。
        item.userHash = (String) fields.midHash.get(elem);
        item.textSize = fields.fontsize.getInt(elem) * (mDispDensity - 0.6f);
        item.textColor = fields.color.getInt(elem) | 0xFF000000;
        item.textShadowColor = item.textColor <= Color.BLACK ? Color.WHITE : Color.BLACK;
        item.setTimer(mTimer);
        return item;
    }

    @Override
    public BaseDanmakuParser setDisplayer(IDisplayer disp) {
        super.setDisplayer(disp);
        mDispScaleX = mDispWidth / DanmakuFactory.BILI_PLAYER_WIDTH;
        mDispScaleY = mDispHeight / DanmakuFactory.BILI_PLAYER_HEIGHT;
        return this;
    }
}
