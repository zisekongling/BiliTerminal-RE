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
    @Volatile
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
    private val sendStateLock = Any()
    @Volatile
    private var sendGeneration = 0
    /** 最近一次真正打开人机验证时对应的版本；返回结果必须仍属于这一版才能继续发短信。 */
    private var captchaGeneration = 0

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
            val generation = captchaGeneration
            if (generation != sendGeneration) return@registerForActivityResult
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                geetestChallenge = result.data!!.getStringExtra(CaptchaWebViewActivity.RESULT_CHALLENGE)
                geetestValidate = result.data!!.getStringExtra(CaptchaWebViewActivity.RESULT_VALIDATE)
                geetestSeccode = result.data!!.getStringExtra(CaptchaWebViewActivity.RESULT_SECCODE)
                doSendSms(generation)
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
        synchronized(sendStateLock) { sendGeneration++ }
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

    private fun setStatusText(text: String, generation: Int? = null) {
        if (!isAdded || (generation != null && generation != sendGeneration)) return
        CenterThreadPool.runOnUiThread {
            if (!isAdded || (generation != null && generation != sendGeneration)) return@runOnUiThread
            statusText.visibility = View.VISIBLE
            statusText.text = text
        }
    }

    @SuppressLint("SetTextI18n")
    private fun getCaptchaAndVerify() {
        setStatusText(getAppContext().getString(R.string.msg_login_status_passwordloginfragment_004))
        ticket = null
        val generation = synchronized(sendStateLock) { ++sendGeneration }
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
                    setStatusText(getAppContext().getString(R.string.err_sms_api, msg), generation)
                    return@run
                }
                val data = captchaResp.getJSONObject("data")
                val token = data.getString("token")
                val geetest = data.getJSONObject("geetest")
                val gt = geetest.getString("gt")
                val challenge = geetest.getString("challenge")

                CenterThreadPool.runOnUiThread {
                    // 判活必须在 Runnable 内部：投递到真正执行之间用户可能已经离开登录页
                    if (!isAdded || generation != sendGeneration) return@runOnUiThread
                    // 旧请求的响应不能覆盖新一次请求的验证凭据；三者与版本在同一处发布。
                    captchaToken = token
                    captchaChallenge = challenge
                    captchaGeneration = generation
                    setStatusText("")
                    val intent = Intent(requireContext(), CaptchaWebViewActivity::class.java)
                    intent.putExtra(CaptchaWebViewActivity.EXTRA_GT, gt)
                    intent.putExtra(CaptchaWebViewActivity.EXTRA_CHALLENGE, challenge)
                    captchaLauncher.launch(intent)
                }
            } catch (e: IOException) {
                setStatusText(getAppContext().getString(R.string.msg_network_error_retry), generation)
            } catch (e: JSONException) {
                setStatusText(getAppContext().getString(R.string.msg_login_status_passwordloginfragment_005), generation)
            }
        }
    }

    @SuppressLint("SetTextI18n")
    private fun doSendSms(generation: Int) {
        if (generation != sendGeneration) return
        val validate = geetestValidate
        val rawSeccode = geetestSeccode
        val seccode = LoginApi.normalizeSeccode(validate, rawSeccode)
        val phone = phoneInput.text.toString().trim()
        val webMode = isWebMode
        val token = captchaToken
        val challenge = captchaChallenge
        setStatusText(getAppContext().getString(R.string.msg_login_status_smsloginfragment_004), generation)

        CenterThreadPool.run {
            try {
                if (generation != sendGeneration) return@run
                // 默认优先 APP 端（可拿 access_token），用户手动切到 WEB 端时直走 Web 接口。
                val sessionId = LoginApi.newLoginSessionId()
                val result: JSONObject
                val code: Int
                val usedAppApi: Boolean
                if (webMode) {
                    result = LoginApi.smsSend(phone, token, challenge, validate, seccode)
                    code = result.optInt("code", -1)
                    usedAppApi = false
                } else {
                    val buvid = LoginApi.genBuvid()
                    var appResult = LoginApi.smsSendApp(
                        phone, sessionId, token, challenge, validate, seccode, buvid
                    )
                    var appCode = appResult.optInt("code", -1)
                    var viaApp = true

                    // 只在这条通道「短信根本没发出去」时才回退 web 端：否则会重复发送、还会撞 60 秒 CD
                    if (LoginApi.smsShouldFallbackToWeb(appCode)) {
                        // 等待 APP 回包期间用户可能已切通道或重新请求；旧请求到此为止，不再补发另一条通道。
                        if (generation != sendGeneration) return@run
                        Logu.w("SMSLogin", "APP 端发送短信失败（code=$appCode），回退 web 端重试")
                        appResult = LoginApi.smsSend(phone, token, challenge, validate, seccode)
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
                        startCountDown(generation)
                    }
                } else if (code == -105) {
                    setStatusText(getAppContext().getString(R.string.msg_login_status_passwordloginfragment_011), generation)
                } else {
                    val message = result.optString("message", getAppContext().getString(R.string.text_sms_send_failed_default))
                    setStatusText(getAppContext().getString(R.string.err_sms_send_failed, message), generation)
                }
            } catch (e: IOException) {
                setStatusText(getAppContext().getString(R.string.msg_network_error_retry), generation)
            } catch (e: JSONException) {
                setStatusText(getAppContext().getString(R.string.msg_login_status_smsloginfragment_006), generation)
            }
        }
    }

    private fun startCountDown(generation: Int) {
        countDownTimer?.cancel()
        countDownTimer = object : CountDownTimer(60000, 1000) {
            override fun onTick(millisUntilFinished: Long) {
                if (isAdded && generation == sendGeneration) {
                    CenterThreadPool.runOnUiThread {
                        if (!isAdded || generation != sendGeneration) return@runOnUiThread
                        sendSmsText.text = getAppContext().getString(R.string.text_sms_resend, millisUntilFinished / 1000)
                        sendSmsText.isEnabled = false
                    }
                }
            }

            override fun onFinish() {
                if (isAdded && generation == sendGeneration) {
                    CenterThreadPool.runOnUiThread {
                        if (!isAdded || generation != sendGeneration) return@runOnUiThread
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
        val smsGeneration = sendGeneration
        setStatusText(getAppContext().getString(R.string.msg_login_status_passwordloginfragment_008))
        CenterThreadPool.run {
            try {
                if (smsGeneration != sendGeneration) return@run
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
                    // 切通道后旧请求即作废：连本地登录落库也不能发生，不能只丢弃界面跳转。
                    if (smsGeneration != sendGeneration) return@run
                    val cookies = SmsLoginCookies.collect(
                        result.optJSONObject("data"), response.request().url().host(), response.headers("Set-Cookie"),
                        SharedPreferencesUtil.getString(SharedPreferencesUtil.cookies, "")
                    )
                    if (cookies == null) {
                        setStatusText(getAppContext().getString(R.string.msg_sms_credentials_incomplete), smsGeneration)
                        return@run
                    }
                    handleLoginSuccess(result, cookies, generation, smsGeneration)
                } else if (respCode == 1006) {
                    setStatusText(getAppContext().getString(R.string.msg_login_status_smsloginfragment_007), smsGeneration)
                } else if (respCode == 1007) {
                    setStatusText(getAppContext().getString(R.string.msg_login_status_smsloginfragment_008), smsGeneration)
                } else {
                    val message = result.optString("message", getAppContext().getString(R.string.text_sms_login_failed_default))
                    setStatusText(getAppContext().getString(R.string.err_sms_login_failed, message), smsGeneration)
                }
            } catch (e: IOException) {
                setStatusText(getAppContext().getString(R.string.msg_network_error_retry), smsGeneration)
            } catch (e: JSONException) {
                setStatusText(getAppContext().getString(R.string.msg_login_status_smsloginfragment_006), smsGeneration)
            }
        }
    }

    private fun handleLoginSuccess(loginJson: JSONObject, cookies: String, generation: Long, smsGeneration: Int) {
        // doSmsLogin 已在工作线程，直接使用这一次回包，避免再次排队时被其他请求抢先。
        try {
            if (smsGeneration != sendGeneration) return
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
                setStatusText(getAppContext().getString(R.string.msg_login_status_passwordloginfragment_013), smsGeneration)
                return
            }

            // 统一入口：整套凭证一次性替换（缺失字段显式写空 + 升账号代际）。
            // 与切通道共用一把锁：要么旧回包先落库（随后用户切通道也不影响已成功的登录），
            // 要么切通道先生效、这里看到版本变化后直接放弃，不能查完版本又被抢写。
            val applyResult = synchronized(sendStateLock) {
                when {
                    smsGeneration != sendGeneration -> null
                    generation != NetWorkUtil.getAccountGeneration() -> null
                    AccountManager.applyCredentials(mid, "", cookies, refreshToken, accessKey, "") -> true
                    else -> false
                }
            }
            if (applyResult == null) return
            if (!applyResult) {
                setStatusText(getAppContext().getString(R.string.msg_sms_credentials_incomplete), smsGeneration)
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
            setStatusText(getAppContext().getString(R.string.msg_sms_credentials_incomplete), smsGeneration)
        }
    }

    override fun onDestroy() {
        countDownTimer?.cancel()
        super.onDestroy()
    }
}
