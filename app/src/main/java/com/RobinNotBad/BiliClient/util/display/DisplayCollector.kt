package com.RobinNotBad.BiliClient.util.display

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.util.DisplayMetrics
import android.view.Surface
import android.view.View
import android.view.WindowManager
import com.RobinNotBad.BiliClient.BuildConfig
import com.RobinNotBad.BiliClient.ui.appearance.ImmersiveMode
import com.RobinNotBad.BiliClient.ui.widget.TopbarHeightPolicy
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UiScaleInput
import com.RobinNotBad.BiliClient.util.view.CalibrationRecoveryPolicy
import com.RobinNotBad.BiliClient.util.view.PaddingSettings
import com.RobinNotBad.BiliClient.util.view.ScreenCalibration
import com.RobinNotBad.BiliClient.util.view.ScreenProfile

/**
 * 把本机当前的屏幕状态采成一份 [SampleInput]。
 *
 * 三条硬规矩：
 * 1. **只读**——不写任何偏好、不改本地校准。特别是不能调 `ScreenCalibration.state()`：
 *    它在分辨率变化时会写回换算结果、极端配置下还会直接清掉用户的校准。下面的 [calibrationShape]
 *    是它那段逻辑的**无副作用**复刻。
 * 2. **不抛异常**——采集失败只是「这次不上传」，返回一句可读原因。
 * 3. 型号只在用户打开「包含设备型号」时才带。
 */
object DisplayCollector {

    /** 采集结果：成功给 [input]，失败给一句可读原因。 */
    data class CollectResult(val input: SampleInput?, val reason: String?)

    fun clientInfo(): DisplayClientInfo = DisplayClientInfo(
        appVersionName = BuildConfig.VERSION_NAME,
        appVersionCode = BuildConfig.VERSION_CODE,
        flavor = if (BuildConfig.COEXIST) "coexist" else "standard"
    )

    /** 品牌线索（`RoundScreenCompat` 里那份是 private，这里自己拼一份）。 */
    fun brandHints(): String = try {
        listOf(Build.MANUFACTURER, Build.BRAND, Build.MODEL, Build.DEVICE, Build.PRODUCT)
            .joinToString(" ") { it ?: "" }
            .lowercase()
    } catch (t: Throwable) {
        ""
    }

    /** 手表形态判断（`RoundScreenCompat.isWatchUi` 是 private，这里同口径自己判）。 */
    fun watchUi(context: Context): Boolean = try {
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)) true
        else {
            val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
            uiMode?.currentModeType == Configuration.UI_MODE_TYPE_WATCH
        }
    } catch (t: Throwable) {
        false
    }

    @Suppress("DEPRECATION")
    fun realMetrics(context: Context): DisplayMetrics? = try {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        val display = wm?.defaultDisplay
        if (display == null) {
            null
        } else {
            val metrics = DisplayMetrics()
            display.getRealMetrics(metrics)
            if (metrics.widthPixels > 0 && metrics.heightPixels > 0) metrics else null
        }
    } catch (t: Throwable) {
        null
    }

    @Suppress("DEPRECATION")
    fun rotation(context: Context): Int = try {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        (wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0).coerceIn(0, 3)
    } catch (t: Throwable) {
        0
    }

    fun deviceInfo(context: Context, includeModel: Boolean): DisplayDeviceInfo {
        val real = realMetrics(context)
        val shortEdgeDp = if (real != null && real.densityDpi > 0) {
            minOf(real.widthPixels, real.heightPixels) * 160f / real.densityDpi
        } else {
            0f
        }
        val category = DisplayDeviceCategory.of(watchUi(context), shortEdgeDp, brandHints())
        return if (includeModel) {
            DisplayDeviceInfo(
                category = category,
                brand = clip(Build.MANUFACTURER, DisplaySamplePayload.MAX_BRAND),
                model = clip(Build.MODEL, DisplaySamplePayload.MAX_MODEL),
                sdkInt = Build.VERSION.SDK_INT
            )
        } else {
            DisplayDeviceInfo.withoutModel(category, Build.VERSION.SDK_INT)
        }
    }

    /** 显示段：物理轮廓 + 系统限制。 */
    fun metricsInfo(context: Context, rootView: View?): DisplayMetricsInfo? {
        val real = realMetrics(context) ?: return null
        val physW = real.widthPixels
        val physH = real.heightPixels
        val window = try {
            context.resources.displayMetrics
        } catch (t: Throwable) {
            null
        } ?: return null
        // 有的 ROM 在应用改了 density 之后会把窗口尺寸也重算成别的值，这里只取「不超过物理尺寸」的那一份
        val winW = window.widthPixels.coerceIn(0, physW)
        val winH = window.heightPixels.coerceIn(0, physH)
        val systemDensityDpi = if (real.densityDpi > 0) real.densityDpi else window.densityDpi
        val densityPref = SharedPreferencesUtil.getInt(SettingsKeys.DENSITY, UiScaleInput.DENSITY_UNSET)
        val dpiTimes = UiScaleInput.validUiSizeScale(SharedPreferencesUtil.getFloat(SettingsKeys.DPI, 1.0f))
        val targetDensityDpi = UiScaleInput.resolveDensityDpi(systemDensityDpi, densityPref, dpiTimes)
        val systemFontScale = try {
            Resources.getSystem().configuration.fontScale
        } catch (t: Throwable) {
            1f
        }
        val fontScale = UiScaleInput.resolveFontScale(
            systemFontScale,
            targetDensityDpi != systemDensityDpi,
            SharedPreferencesUtil.getFloat(SettingsKeys.FONT_SIZE_SCALE, UiScaleInput.FONT_SCALE_DEFAULT)
        )
        val insets = DisplayInsets.clamp(DisplayInsets.read(context, rootView), physW, physH)
        val cutout = DisplayInsets.readCutout(rootView)?.let { DisplayInsets.clamp(it, physW, physH) }
        return DisplayMetricsInfo(
            physicalWidthPx = physW,
            physicalHeightPx = physH,
            windowWidthPx = winW,
            windowHeightPx = winH,
            densityDpi = systemDensityDpi,
            density = targetDensityDpi / 160f,
            fontScale = fontScale,
            uiScale = dpiTimes,
            rotation = rotation(context),
            systemReportsRound = RoundScreenCompat.reportedRound(context),
            insets = insets,
            cutout = cutout
        )
    }

    /**
     * 用户确认过的校准（无副作用版）。
     *
     * 复刻 `ScreenCalibration.state()` 的换算 / 回退判断，但**一处都不写**。
     * 「待确认」（分辨率变过、换算结果还没经用户确认）的校准不贡献：那是机器换算出来的，
     * 不是用户确认的几何，报上去只会污染样本。
     */
    fun calibrationShape(context: Context): CalibrationShape? {
        val parsed = ScreenProfile.parse(ScreenCalibration.raw)
        if (parsed.error == ScreenProfile.DecodeError.EMPTY) return null
        val stored = parsed.profile ?: return null
        if (ScreenCalibration.pending) return null
        val size = ScreenCalibration.screen(context)
        val rotated = stored.atRotation(size.rotation)
        val effective = rotated.takeIf { it.width == size.width && it.height == size.height }
            ?: rotated.scaledTo(size.width, size.height)
            ?: return null
        if (CalibrationRecoveryPolicy.rollbackReason(effective) != null) return null
        if (!effective.valid()) return null
        return CalibrationShape(
            source = "manual",
            shape = shapeName(effective.shape),
            bounds = InsetsBox(effective.left, effective.top, effective.right, effective.bottom),
            radii = effective.radii.take(4),
            previewConfirmed = true,
            autoDetected = autoDetected(context, size)
        )
    }

    /**
     * 自动识别结果：与校准界面「没有存档时的默认草稿」同一口径
     * （圆屏排版开着就猜圆 / 椭圆，否则矩形），只猜形状、不猜边界。
     */
    fun autoDetected(context: Context, base: ScreenProfile): AutoDetectedShape {
        val draft = if (RoundScreenCompat.isRoundModeEnabled(context)) {
            base.copy(shape = if (base.width == base.height) ScreenProfile.Shape.CIRCLE else ScreenProfile.Shape.ELLIPSE)
        } else {
            base
        }
        return AutoDetectedShape(
            shape = shapeName(draft.shape),
            bounds = InsetsBox(draft.left, draft.top, draft.right, draft.bottom),
            radii = draft.radii.take(4)
        )
    }

    /** 布局偏好段：圆屏排版开关 / 沉浸式 / 顶栏高度（与 `BaseActivity.applyTopbarHeight` 同口径换算）。 */
    fun layout(context: Context, density: Float): LayoutPrefs = LayoutPrefs(
        roundMode = try {
            RoundScreenCompat.isRoundModeEnabled(context)
        } catch (t: Throwable) {
            false
        },
        immersive = try {
            ImmersiveMode.isEnabled()
        } catch (t: Throwable) {
            false
        },
        topbarHeightPx = try {
            val rawDp = SharedPreferencesUtil.getInt(SettingsKeys.TOPBAR_HEIGHT, TopbarHeightPolicy.DEFAULT_DP)
            TopbarHeightPolicy.resolveMinHeightPx(rawDp, density)
        } catch (t: Throwable) {
            0
        }
    )

    /** 采一整份样本输入；失败给一句可读原因。 */
    fun collect(context: Context, includeModel: Boolean, rootView: View? = null): CollectResult {
        val display = metricsInfo(context, rootView)
            ?: return CollectResult(null, "读不到屏幕尺寸")
        val calibration = calibrationShape(context)
            ?: return CollectResult(null, "没有可用的屏幕校准（先在「屏幕校准」里保存一次；待确认的校准不贡献）")
        val pad = try {
            PaddingSettings.readPercents()
        } catch (t: Throwable) {
            null
        } ?: return CollectResult(null, "读不到界面边距设置")
        return CollectResult(
            SampleInput(
                client = clientInfo(),
                device = deviceInfo(context, includeModel),
                display = display,
                calibration = calibration,
                padding = PaddingPercents(pad.h, pad.top, pad.bottom),
                layout = layout(context, display.density)
            ),
            null
        )
    }

    private fun shapeName(shape: ScreenProfile.Shape): String = when (shape) {
        ScreenProfile.Shape.RECT -> "rect"
        ScreenProfile.Shape.ROUNDED -> "rounded"
        ScreenProfile.Shape.CIRCLE -> "circle"
        ScreenProfile.Shape.ELLIPSE -> "ellipse"
    }

    private fun clip(raw: String?, limit: Int): String {
        val clean = (raw ?: "").trim()
        return if (clean.length > limit) clean.substring(0, limit) else clean
    }
}
