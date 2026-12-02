package com.example.dynamicisland

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat

/** شاشة اختيار التطبيقات اللي ما تظهرش إشعاراتها في الجزيرة */
class AppFilterActivity : AppCompatActivity() {

    private class Item(val pkg: String, val label: String, val icon: Drawable)

    private val prefs by lazy { getSharedPreferences("prefs", Context.MODE_PRIVATE) }
    private val blocked = HashSet<String>()
    private val all = ArrayList<Item>()
    private val shown = ArrayList<Item>()
    private lateinit var adapter: BaseAdapter

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun rounded(color: Int, stroke: Int, r: Int) = GradientDrawable().apply {
        setColor(color); setStroke(dp(1), stroke); cornerRadius = dp(r).toFloat()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        blocked.addAll(prefs.getStringSet("blocked", emptySet()) ?: emptySet())

        val regular = ResourcesCompat.getFont(this, R.font.plex_regular)
        val semi = ResourcesCompat.getFont(this, R.font.plex_semibold)
        val bold = ResourcesCompat.getFont(this, R.font.plex_bold)
        val cText = ContextCompat.getColor(this, R.color.text)
        val cText2 = ContextCompat.getColor(this, R.color.text2)
        val cCard = ContextCompat.getColor(this, R.color.card)
        val cStroke = ContextCompat.getColor(this, R.color.card_stroke)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(ContextCompat.getColor(this@AppFilterActivity, R.color.bg))
            setPadding(dp(18), dp(22), dp(18), 0)
        }
        root.addView(TextView(this).apply {
            text = "التطبيقات المحظورة"; textSize = 24f; typeface = bold; setTextColor(cText)
        })
        root.addView(TextView(this).apply {
            text = "فعّل التطبيق اللي عايز تخفي إشعاراته من الجزيرة"
            textSize = 12.5f; typeface = regular; setTextColor(cText2)
            setPadding(0, dp(4), 0, dp(16))
        })
        val search = EditText(this).apply {
            hint = "ابحث عن تطبيق..."
            setHintTextColor(Color.parseColor("#66FFFFFF"))
            setTextColor(cText); typeface = regular; textSize = 14f
            setSingleLine()
            background = rounded(cCard, cStroke, 16)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        root.addView(search, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        val list = ListView(this).apply {
            divider = null
            dividerHeight = dp(8)
            clipToPadding = false
            setPadding(0, 0, 0, dp(24))
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        root.addView(list, LinearLayout.LayoutParams(-1, -1))
        setContentView(root)

        adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(p: Int) = shown[p]
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(p: Int, cv: View?, parent: ViewGroup): View {
                val row = (cv as? LinearLayout) ?: LinearLayout(this@AppFilterActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = rounded(cCard, cStroke, 18)
                    setPadding(dp(14), dp(10), dp(12), dp(10))
                    addView(ImageView(context), LinearLayout.LayoutParams(dp(42), dp(42)))
                    addView(TextView(context).apply {
                        textSize = 15f; typeface = semi; setTextColor(cText); setSingleLine()
                        setPadding(dp(14), 0, dp(8), 0)
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(SwitchCompat(context).apply {
                        isClickable = false; isFocusable = false
                        thumbTintList = ContextCompat.getColorStateList(context, R.color.thumb_tint)
                        trackTintList = ContextCompat.getColorStateList(context, R.color.track_tint)
                    })
                }
                val it = shown[p]
                (row.getChildAt(0) as ImageView).setImageDrawable(it.icon)
                (row.getChildAt(1) as TextView).text = it.label
                (row.getChildAt(2) as SwitchCompat).isChecked = it.pkg in blocked
                return row
            }
        }
        list.adapter = adapter
        list.setOnItemClickListener { _, _, pos, _ ->
            val pkg = shown[pos].pkg
            if (!blocked.remove(pkg)) blocked.add(pkg)
            prefs.edit().putStringSet("blocked", HashSet(blocked)).apply()
            adapter.notifyDataSetChanged()
        }

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { applyFilter(s?.toString().orEmpty()) }
        })

        Thread {
            val pm = packageManager
            val apps = pm.getInstalledApplications(0)
                .filter { pm.getLaunchIntentForPackage(it.packageName) != null && it.packageName != packageName }
                .map { Item(it.packageName, pm.getApplicationLabel(it).toString(), pm.getApplicationIcon(it)) }
                .sortedBy { it.label.lowercase() }
            runOnUiThread {
                all.addAll(apps)
                applyFilter("")
            }
        }.start()
    }

    private fun applyFilter(q: String) {
        shown.clear()
        shown.addAll(all.filter { it.label.contains(q, ignoreCase = true) })
        adapter.notifyDataSetChanged()
    }
}
