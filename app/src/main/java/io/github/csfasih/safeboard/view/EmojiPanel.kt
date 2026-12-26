package io.github.csfasih.safeboard.view

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.csfasih.safeboard.R
import io.github.csfasih.safeboard.data.EmojiData
import io.github.csfasih.safeboard.data.EmojiEntry
import io.github.csfasih.safeboard.data.Prefs
import io.github.csfasih.safeboard.theme.KeyboardTheme
import io.github.csfasih.safeboard.theme.Themes

/** Emoji and emoticon picker. */
@SuppressLint("ViewConstructor")
class EmojiPanel(context: Context, private val prefs: Prefs, private val theme: KeyboardTheme, private val listener: Listener) : LinearLayout(context) {
    interface Listener {
        fun onEmoji(text: String)
        fun onEmojiSearch()
        fun onEmojiClose()
        fun onEmojiDelete()
    }

    private sealed interface Cell
    private class Header(val title: String) : Cell
    private class Item(val entry: EmojiEntry, val shown: String) : Cell

    private val columns = (resources.displayMetrics.widthPixels / dp(42f)).coerceIn(7, 16)
    private val cells = ArrayList<Cell>()
    private val sections = ArrayList<Pair<String, Int>>()
    private val list = RecyclerView(context)
    private val layout = GridLayoutManager(context, columns)
    private val tabs = LinearLayout(context)
    private val body = FrameLayout(context)
    private val emoticons = RecyclerView(context)
    private var tones: View? = null

    init {
        orientation = VERTICAL
        setBackgroundColor(0)
        val search = context.row {
            background = ripple(theme, rounded(Themes.withAlpha(theme.keyText, 0.08f), dp(19f).toFloat()), dp(19f).toFloat())
            setPadding(dp(12f), 0, dp(12f), 0)
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_search); imageTintList = ColorStateList.valueOf(theme.hint) }, linear(dp(20f), dp(20f)))
            addView(context.text(context.getString(R.string.emoji_search), 14.5f, theme.hint, Gravity.START), linear(0, WRAP, 1f).apply { marginStart = dp(10f) })
            contentDescription = context.getString(R.string.emoji_search)
            setOnClickListener { listener.onEmojiSearch() }
        }
        addView(search, linear(MATCH, dp(38f)).apply { setMargins(dp(8f), dp(5f), dp(8f), dp(3f)) })
        addView(tabs, linear(MATCH, dp(34f)))
        addView(body, linear(MATCH, 0, 1f))
        addView(bottomBar(), linear(MATCH, dp(42f)))

        list.layoutManager = layout
        list.itemAnimator = null
        list.setHasFixedSize(true)
        layout.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int) = if (cells[position] is Header) columns else 1
        }
        body.addView(list, frame(MATCH, MATCH))
        emoticons.layoutManager = GridLayoutManager(context, 3)
        emoticons.adapter = EmoticonAdapter()
        emoticons.visibility = GONE
        body.addView(emoticons, frame(MATCH, MATCH))
        fill()
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(view: RecyclerView, dx: Int, dy: Int) {
                hideTones()
                markTab()
            }
        })
        buildTabs()
    }

    private fun fill() {
        cells.clear()
        sections.clear()
        val recent = prefs.recentEmoji
        val data = EmojiData.load(context)
        if (recent.isNotEmpty()) {
            sections.add("recent" to 0)
            cells.add(Header(context.getString(R.string.emoji_recent)))
            recent.take(columns * 3).forEach { cells.add(Item(EmojiEntry(it, emptyList(), ""), it)) }
        }
        for (c in EmojiData.categories) {
            val entries = data[c] ?: continue
            sections.add(c to cells.size)
            cells.add(Header(context.getString(titleOf(c))))
            entries.forEach { cells.add(Item(it, prefs.emojiVariant(it.text) ?: it.text)) }
        }
    }

    private fun titleOf(c: String) = when (c) {
        "smileys" -> R.string.emoji_smileys
        "people" -> R.string.emoji_people
        "animals" -> R.string.emoji_animals
        "food" -> R.string.emoji_food
        "travel" -> R.string.emoji_travel
        "activities" -> R.string.emoji_activities
        "objects" -> R.string.emoji_objects
        "symbols" -> R.string.emoji_symbols
        "flags" -> R.string.emoji_flags
        else -> R.string.emoji_recent
    }

    private fun iconOf(c: String) = when (c) {
        "smileys" -> R.drawable.ic_sentiment_satisfied_alt
        "people" -> R.drawable.ic_back_hand
        "animals" -> R.drawable.ic_pets
        "food" -> R.drawable.ic_restaurant
        "travel" -> R.drawable.ic_directions_car
        "activities" -> R.drawable.ic_sports_soccer
        "objects" -> R.drawable.ic_emoji_objects
        "symbols" -> R.drawable.ic_emoji_symbols
        "flags" -> R.drawable.ic_flag
        else -> R.drawable.ic_schedule
    }

    private var marked = -1

    private fun buildTabs() {
        tabs.removeAllViews()
        for ((name, position) in sections) {
            tabs.addView(
                context.iconButton(iconOf(name), context.getString(titleOf(name)), theme, theme.hint, padding = 6.5f) {
                    showEmoticons(false)
                    list.stopScroll()
                    layout.scrollToPositionWithOffset(position, 0)
                    post { markTab() }
                },
                linear(0, MATCH, 1f),
            )
        }
        marked = -1
        markTab()
    }

    private fun markTab() {
        val first = layout.findFirstVisibleItemPosition().coerceAtLeast(0)
        val index = sections.indexOfLast { it.second <= first }
        if (index == marked) return
        marked = index
        for (i in 0 until tabs.childCount) (tabs.getChildAt(i) as ImageView).imageTintList = ColorStateList.valueOf(if (i == index) theme.accent else theme.hint)
    }

    private fun showEmoticons(show: Boolean) {
        hideTones()
        emoticons.visibility = if (show) VISIBLE else GONE
        list.visibility = if (show) GONE else VISIBLE
        tabs.visibility = if (show) INVISIBLE else VISIBLE
    }

    private fun bottomBar(): View = context.row {
        setPadding(dp(4f), 0, dp(4f), 0)
        val letters = context.text("ABC", 14f, theme.keyText).apply {
            background = ripple(theme, null, dp(20f).toFloat())
            setOnClickListener { listener.onEmojiClose() }
        }
        addView(letters, linear(dp(64f), MATCH))
        addView(View(context), linear(0, 1, 1f))
        addView(context.iconButton(R.drawable.ic_sentiment_satisfied_alt, context.getString(R.string.key_emoji), theme, theme.keyText, 10f) { showEmoticons(false) }, linear(dp(56f), MATCH))
        addView(context.text(":-)", 15f, theme.keyText).apply {
            background = ripple(theme, null, dp(20f).toFloat())
            contentDescription = context.getString(R.string.emoticons)
            setOnClickListener { showEmoticons(true) }
        }, linear(dp(56f), MATCH))
        addView(View(context), linear(0, 1, 1f))
        addView(repeating(context.iconButton(R.drawable.ic_backspace, context.getString(R.string.key_delete), theme, theme.keyText, 10f) {}), linear(dp(64f), MATCH))
    }

    /** Delete keeps deleting while it is held. */
    @SuppressLint("ClickableViewAccessibility")
    private fun repeating(view: View): View {
        val handler = Handler(Looper.getMainLooper())
        val again = object : Runnable {
            override fun run() { listener.onEmojiDelete(); handler.postDelayed(this, 80) }
        }
        view.setOnClickListener { listener.onEmojiDelete() }
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { v.isPressed = true; listener.onEmojiDelete(); handler.postDelayed(again, 400) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.isPressed = false; handler.removeCallbacks(again) }
            }
            true
        }
        return view
    }

    private fun use(text: String) {
        prefs.recentEmoji = listOf(text) + prefs.recentEmoji.filter { it != text }
        listener.onEmoji(text)
    }

    private val adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = cells.size
        override fun getItemViewType(position: Int) = if (cells[position] is Header) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder {
            val view = if (type == 0) context.text("", 12.5f, theme.hint, Gravity.START or Gravity.CENTER_VERTICAL).apply { setPadding(dp(12f), dp(8f), dp(12f), dp(4f)) }
            else EmojiView(context, theme)
            view.layoutParams = RecyclerView.LayoutParams(MATCH, if (type == 0) WRAP else dp(42f))
            return object : RecyclerView.ViewHolder(view) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val cell = cells[position]) {
                is Header -> (holder.itemView as TextView).text = cell.title
                is Item -> (holder.itemView as EmojiView).apply {
                    set(cell.shown, cell.entry.variants.isNotEmpty())
                    setOnClickListener { use(cell.shown) }
                    setOnLongClickListener {
                        if (cell.entry.variants.isNotEmpty()) showTones(this, cell.entry)
                        cell.entry.variants.isNotEmpty()
                    }
                }
            }
        }
    }

    init {
        list.adapter = adapter
    }

    /** Skin tone choices for [entry]; the pick becomes the new default. */
    private fun showTones(anchor: View, entry: EmojiEntry) {
        hideTones()
        val options = listOf(entry.text) + entry.variants
        val size = dp(42f)
        val box = context.row {
            background = rounded(theme.popup, dp(14f).toFloat())
            elevation = dp(6f).toFloat()
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
            for (o in options) addView(EmojiView(context, theme).apply {
                set(o, false)
                setOnClickListener {
                    prefs.setEmojiVariant(entry.text, o)
                    val at = cells.indexOfFirst { it is Item && it.entry === entry }
                    if (at >= 0) { cells[at] = Item(entry, o); adapter.notifyItemChanged(at) }
                    hideTones()
                    use(o)
                }
            }, linear(size, size))
        }
        val width = options.size * size + dp(8f)
        val x = (anchor.left + anchor.width / 2 - width / 2).coerceIn(dp(4f), maxOf(dp(4f), body.width - width - dp(4f)))
        val y = maxOf(0, anchor.top - size - dp(10f))
        body.addView(box, frame(width, size + dp(8f)).apply { leftMargin = x; topMargin = y })
        tones = box
        box.enter(y = 8f, duration = Motion.QUICK)
    }

    private fun hideTones() {
        tones?.let(body::removeView)
        tones = null
    }

    private inner class EmoticonAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = EmojiData.emoticons.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder {
            val v = context.text("", 15f, theme.keyText).apply { background = ripple(theme, null, dp(8f).toFloat()); maxLines = 1; setPadding(dp(4f), 0, dp(4f), 0) }
            v.layoutParams = RecyclerView.LayoutParams(MATCH, dp(44f))
            return object : RecyclerView.ViewHolder(v) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val t = EmojiData.emoticons[position]
            (holder.itemView as TextView).apply {
                text = t
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, if (t.length > 12) 12f else 15f)
                setOnClickListener { listener.onEmoji(t) }
            }
        }
    }
}

/** A single emoji, drawn directly because a full TextView per cell makes scrolling slow. */
@SuppressLint("ViewConstructor")
internal class EmojiView(context: Context, private val theme: KeyboardTheme) : View(context) {
    private var emoji = ""
    private var more = false
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textAlign = android.graphics.Paint.Align.CENTER; color = theme.keyText }
    private val corner = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = theme.hint }
    private val path = android.graphics.Path()

    init {
        background = ripple(theme, null, dp(8f).toFloat())
    }

    fun set(value: String, hasVariants: Boolean) {
        emoji = value
        more = hasVariants
        contentDescription = value
        invalidate()
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        paint.textSize = minOf(width, height) * 0.66f
        val w = paint.measureText(emoji)
        if (w > width) paint.textSize *= width / w
        canvas.drawText(emoji, width / 2f, height / 2f - (paint.descent() + paint.ascent()) / 2, paint)
        if (more) {
            val s = dp(4f).toFloat()
            val x = width - dp(3f).toFloat()
            val y = height - dp(3f).toFloat()
            path.rewind()
            path.moveTo(x, y - s); path.lineTo(x, y); path.lineTo(x - s, y); path.close()
            canvas.drawPath(path, corner)
        }
    }
}

/** Horizontal results shown above the keys while searching for emoji. */
@SuppressLint("ViewConstructor")
class EmojiSearchBar(context: Context, private val theme: KeyboardTheme, private val onPick: (String) -> Unit, private val onClose: () -> Unit) : LinearLayout(context) {
    private val query = context.text("", 15f, theme.keyText, Gravity.START or Gravity.CENTER_VERTICAL)
    private val results = LinearLayout(context)
    private val empty = context.text("", 14f, theme.hint)

    init {
        orientation = VERTICAL
        val field = context.row {
            background = rounded(Themes.withAlpha(theme.keyText, 0.08f), dp(19f).toFloat())
            addView(context.iconButton(R.drawable.ic_arrow_back, context.getString(R.string.tools_close), theme, theme.keyText, 9f) { onClose() }, linear(dp(38f), dp(38f)))
            addView(query, linear(0, MATCH, 1f))
        }
        val scroll = android.widget.HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(results) }
        addView(FrameLayout(context).apply { addView(scroll, frame(MATCH, MATCH)); addView(empty, frame(MATCH, MATCH)) }, linear(MATCH, dp(46f)))
        addView(field, linear(MATCH, dp(38f)).apply { setMargins(dp(8f), 0, dp(8f), dp(4f)) })
    }

    fun show(text: String, found: List<String>) {
        query.text = if (text.isEmpty()) context.getString(R.string.emoji_search) else "$text|"
        query.setTextColor(if (text.isEmpty()) theme.hint else theme.keyText)
        empty.text = if (text.isNotEmpty() && found.isEmpty()) context.getString(R.string.emoji_none) else ""
        results.removeAllViews()
        for (e in found.take(60)) results.addView(EmojiView(context, theme).apply { set(e, false); setOnClickListener { onPick(e) } }, linear(dp(46f), dp(46f)))
        (results.parent as View).scrollTo(0, 0)
    }
}
