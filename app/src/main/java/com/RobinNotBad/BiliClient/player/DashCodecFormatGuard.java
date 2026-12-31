package com.RobinNotBad.BiliClient.player;

import android.media.MediaCodecInfo.CodecCapabilities;
import android.media.MediaCodecInfo.CodecProfileLevel;
import android.media.MediaFormat;

/** 仅否决 1080P60 路径中平台能力表明确不支持的备选；不更改 IJK 默认解码器或旧系统。 */
final class DashCodecFormatGuard {
    private DashCodecFormatGuard() {}
    // 数组下标是 Android 等级位编号，不是 FFmpeg 的 level_idc；不要直接比较两个编号。
    private static final int[] AVC = {10, 9, 11, 12, 13, 20, 21, 22, 30, 31, 32, 40, 41, 42, 50, 51, 52, 60, 61, 62};
    private static final int[] HEVC = {30, 60, 63, 90, 93, 120, 123, 150, 153, 156, 180, 183, 186};

    static boolean rulesOut(CodecCapabilities caps, String mime, int profile, int level, int w, int h) {
        if (caps == null || caps.profileLevels == null || caps.profileLevels.length == 0) return false;
        final int profileBit;
        final int levelBit;
        final int alternative;
        if ("video/avc".equals(mime)) {
            switch (profile) {
                case 66: profileBit = CodecProfileLevel.AVCProfileBaseline; break;
                case 66 | (1 << 9): profileBit = CodecProfileLevel.AVCProfileConstrainedBaseline; break;
                case 77: profileBit = CodecProfileLevel.AVCProfileMain; break;
                case 88: profileBit = CodecProfileLevel.AVCProfileExtended; break;
                case 100: profileBit = CodecProfileLevel.AVCProfileHigh; break;
                default: return false;
            }
            // 没有 constraint_set 标志的 1.1 可能是 1b；不据丢失的信息否决。
            if (level == 11) return false;
            alternative = profileBit == CodecProfileLevel.AVCProfileConstrainedBaseline ? CodecProfileLevel.AVCProfileBaseline : 0;
            levelBit = mask(AVC, level, 1);
        } else if ("video/hevc".equals(mime)) {
            if (profile == 1) profileBit = CodecProfileLevel.HEVCProfileMain;
            else if (profile == 2) profileBit = CodecProfileLevel.HEVCProfileMain10;
            else return false;
            // FFmpeg 回调没有 tier；取 Main tier 作必要条件，不据此宣称 High tier 或 HDR 受支持。
            levelBit = mask(HEVC, level, 2);
            alternative = 0;
            // 复合 HDR profile 的能力表有不同标法，不在这里推断 SDR/HDR 兼容。
            for (CodecProfileLevel offered : caps.profileLevels)
                if (offered != null && (offered.profile == CodecProfileLevel.HEVCProfileMain10HDR10 ||
                        offered.profile == CodecProfileLevel.HEVCProfileMain10HDR10Plus)) return false;
        } else return false;
        if (levelBit == 0) return false;
        try {
            MediaFormat required = MediaFormat.createVideoFormat(mime, w, h);
            required.setInteger(MediaFormat.KEY_FRAME_RATE, 60);
            required.setInteger(MediaFormat.KEY_PROFILE, profileBit);
            required.setInteger(MediaFormat.KEY_LEVEL, levelBit);
            if (caps.isFormatSupported(required)) return false;
            if (alternative != 0) {
                required.setInteger(MediaFormat.KEY_PROFILE, alternative);
                if (caps.isFormatSupported(required)) return false;
            }
            return true;
        } catch (RuntimeException unknown) {
            // 能力表异常不是不支持，保留原有选择。
            return false;
        }
    }

    private static int mask(int[] ids, int raw, int step) {
        for (int i = 0; i < ids.length; i++) if (ids[i] == raw) return 1 << (i * step);
        return 0;
    }
}
