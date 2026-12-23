package com.RobinNotBad.BiliClient.activity.settings.login

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.util.AccountManager
import com.RobinNotBad.BiliClient.util.CredentialQrCodec
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.QRCodeUtil
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.google.android.material.button.MaterialButton

/**
 * 当前账号单步凭据二维码页（供另一台设备上的客户端扫描导入）。
 *
 * 采用 GZIP + Base64URL 编码（见 [CredentialQrCodec]），并使用 M 级容错降低二维码密度，
 * 提高手表小屏识别率；点击二维码可在大 / 中 / 小三档之间切换。
 */
class CredentialQrActivity : BaseActivity() {

    private enum class ZoomLevel(val heightRatio: Float, val widthRatio: Float, val toastRes: Int) {
        MEDIUM(0.68f, 0.90f, R.string.credential_qr_zoom_medium),
        LARGE(0.86f, 0.98f, R.string.credential_qr_zoom_large),
        SMALL(0.50f, 0.72f, R.string.credential_qr_zoom_small);

        fun next(): ZoomLevel = when (this) {
            MEDIUM -> LARGE
            LARGE -> SMALL
            SMALL -> MEDIUM
        }
    }

    private lateinit var qrCard: View
    private lateinit var qrImage: ImageView
    private lateinit var hintView: TextView
    private var payload: String = ""
    private var zoomLevel = ZoomLevel.MEDIUM

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 二维码等同于登录凭据，禁止进入最近任务快照和录屏。
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(R.layout.activity_credential_qr)
        setPageName(getString(R.string.pagename_credential_qr))

        qrCard = findViewById(R.id.credentialQrCard)
        qrImage = findViewById(R.id.credentialQrImage)
        hintView = findViewById(R.id.credentialQrHint)
        val accountView = findViewById<TextView>(R.id.credentialQrAccount)
        findViewById<MaterialButton>(R.id.credentialQrClose).setOnClickListener { finish() }

        val mid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)
        if (mid > 0L) {
            accountView.text = getString(R.string.credential_qr_account_uid, mid)
            accountView.visibility = View.VISIBLE
        }

        val exported = AccountManager.exportCurrentAccount()
        if (exported.isEmpty()) {
            qrCard.visibility = View.GONE
            hintView.setText(R.string.msg_specialloginactivity_009)
            return
        }

        val encoded = CredentialQrCodec.encode(exported)
        if (encoded.isNullOrEmpty()) {
            qrCard.visibility = View.GONE
            hintView.setText(R.string.credential_qr_failed)
            return
        }
        if (encoded.length > CredentialQrCodec.MAX_QR_CHARS) {
            qrCard.visibility = View.GONE
            hintView.setText(R.string.credential_qr_too_large)
            return
        }

        payload = encoded
        qrCard.setOnClickListener {
            zoomLevel = zoomLevel.next()
            renderQr()
            MsgUtil.showMsg(getString(zoomLevel.toastRes))
        }
        renderQr()
    }

    private fun renderQr() {
        val size = calcQrSizePx()
        // 凭据载荷比普通链接长，使用 L/M 容错减少模块密度，手表屏幕更容易扫出
        val errorLevel = if (payload.length > 900) "L" else "M"
        val raw = QRCodeUtil.createQRCodeBitmap(
            payload,
            size,
            size,
            "UTF-8",
            errorLevel,
            "2",
            Color.BLACK,
            Color.WHITE
        )
        if (raw == null) {
            Logu.w("CredentialQrActivity", "生成凭据二维码失败，len=${payload.length} size=$size")
            qrCard.visibility = View.GONE
            hintView.setText(R.string.credential_qr_failed)
            return
        }
        val plate = ensureWhitePlate(raw)
        qrImage.setImageBitmap(plate)
        val lp = qrImage.layoutParams
        lp.width = plate.width
        lp.height = plate.height
        qrImage.layoutParams = lp
    }

    private fun calcQrSizePx(): Int {
        val metrics = resources.displayMetrics
        val layoutPadding = resources.getDimensionPixelSize(R.dimen.activity_padding_horizontal)
        val platePadding = (10f * metrics.density).toInt()
        val screenWidth = if (window_width > 0) window_width else metrics.widthPixels
        val screenHeight = if (window_height > 0) window_height else metrics.heightPixels
        val byWidth = ((screenWidth - (layoutPadding + platePadding) * 2) * zoomLevel.widthRatio).toInt()
        val byHeight = (screenHeight * zoomLevel.heightRatio).toInt()
        return minOf(byWidth, byHeight).coerceIn(HARD_MIN_QR_PX, MAX_QR_PX)
    }

    private fun ensureWhitePlate(src: Bitmap): Bitmap {
        val corner = src.getPixel(0, 0)
        val isOpaqueWhite = Color.alpha(corner) == 255 &&
            Color.red(corner) > 0xF0 && Color.green(corner) > 0xF0 && Color.blue(corner) > 0xF0
        if (isOpaqueWhite) return src
        return try {
            val plate = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(plate)
            canvas.drawColor(Color.WHITE)
            canvas.drawBitmap(src, 0f, 0f, null)
            plate
        } catch (t: Throwable) {
            Logu.w("CredentialQrActivity", "二维码白底兜底失败: ${t.message}")
            src
        }
    }

    private companion object {
        const val HARD_MIN_QR_PX = 200
        const val MAX_QR_PX = 760
    }
}
