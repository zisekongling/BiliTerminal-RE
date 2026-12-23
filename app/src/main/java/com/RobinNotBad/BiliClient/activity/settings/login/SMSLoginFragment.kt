package com.RobinNotBad.BiliClient.activity.settings.login

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.CountDownTimer
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.viewpager.widget.ViewPager
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.SplashActivity
import com.RobinNotBad.BiliClient.activity.base.BaseFragment
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.api.SmsLoginCookies
import com.RobinNotBad.BiliClient.api.CookiesApi
import com.RobinNotBad.BiliClient.api.LoginApi
import com.RobinNotBad.BiliClient.util.AccountManager
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.google.android.material.card.MaterialCardView
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

class SMSLoginFragment : BaseFragment() {
    private lateinit var phoneInput: EditText
    private lateinit var smsCodeInput: EditText
    private lateinit var sendSmsText: TextView
    private lateinit var smsModeSwitchText: TextView
    private lateinit var statusText: TextView
    private var from_setup: Boolean = false
    var isWebMode: Boolean = false
    private var countDownTimer: CountDownTimer? = null

    private var captchaToken: String? = null
    private var captchaChallenge: String? = null
    private var geetestChallenge: String? = null
    private var geetestValidate: String? = null
    private var geetestSeccode: String? = null
    // 验证码、通道、手机号必须同一次签发，收齐后一次发布给主线程。
    private class SmsTicket(val phone: String, val key: String, val sessionId: String, val viaApp: Boolean)
    private var ticket: SmsTicket? = null
    private var sendGeneration = 0

    private lateinit var captchaLauncher: ActivityResultLauncher<Intent>

    companion object {
        fun newInstance(from_setup: Boolean): SMSLoginFragment {
            val args = Bundle()
            args.putBoolean("from_setup", from_setup)
            val fragment = SMSLoginFragment()
            fragment.arguments = args
            return fragment
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bundle = arguments
        if (bundle != null) from_setup = bundle.getBoolean("from_setup", false)

        captchaLauncher = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                geetestChallenge = result.data!!.getStringExtra(CaptchaWebViewActivity.RESULT_CHALLENGE)
                geetestValidate = result.data!!.getStringExtra(CaptchaWebViewActivity.RESULT_VALIDATE)
                geetestSeccode = result.data!!.getStringExtra(CaptchaWebViewActivity.RESULT_SECCODE)
                doSendSms()
            } else if (result.resultCode == CaptchaWebViewActivity.RESULT_UNAVAILABLE) {
                // 同 PasswordLoginFragment：把「设备不支持」和「用户取消」分开报，并给出可走的路
                setStatusText(getAppContext().getString(R.string.msg_login_status_passwordloginfragment_001))
            } else {
                setStatusText(getAppContext().getString(R.string.msg_login_status_passwordloginfragment_002))
            }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        return inflater.inflate(R.layout.fragment_sms_login, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        phoneInput = view.findViewById(R.id.phoneInput)
        smsCodeInput = view.findViewById(R.id.smsCodeInput)
        sendSmsText = view.findViewById(R.id.sendSmsText)
        smsModeSwitchText = view.findViewById(R.id.smsModeSwitchText)
        statusText = view.findViewById(R.id.statusText)
        val sendSmsBtn = view.findViewById<MaterialCardView>(R.id.sendSmsBtn)
        val confirmBtn = view.findViewById<MaterialCardView>(R.id.confirmBtn)
        val switchToPwdBtn = view.findViewById<MaterialCardView>(R.id.switchToPwdBtn)
        val smsModeSwitch = view.findViewById<MaterialCardView>(R.id.smsModeSwitch)

        sendSmsBtn.setOnClickListener {
            // 倒计时禁用的是文字，外层卡片仍会收到点击，不能让误触作废刚收到的验证码。
            if (!sendSmsText.isEnabled) return@setOnClickListener
            val phone = phoneInput.text.toString().trim()
            if (phone.isEmpty() || phone.length < 11) {
                setStatusText(getAppContext().getString(R.string.msg_login_status_smsloginfragment_001))
                return@setOnClickListener
            }
            getCaptchaAndVerify()
        }

        confirmBtn.setOnClickListener {
            val phone = phoneInput.text.toString().trim()
            val code = smsCodeInput.text.toString().trim()
            if (phone.isEmpty() || code.isEmpty()) {
                setStatusText(getAppContext().getString(R.string.msg_login_status_smsloginfragment_002))
                return@setOnClickListener
            }
            val issued = ticket
            if (issued == null || issued.phone != phone) {
                setStatusText(getAppContext().getString(R.string.msg_login_status_smsloginfragment_003))
                return@setOnClickListener
            }
            doSmsLogin(issued, code)
        }

        switchToPwdBtn.setOnClickListener {
            if (activity != null) {
                val viewPager = activity!!.findViewById<ViewPager>(R.id.viewPager)
                viewPager?.currentItem = 1
            }
        }

        smsModeSwitch.setOnClickListener {
            if (!isWebMode) {
                TerminalDialog.confirm(
                    context = requireContext(),
                    title = getString(R.string.login_switch_web_confirm_title),
                    message = getString(R.string.login_switch_web_confirm_message),
                    confirmText = getString(R.string.login_switch_web_confirm_ok),
                    cancelText = getString(R.string.login_switch_web_confirm_cancel),
                    confirmIsDanger = false
                ) {
                    if (!isAdded) return@confirm
                    applySmsMode(true)
                }.show()
            } else {
                applySmsMode(false)
            }
        }

        updateModeUI()
    }

    private fun applySmsMode(webMode: Boolean) {
        isWebMode = webMode
        // 切换通道时作废旧 ticket 并重置倒计时，避免把一条通道签发的凭据提交给另一条通道
        sendGeneration++
        ticket = null
        countDownTimer?.cancel()
        sendSmsText.text = getAppContext().getString(R.string.text_sms_get_code)
        sendSmsText.isEnabled = true
        updateModeUI()
        setStatusText("")
    }

    private fun updateModeUI() {
        smsModeSwitchText.text = getAppContext().getString(
            if (isWebMode) R.string.text_sms_mode_web else R.string.text_sms_mode_app
        )
    }

    private fun setStatusText(text: String) {
        if (!isAdded) return
        CenterThreadPool.runOnUiThread {
            statusText.visibility = View.VISIBLE
            statusText.text = text
        }
    }

    @SuppressLint("SetTextI18n")
    private fun getCaptchaAndVerify() {
        setStatusText(getAppContext().getString(R.string.msg_login_status_passwordloginfragment_004))
        ticket = null
        val generation = ++sendGeneration
        CenterThreadPool.run {
            try {
                // checkCookies 失败不应阻塞登录，内部捕获异常
                try {
                    CookiesApi.checkCookies(true)
                } catch (e: IOException) {
                    android.util.Log.e("SMSLogin", "checkCookies网络请求失败: ${e.message}")
                } catch (e: JSONException) {
                    android.util.Log.e("SMSLogin", "checkCookies数据解析失败: ${e.message}")
                }
                val captchaResp = LoginApi.getCaptcha()
                if (captchaResp.optInt("code", -1) != 0) {
                    val msg = captchaResp.optString("message", getAppContext().getString(R.string.msg_unknown_error))
                    setStatusText(getAppContext().getString(R.string.err_sms_api, msg))
                    return@run
                }
                val data = captchaResp.getJSONObject("data")
                captchaToken = data.getString("token")
                val geetest = data.getJSONObject("geetest")
                val gt = geetest.getString("gt")
                this.captchaChallenge = geetest.getString("challenge")

                CenterThreadPool.runOnUiThread {
                    // 判活必须在 Runnable 内部：投递到真正执行之间用户可能已经离开登录页
                    if (!isAdded || generation != sendGeneration) return@runOnUiThread
                    setStatusText("")
                    val intent = Intent(requireContext(), CaptchaWebViewActivity::class.java)
                    intent.putExtra(CaptchaWebViewActivity.EXTRA_GT, gt)
                    intent.putExtra(CaptchaWebViewActivity.EXTRA_CHALLENGE, captchaChallenge)
                    captchaLauncher.launch(intent)
                }
            } catch (e: IOException) {
                setStatusText(getAppContext().getString(R.string.msg_network_error_retry))
            } catch (e: JSONException) {
                setStatusText(getAppContext().getString(R.string.msg_login_status_passwordloginfragment_005))
            }
        }
    }

    @SuppressLint("SetTextI18n")
    private fun doSendSms() {
        val seccode = LoginApi.normalizeSeccode(geetestValidate, geetestSeccode)

        val generation = sendGeneration
        setStatusText(getAppContext().getString(R.string.msg_login_status_smsloginfragment_004))
        val phone = phoneInput.text.toString().trim()

        CenterThreadPool.run {
            try {
                // 默认优先 APP 端（可拿 access_token），用户手动切到 WEB 端时直走 Web 接口。
                val sessionId = LoginApi.newLoginSessionId()
                val result: JSONObject
                val code: Int
                val usedAppApi: Boolean
                if (isWebMode) {
                    result = LoginApi.smsSend(phone, captchaToken, captchaChallenge, geetestValidate, seccode)
                    code = result.optInt("code", -1)
                    usedAppApi = false
                } else {
                    val buvid = LoginApi.genBuvid()
                    var appResult = LoginApi.smsSendApp(
                        phone, sessionId, captchaToken, captchaChallenge, geetestValidate, seccode, buvid
                    )
                    var appCode = appResult.optInt("code", -1)
                    var viaApp = true

                    // 只在这条通道「短信根本没发出去」时才回退 web 端：否则会重复发送、还会撞 60 秒 CD
                    if (LoginApi.smsShouldFallbackToWeb(appCode)) {
                        Logu.w("SMSLogin", "APP 端发送短信失败（code=$appCode），回退 web 端重试")
                        appResult = LoginApi.smsSend(phone, captchaToken, captchaChallenge, geetestValidate, seccode)
                        appCode = appResult.optInt("code", -1)
                        viaApp = false
                    }
                    result = appResult
                    code = appCode
                    usedAppApi = viaApp
                }

                if (code == 0) {
                    val key = result.optJSONObject("data")?.optString("captcha_key")
                    if (key.isNullOrBlank() || key == "null") throw JSONException("短信凭据为空")
                    CenterThreadPool.runOnUiThread {
                        if (!isAdded || generation != sendGeneration) return@runOnUiThread
                        ticket = SmsTicket(phone, key, sessionId, usedAppApi)
                        setStatusText(getAppContext().getString(R.string.msg_login_status_smsloginfragment_005))
                        startCountDown()
                    }
                } else if (code == -105) {
                    setStatusText(getAppContext().getString(R.string.msg_login_status_passwordloginfragment_011))
                } else {
                    val message = result.optString("message", getAppContext().getString(R.string.text_sms_send_failed_default))
                    setStatusText(getAppContext().getString(R.string.err_sms_send_failed, message))
                }
            } catch (e: IOException) {
                setStatusText(getAppContext().getString(R.string.msg_network_error_retry))
            } catch (e: JSONException) {
                setStatusText(getAppContext().getString(R.string.msg_login_status_smsloginfragment_006))
            }
        }
    }

    private fun startCountDown() {
        countDownTimer?.cancel()
        countDownTimer = object : CountDownTimer(60000, 1000) {
            override fun onTick(millisUntilFinished: Long) {
                if (isAdded) {
                    CenterThreadPool.runOnUiThread {
                        sendSmsText.text = getAppContext().getString(R.string.text_sms_resend, millisUntilFinished / 1000)
                        sendSmsText.isEnabled = false
                    }
                }
            }

            override fun onFinish() {
                if (isAdded) {
                    CenterThreadPool.runOnUiThread {
                        sendSmsText.text = getAppContext().getString(R.string.text_sms_get_code)
                        sendSmsText.isEnabled = true
                    }
                }
            }
        }
        countDownTimer!!.start()
    }

    @SuppressLint("SetTextI18n")
    private fun doSmsLogin(issued: SmsTicket, code: String) {
        val generation = NetWorkUtil.getAccountGeneration()
        setStatusText(getAppContext().getString(R.string.msg_login_status_passwordloginfragment_008))
        CenterThreadPool.run {
            try {
                // 与发送短信时走同一条通道：captcha_key 与 login_session_id 都是按通道签发的，
                // 交叉使用服务端只会回「验证码错误」
                val response = if (issued.viaApp) {
                    LoginApi.smsLoginApp(issued.phone, issued.sessionId, code, issued.key)
                } else {
                    LoginApi.smsLogin(issued.phone, code, issued.key)
                }
                val result = response.use { JSONObject(it.body()!!.string()) }
                val respCode = result.optInt("code", -1)

                if (respCode == 0) {
                    val cookies = SmsLoginCookies.collect(
                        result.optJSONObject("data"), response.request().url().host(), response.headers("Set-Cookie"),
                        SharedPreferencesUtil.getString(SharedPreferencesUtil.cookies, "")
                    )
                    if (cookies == null) {
                        setStatusText(getAppContext().getString(R.string.msg_sms_credentials_incomplete))
                        return@run
                    }
                    handleLoginSuccess(result, cookies, generation)
                } else if (respCode == 1006) {
                    setStatusText(getAppContext().getString(R.string.msg_login_status_smsloginfragment_007))
                } else if (respCode == 1007) {
                    setStatusText(getAppContext().getString(R.string.msg_login_status_smsloginfragment_008))
                } else {
                    val message = result.optString("message", getAppContext().getString(R.string.text_sms_login_failed_default))
                    setStatusText(getAppContext().getString(R.string.err_sms_login_failed, message))
                }
            } catch (e: IOException) {
                setStatusText(getAppContext().getString(R.string.msg_network_error_retry))
            } catch (e: JSONException) {
                setStatusText(getAppContext().getString(R.string.msg_login_status_smsloginfragment_006))
            }
        }
    }

    private fun handleLoginSuccess(loginJson: JSONObject, cookies: String, generation: Long) {
        // doSmsLogin 已在工作线程，直接使用这一次回包，避免再次排队时被其他请求抢先。
        try {
            val loginData = loginJson.optJSONObject("data")
            val tokenInfo = if (loginData != null) loginData.optJSONObject("token_info") else null
            var refreshToken = if (tokenInfo != null && !tokenInfo.isNull("refresh_token")) tokenInfo.optString("refresh_token", "") else ""
            if ((refreshToken.isEmpty() || refreshToken == "null") && loginData != null && !loginData.isNull("refresh_token")) {
                refreshToken = loginData.optString("refresh_token", "")
            }
            if (refreshToken == "null") refreshToken = ""

            // Web 短信登录通常不下发 access_token，显式过滤 JSON null 并交由 AccountManager 清空残留
            var accessKey = if (tokenInfo != null && !tokenInfo.isNull("access_token")) tokenInfo.optString("access_token", "") else ""
            if ((accessKey.isEmpty() || accessKey == "null") && loginData != null && !loginData.isNull("access_token")) {
                accessKey = loginData.optString("access_token", "")
            }
            if (accessKey == "null") accessKey = ""

            // mid 从 Cookie 读，取不到就按失败处理：原来直接 .toLong() 抛异常后
            // 会被外层 catch 成「登录成功但处理异常」，而凭证已经写了一半
            val mid = NetWorkUtil.getInfoFromCookie("DedeUserID", cookies).toLongOrNull()
            if (mid == null || mid <= 0L) {
                setStatusText(getAppContext().getString(R.string.msg_login_status_passwordloginfragment_013))
                return
            }

            // 统一入口：整套凭证一次性替换（缺失字段显式写空 + 升账号代际）
            if (generation != NetWorkUtil.getAccountGeneration()) return
            if (!AccountManager.applyCredentials(mid, "", cookies, refreshToken, accessKey, "")) {
                setStatusText(getAppContext().getString(R.string.msg_sms_credentials_incomplete))
                return
            }
            AccountManager.saveCurrentAccount()

            try {
                LoginApi.requestSSOs()
            } catch (e: Exception) {
                Logu.e("SMSLogin", "上报 SSO 失败：${e.message}")
            }

            CenterThreadPool.runOnUiThread {
                if (!isAdded) return@runOnUiThread
                val instance: InstanceActivity? = BiliTerminal.getInstanceActivityOnTop()
                if (instance != null && !instance.isDestroyed) instance.finish()

                startActivity(Intent(requireContext(), SplashActivity::class.java))
                requireActivity().finish()
            }
        } catch (e: Exception) {
            setStatusText(getAppContext().getString(R.string.msg_sms_credentials_incomplete))
        }
    }

    override fun onDestroy() {
        countDownTimer?.cancel()
        super.onDestroy()
    }
}
