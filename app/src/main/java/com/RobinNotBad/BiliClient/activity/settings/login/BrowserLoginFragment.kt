package com.RobinNotBad.BiliClient.activity.settings.login

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseFragment
import com.google.android.material.card.MaterialCardView

/**
 * 登录页第 4 页：引导打开内置浏览器完成官方网页授权登录。
 */
class BrowserLoginFragment : BaseFragment() {

    private var from_setup: Boolean = false

    companion object {
        fun newInstance(from_setup: Boolean): BrowserLoginFragment {
            val args = Bundle()
            args.putBoolean("from_setup", from_setup)
            val fragment = BrowserLoginFragment()
            fragment.arguments = args
            return fragment
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bundle = arguments
        if (bundle != null) {
            from_setup = bundle.getBoolean("from_setup", false)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_browser_login, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val openBrowser = view.findViewById<MaterialCardView>(R.id.openBrowser)
        openBrowser.setOnClickListener {
            val intent = Intent(requireContext(), BrowserLoginActivity::class.java)
            intent.putExtra("from_setup", from_setup)
            startActivity(intent)
        }
    }
}
