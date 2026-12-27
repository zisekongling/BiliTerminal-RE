package com.RobinNotBad.BiliClient.activity

import com.RobinNotBad.BiliClient.ui.widget.RoundChoiceListOverlay
import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.RadioButton
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingTargets
import com.RobinNotBad.BiliClient.listener.OnItemClickListener
import com.RobinNotBad.BiliClient.listener.OnItemLongClickListener
import com.RobinNotBad.BiliClient.ui.appearance.StandardTypography
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager

class ListChooseActivity : BaseActivity() {
    override val allowEdgeToEdgeRoundBottom: Boolean get() = true


    private lateinit var displayNames: List<String>
    private var actualValues: List<String>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(R.layout.activity_simple_list)
        val recyclerView = findViewById<RecyclerView>(R.id.recyclerView)
        findViewById<View>(R.id.top).setOnClickListener {
            setResult(RESULT_CANCELED)
            finish()
        }

        val intent = intent
        if (intent.getStringExtra("title") != null) {
            (findViewById<TextView>(R.id.pageName)).text = intent.getStringExtra("title")
        } else {
            (findViewById<TextView>(R.id.pageName)).text = UiText.of("请选择")
        }
        if (intent.getSerializableExtra("items") == null) {
            finish()
        } else {
            @Suppress("UNCHECKED_CAST")
            this.displayNames = intent.getSerializableExtra("items") as List<String>
        }
        
        @Suppress("UNCHECKED_CAST")
        this.actualValues = intent.getSerializableExtra("values") as List<String>?

        val adapter = Adapter(this, intent.getIntExtra("selectedIndex", -1))
        adapter.setNameList(displayNames)

        val originalPosition = intent.getIntExtra("position", -1)
        adapter.setOnItemClickListener { position ->
            val resultIntent = Intent()
            resultIntent.putExtra("item", displayNames[position])
            resultIntent.putExtra("value", if (actualValues != null && position < actualValues!!.size) actualValues!![position] else displayNames[position])
            resultIntent.putExtra("position", originalPosition)
            // 其他业务页仍使用原位置，设置页凭选项标识回写。
            intent.getStringExtra(SettingTargets.CHOICE_ID)?.let {
                resultIntent.putExtra(SettingTargets.CHOICE_ID, it)
            }
            setResult(RESULT_OK, resultIntent)
            finish()
        }

        recyclerView.layoutManager = CustomLinearManager(this)
        recyclerView.adapter = adapter
        RoundChoiceListOverlay.install(this, recyclerView, transparentEdges = true)
    }

    class Adapter(private val context: Context, private val selectedIndex: Int = -1) :
        RecyclerView.Adapter<com.RobinNotBad.BiliClient.adapter.QualityChooseAdapter.Holder>() {

        private var nameList: List<String> = ArrayList()
        private val layout = if (UiStyle.isStrict() && selectedIndex >= 0) R.layout.cell_choose_wear else R.layout.cell_choose

        private var onItemClickListener: OnItemClickListener? = null
        private var onItemLongClickListener: OnItemLongClickListener? = null

        fun setOnItemClickListener(listener: OnItemClickListener?) {
            this.onItemClickListener = listener
        }

        @SuppressLint("NotifyDataSetChanged")
        fun setNameList(newList: List<String>) {
            this.nameList = newList
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): com.RobinNotBad.BiliClient.adapter.QualityChooseAdapter.Holder {
            val view = LayoutInflater.from(context).inflate(layout, parent, false)
            return com.RobinNotBad.BiliClient.adapter.QualityChooseAdapter.Holder(view).also {
                // 普通列表选择项采用设置的主标签角色，不再漏到默认 TextView 14sp。
                StandardTypography.applyRole(it.folder_name, R.attr.reBiliTextSizeCardTitle)
            }
        }

        override fun onBindViewHolder(holder: com.RobinNotBad.BiliClient.adapter.QualityChooseAdapter.Holder, position: Int) {
            holder.folder_name.text = nameList[position]
            (holder.itemView as? RadioButton)?.isChecked = position == selectedIndex

            holder.itemView.setOnClickListener {
                onItemClickListener?.onItemClick(position)
            }

            holder.itemView.setOnLongClickListener { view ->
                if (onItemLongClickListener != null) {
                    onItemLongClickListener!!.onItemLongClick(position)
                    true
                } else false
            }
        }

        override fun getItemCount(): Int {
            return nameList.size
        }
    }
}
