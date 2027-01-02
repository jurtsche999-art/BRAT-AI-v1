package com.bratai.assistant.ui

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.TouchDelegate
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.bratai.assistant.ChatFeed
import com.bratai.assistant.R

// Главный экран после редизайна (этап 3, 26.12.26):
// прозрачный верх (рабочий стол), градиентный оверлей с растворением 33%→50%,
// строки диалога без пузырей, строка «Не то» + шестерёнка, круглая кнопка 72 dp
// с ободком по контуру. Всё — Canvas + ValueAnimator, без библиотек.
class MainScreen(
    private val activity: Activity,
    private val callbacks: Callbacks
) {

    // Журнал: сколько символов реально нарисовано и можно ли листать пузырь
    // (задание 02.01.27). Вызывается из View один раз на новую реплику.
    var onBubbleMeasured: (chars: Int, dpHeight: Int, scrollable: Boolean, fits: Boolean) -> Unit =
        { _, _, _, _ -> }

    // Журнал прокрутки: offset текущий и максимум.
    var onScrollChanged: (offset: Int, max: Int) -> Unit = { _, _ -> }

    interface Callbacks {
        fun onMicTap()
        fun onSettings()
        fun onNotThis()
    }

    // Геометрия, dp.
    private object Metrics {
        const val BUTTON_DP = 72f
        const val BUTTON_HIT_DP = 96f
        const val BOTTOM_MARGIN_DP = 28f
        const val BAR_TO_BUTTON_GAP_DP = 16f
        const val GEAR_DP = 34f
        const val GEAR_HIT_DP = 56f
        const val SIDE_PADDING_DP = 14f
        const val LINES_TO_DIVIDER_DP = 8f
        const val DIVIDER_DP = 1f
        const val DIVIDER_GAP_DP = 10f
        const val BAR_BOTTOM_PADDING_DP = 4f
        const val RING_STROKE_DP = 3f
        const val GLOW_RADIUS_DP = 100f
        const val GLOW_CORE_DP = 36f
        // Лимита строк больше нет: видно всё, что влезает по высоте экрана.
        // Окно ленты — 10 реплик, и прокрутка свайпом идёт по 10 за раз:
        // одно «листание» = предыдущие/следующие десять сообщений.
        const val SHOW_LINES = 10

        // Линия-разделитель: светлый холодный серый палитры C.
        const val DIVIDER_COLOR = 0xFFD6DEE6.toInt()
    }

    private val density = activity.resources.displayMetrics.density

    private fun dp(value: Float): Int = (value * density).toInt()

    private val veil = VeilView(activity)
    private val micButton = MicButton(activity)

    // Свечение рисует отдельный полноэкранный слой: если рисовать внутри
    // MicButton (72×72 dp), круг 100 dp режется по границам View — выходит квадрат.
    private val glowView = GlowView(activity)
    private val notThisButton: TextView
    private val gear: ImageView
    private val barRow: LinearLayout
    private val rootPanel: FrameLayout
    private lateinit var divider: View
    private val loadingLabel: TextView

    private var bottomInset = 0

    val root: View

    init {

        configureWindow()

        rootPanel = FrameLayout(activity)

        rootPanel.addView(
            veil,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        rootPanel.addView(
            glowView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Строка управления: «Не то» слева, шестерёнка справа.
        barRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // Линия-разделитель ленты и строки управления — 1 dp #D6DEE6.
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(
                dp(Metrics.SIDE_PADDING_DP),
                0,
                dp(Metrics.SIDE_PADDING_DP),
                dp(Metrics.BAR_BOTTOM_PADDING_DP)
            )
        }

        notThisButton = TextView(activity).apply {
            text = "Не то"
            textSize = 12f
            setTextColor(OverlayPalette.TEXT_SECONDARY)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isClickable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(100f).toFloat()
                setStroke(dp(1f), 0x5958636F)
                setColor(0x0DFFFFFF)
            }
            setPadding(dp(14f), dp(7f), dp(14f), dp(7f))
            setOnClickListener { callbacks.onNotThis() }
        }

        barRow.addView(
            notThisButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        barRow.addView(
            View(activity),
            LinearLayout.LayoutParams(0, 1, 1f)
        )

        gear = ImageView(activity).apply {
            setImageResource(R.drawable.ic_settings)
            setColorFilter(OverlayPalette.TEXT_SECONDARY)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            isClickable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(11f).toFloat()
                setColor(0x148899AA)
                setStroke(dp(1f), 0x3358636F)
            }
            setOnClickListener { callbacks.onSettings() }
        }

        barRow.addView(
            gear,
            LinearLayout.LayoutParams(dp(Metrics.GEAR_DP), dp(Metrics.GEAR_DP))
        )

        // Подпись «Загружаю модель…» — над кнопкой, только в MODEL_LOADING.
        loadingLabel = TextView(activity).apply {
            text = "Загружаю модель…"
            textSize = 12f
            setTextColor(OverlayPalette.TEXT_SECONDARY)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            visibility = View.GONE
        }

        rootPanel.addView(
            loadingLabel,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            )
        )

        divider = View(activity).apply {
            setBackgroundColor(Metrics.DIVIDER_COLOR)
        }

        rootPanel.addView(
            divider,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                dp(Metrics.DIVIDER_DP),
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            )
        )

        rootPanel.addView(
            barRow,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            )
        )

        // Кнопка микрофона с ободком.
        micButton.onTap = { callbacks.onMicTap() }

        rootPanel.addView(
            micButton,
            FrameLayout.LayoutParams(dp(Metrics.BUTTON_DP), dp(Metrics.BUTTON_DP), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        )

        root = rootPanel

        applyBottomMargins()

        // Расширяем зоны касания после первой раскладки: TouchDelegate берёт
        // Rect в координатах родителя, сам размер кнопки не меняется.
        rootPanel.post {
            expandHitAreas()
            applyBottomMargins()
            glowView.refreshCenter()
        }

        // Инсет нав-бара: кнопка стоит 28 dp от низа + высота жестовой полосы.
        rootPanel.setOnApplyWindowInsetsListener { _, insets ->
            bottomInset = insets.systemWindowInsetBottom
            applyBottomMargins()
            insets
        }
    }

    private fun configureWindow() {

        val window = activity.window

        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.navigationBarDividerColor = Color.TRANSPARENT
        }

        // Окно рисуется под системными барами: градиент доходит до физического
        // низа. Иконки обоих баров — тёмные (под светлый фон).
        window.decorView.systemUiVisibility =
            window.decorView.systemUiVisibility or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    }

    private fun applyBottomMargins() {

        val buttonBottom = dp(Metrics.BOTTOM_MARGIN_DP) + bottomInset

        (micButton.layoutParams as FrameLayout.LayoutParams).bottomMargin = buttonBottom

        (barRow.layoutParams as FrameLayout.LayoutParams).bottomMargin =
            buttonBottom + dp(Metrics.BUTTON_DP) + dp(Metrics.BAR_TO_BUTTON_GAP_DP)

        // Линия — НАД строкой управления (над шестерёнкой), зазор 10 dp.
        // Позиция считается после раскладки бара: до неё barRow.top ещё нет.
        val barTop = barRow.top.takeIf { it > 0 }

        val dividerBottom = if (barTop != null && rootPanel.height > 0) {
            rootPanel.height - barTop + dp(Metrics.DIVIDER_GAP_DP)
        } else {
            dp(Metrics.BOTTOM_MARGIN_DP) + bottomInset +
                dp(Metrics.BUTTON_DP) + dp(Metrics.BAR_TO_BUTTON_GAP_DP) +
                dp(Metrics.GEAR_DP) + dp(Metrics.BAR_BOTTOM_PADDING_DP) +
                dp(Metrics.DIVIDER_GAP_DP)
        }

        (divider.layoutParams as FrameLayout.LayoutParams).bottomMargin = dividerBottom

        // Подпись — над кнопкой, в зазоре до строки управления.
        (loadingLabel.layoutParams as FrameLayout.LayoutParams).bottomMargin =
            buttonBottom + dp(Metrics.BUTTON_DP) + dp(8f)
    }

    private fun expandHitAreas() {

        val buttonRect = Rect().also { micButton.getHitRect(it) }
        val grow = (dp(Metrics.BUTTON_HIT_DP) - dp(Metrics.BUTTON_DP)) / 2
        buttonRect.left -= grow
        buttonRect.right += grow
        buttonRect.top -= grow
        buttonRect.bottom += grow
        rootPanel.touchDelegate = TouchDelegate(buttonRect, micButton)

        // Шестерёнке — зона 56 dp через локальный делегат её родительской строки.
        val gearRect = Rect().also { gear.getHitRect(it) }
        val gearGrow = (dp(Metrics.GEAR_HIT_DP) - dp(Metrics.GEAR_DP)) / 2
        gearRect.left -= gearGrow
        gearRect.right += gearGrow
        gearRect.top -= gearGrow
        gearRect.bottom += gearGrow

        if (barRow.parent is View) {
            // Локальный TouchDelegate на саму строку: родитель кнопки — barRow.
            barRow.touchDelegate = TouchDelegate(gearRect, gear)
        }
    }

    // --- API для MainActivity ---

    fun setOrb(state: OrbState) {
        micButton.setState(state)
    }

    fun setLines(lines: List<ChatFeed.Line>) {
        veil.setLines(lines)
    }

    // Живой текст распознавания — новейшая строка ленты («ты: …»).
    fun setLivePartial(text: String?) {
        veil.setLivePartial(text)
    }

    // Прогресс загрузки модели (0..1) и подпись над кнопкой.
    fun setModelLoading(loading: Boolean, progress: Float = 0f) {

        val percent = (progress.coerceIn(0f, 1f) * 100).toInt()

        loadingLabel.text =
            if (percent > 0) "Загружаю модель… $percent%" else "Загружаю модель…"

        loadingLabel.visibility = if (loading && progress < 1f) View.VISIBLE else View.GONE

        micButton.setLoadProgress(progress)
    }

    fun setNotThisVisible(visible: Boolean) {
        notThisButton.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun onResumeAnimations() {
        micButton.resumeAnimations()
    }

    fun onPauseAnimations() {
        micButton.pauseAnimations()
    }

    // --- Оверлей: градиент + строки диалога ---

    private inner class VeilView(context: android.content.Context) : View(context) {

        private val lines = ArrayList<ChatFeed.Line>()
        private var livePartial: String? = null

        // Прокрутка ленты вверх: на сколько реплик отступили от свежих.
        // 0 — у кнопки самые новые; растёт при листании вверх.
        @Volatile private var bubbleScrollable = false

        private var scrollOffset = 0

        // Прокрутка ВНУТРИ длинного пузыря: задание 02.01.27 — не обрезать текст,
        // а дать листать. Значение — в строках от начала пузыря.
        private var bubbleScroll = 0

        // Раз в кадр — одно сообщение в журнал о размере пузыря, чтобы видеть,
        // что именно нарисовано (задание 02.01.27).
        private var logged = false

        private var maxScrollOffset = 0

        // Жест: прокрутка вверх/вниз на одну реплику за порог касания.
        private var touchStartY = 0f
        private var scrollAccum = 0f

        // Появление новой строки: сдвиг снизу вверх, 200 мс.
        private var slide = 0f
        private var slideAnimator: android.animation.ValueAnimator? = null

        // ShadowLayer работает только на программном слое — включаем один раз,
        // иначе тень под пузырём не рисуется на GPU-слое.
        init {
            setLayerType(LAYER_TYPE_SOFTWARE, null)
        }

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG)

        private val textPaint = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = OverlayPalette.TEXT
            textSize = 13.5f * resources.displayMetrics.scaledDensity
            // Мягкий подслой под глифом: текст читается на светлой панели обоев.
            setShadowLayer(1f, 0f, 1f, 0x33000000)
        }

        private val prefixPaint = Paint(textPaint).apply {
            color = OverlayPalette.TEXT_SECONDARY
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = 12f * resources.displayMetrics.scaledDensity
        }

        private val lineSpacing = dp(4f)

        init {
            setWillNotDraw(false)
        }

        fun setLines(value: List<ChatFeed.Line>) {

            val grew = value.size > lines.size

            bubbleScroll = 0
            logged = false
            // Позиция истории сохраняется, если человек её листал (задание 02.01.27):
            // новая реплика не должна отбрасывать его в самый низ.
            val wasAtBottom = scrollOffset == 0

            lines.clear()
            lines.addAll(value)

            // Листать можно до начала истории; шаг прокрутки кратен окну.
            maxScrollOffset = (lines.size - Metrics.SHOW_LINES).coerceAtLeast(0)

            // Новая реплика: если читали свежие — едем за ними, если листали
            // историю — остаёмся на месте (не выдёргиваем пользователя).
            if (wasAtBottom) scrollOffset = 0
            scrollOffset = scrollOffset.coerceIn(0, maxScrollOffset)

            onScrollChanged(scrollOffset, maxScrollOffset)

            if (grew && wasAtBottom) startSlide()

            invalidate()
        }

        // Окно для отрисовки: последние SHOW_LINES реплик со смещением прокрутки.
        private fun visibleLines(): List<ChatFeed.Line> {

            val end = (lines.size - scrollOffset).coerceIn(0, lines.size)
            val start = (end - Metrics.SHOW_LINES).coerceAtLeast(0)

            return lines.subList(start, end)
        }

        fun setLivePartial(value: String?) {
            livePartial = value?.trim()?.takeIf { it.isNotEmpty() }
            invalidate()
        }

        private fun startSlide() {

            slideAnimator?.cancel()

            val lineH = textPaint.fontMetrics.descent - textPaint.fontMetrics.ascent

            slide = lineH

            slideAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 200
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener { animator ->
                    slide = lineH * (1f - animator.animatedValue as Float)
                    invalidate()
                }
                start()
            }
        }

        override fun onTouchEvent(event: android.view.MotionEvent): Boolean {

            when (event.actionMasked) {

                android.view.MotionEvent.ACTION_DOWN -> {
                    touchStartY = event.y
                    scrollAccum = 0f
                    return true
                }

                android.view.MotionEvent.ACTION_MOVE -> {
                    val delta = event.y - touchStartY

                    // Порог — четверть строки: обычные касания не листают.
                    val step = dp(20f)
                    scrollAccum += delta
                    touchStartY = event.y

                    // Один свайп = 10 сообщений; дальше в историю — ещё 10.
                    val page = Metrics.SHOW_LINES

                    // Сначала листаем длинный пузырь, только потом — историю.
                    if (bubbleScrollable) {

                        if (scrollAccum >= step) {
                            bubbleScroll = (bubbleScroll - 2).coerceAtLeast(0)
                            invalidate()
                            scrollAccum = 0f
                            return true
                        } else if (scrollAccum <= -step) {
                            bubbleScroll += 2
                            invalidate()
                            scrollAccum = 0f
                            return true
                        }
                        return true
                    }

                    if (scrollAccum >= step) {
                        val next = (scrollOffset + page).coerceAtMost(maxScrollOffset)
                        if (next != scrollOffset) {
                            scrollOffset = next
                            onScrollChanged(scrollOffset, maxScrollOffset)
                            invalidate()
                        }
                        scrollAccum = 0f
                    } else if (scrollAccum <= -step) {
                        val next = (scrollOffset - page).coerceAtLeast(0)
                        if (next != scrollOffset) {
                            scrollOffset = next
                            onScrollChanged(scrollOffset, maxScrollOffset)
                            invalidate()
                        }
                        scrollAccum = 0f
                    }
                    return true
                }

                android.view.MotionEvent.ACTION_UP,
                android.view.MotionEvent.ACTION_CANCEL -> return true
            }

            return super.onTouchEvent(event)
        }

        override fun onDetachedFromWindow() {
            slideAnimator?.cancel()
            slideAnimator = null
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {

            val w = width.toFloat()
            val h = height.toFloat()

            if (w <= 0f || h <= 0f) return

            // Градиент: альфа 0 на 50% высоты → 1 на 33% от низа, ниже — плотно.
            val fadeTop = h * OverlayAlpha.FADE_END
            val solidTop = h * (1f - OverlayAlpha.FADE_START)

            bgPaint.shader = LinearGradient(
                0f, fadeTop, 0f, solidTop,
                intArrayOf(
                    (OverlayPalette.BG and 0x00FFFFFF),
                    OverlayPalette.BG
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )

            // Выше 50% не рисуем вообще — там рабочий стол.
            canvas.drawRect(0f, fadeTop, w, h, bgPaint)

            drawLines(canvas, w, h)
        }

        private fun drawLines(canvas: Canvas, w: Float, h: Float) {

            // Якорь — верх строки управления (кнопка «Не то» + шестерёнка).
            val anchorTop = if (divider.height > 0 && divider.top > 0) divider.top
                else if (barRow.height > 0) barRow.top else 0

            if (anchorTop <= 0) return

            val bottom = anchorTop - dp(Metrics.LINES_TO_DIVIDER_DP).toFloat()

            // Показываем всё, что помещается по высоте, а не «10 строк»:
            // пузыри растут вверх до самого градиента.
            val shown = ArrayList<ChatFeed.Line>(lines.size + 1)
            shown.addAll(visibleLines())

            livePartial?.let { shown.add(ChatFeed.Line(fromUser = true, text = it)) }

            if (shown.isEmpty()) return

            val fontMetrics = textPaint.fontMetrics
            val lineH = fontMetrics.descent - fontMetrics.ascent

            val outerPadding = dp(Metrics.SIDE_PADDING_DP).toFloat()
            val bubblePadH = dp(10f).toFloat()
            val bubblePadV = dp(6f).toFloat()
            val gap = dp(4f).toFloat()
            val radius = dp(16f).toFloat()

            // Пузырь не шире 82% экрана, ответ брата чуть шире вопроса.
            val maxUserWidth = (w - outerPadding * 2) * 0.82f
            val maxBotWidth = (w - outerPadding * 2) * 0.88f

            canvas.save()
            canvas.clipRect(0f, 0f, w, bottom)

            var y = bottom - slide

            // Новейшая реплика — снизу; старые вверх, пока влезают.
            for (index in shown.indices.reversed()) {

                val line = shown[index]
                val fromUser = line.fromUser

                val limit = if (fromUser) maxUserWidth else maxBotWidth

                // Перенос по ширине пузыря минус внутренние отступы.
                val rows = ChatLineWrapper.wrap(line.text, limit - bubblePadH * 2) {
                    textPaint.measureText(it)
                }

                // Ширина пузыря = самая длинная строка + отступы.
                val textWidth = rows.maxOfOrNull { textPaint.measureText(it) } ?: 0f
                val bubbleWidth = (textWidth + bubblePadH * 2).coerceAtMost(limit)

                // Текст не обрезаем: пузырь растёт по содержимому. Высота ограничена
                // только экраном над разделителем — тогда текст листается внутри
                // пузыря свайпом (задание 02.01.27).
                val maxBubbleHeight = (bottom - dp(12f)).coerceAtLeast(lineH * 4)

                val fullHeight = rows.size * lineH + bubblePadV * 2
                val bubbleHeight = fullHeight.coerceAtMost(maxBubbleHeight)
                val rowsVisible = ((bubbleHeight - bubblePadV * 2) / lineH).toInt().coerceAtLeast(1)
                val scrollable = rows.size > rowsVisible
                if (index == shown.indices.last) bubbleScrollable = scrollable

                if (scrollable) {
                    bubbleScroll = bubbleScroll.coerceIn(0, rows.size - rowsVisible)
                }

                val top = y - bubbleHeight

                // Ушёл за верх экрана — дальше не рисуем: остальное достаётся прокруткой.
                if (top < -bubbleHeight) break

                // Подложка плотная ВСЕГДА: градиент к ней не применяем (задание 02.01.27).
                // Раньше alpha = градиент × 0.98, и на 40 % высоты пузырь был 41 % —
                // сквозь него были видны часы и иконки.
                val alpha = 1f

                // Пузырь: «ты» справа и темнее, «брат» слева и светлее.
                val left = if (fromUser) w - outerPadding - bubbleWidth else outerPadding
                val right = left + bubbleWidth

                bubblePaint.color = if (fromUser) BubblePalette.USER else BubblePalette.ASSISTANT
                bubblePaint.alpha = (alpha * OverlayAlpha.BUBBLE_ALPHA * 255).toInt()

                val rect = android.graphics.RectF(left, top, right, top + bubbleHeight)

                // Тень: отделяет пузырь от иконок и ярких обоев (задание 02.01.27).
                bubblePaint.setShadowLayer(
                    dp(OverlayAlpha.BUBBLE_SHADOW_DP).toFloat(), 0f,
                    dp(1f).toFloat(), 0x40000000
                )
                canvas.drawRoundRect(rect, radius, radius, bubblePaint)
                bubblePaint.clearShadowLayer()

                // Текст: затухание только у самой верхней кромки экрана (от 70 %),
                // чтобы наверху он не наезжал на иконки, но читался.
                val textAlpha = OverlayAlpha.textAlpha(1f - (top / h))
                textPaint.alpha = (textAlpha * 255).toInt()

                var baseline = top + bubblePadV - fontMetrics.ascent

                val first = if (scrollable) bubbleScroll else 0
                val last = (first + rowsVisible).coerceAtMost(rows.size)

                for (indexRow in first until last) {
                    canvas.drawText(rows[indexRow], left + bubblePadH, baseline, textPaint)
                    baseline += lineH
                }

                // Индикатор прокрутки: видно, что текст продолжается.
                if (scrollable) {
                    val barHeight = bubbleHeight * rowsVisible / rows.size
                    val barY = top + bubblePadV + (bubbleHeight - bubblePadV * 2 - barHeight) *
                        (if (rows.size > rowsVisible) bubbleScroll.toFloat() / (rows.size - rowsVisible) else 0f)

                    bubblePaint.color = 0xFF7A8794.toInt()
                    bubblePaint.alpha = (alpha * 160).toInt()
                    bubblePaint.clearShadowLayer()
                    canvas.drawRoundRect(
                        android.graphics.RectF(right - dp(3f), barY, right - dp(1f), barY + barHeight),
                        dp(2f).toFloat(), dp(2f).toFloat(), bubblePaint
                    )
                }

                // Задание 02.01.27: в журнал — сколько символов и можно ли листать.
                if (!logged) {
                    logged = true
                    val dpHeight = (bubbleHeight / resources.displayMetrics.density).toInt()
                    this@MainScreen.onBubbleMeasured(
                        line.text.length, dpHeight, scrollable, fullHeight <= maxBubbleHeight
                    )
                }

                // Светлая полоска-подсветка у пузырей «брат» — мягкость.
                y = top - gap
            }

            canvas.restore()

            textPaint.alpha = 255
        }

        // Разбиение реплики на строки по ширине: первая — после префикса,
        // остальные — полной ширины. Ничего не обрезаем.
        private var anchorProvider: () -> Int = { 0 }
    }

    // --- Свечение «слушаю»: отдельный полноэкранный слой под кнопкой ---

    private inner class GlowView(context: android.content.Context) : View(context) {

        private var active = false

        private var centerX = 0f
        private var centerY = 0f

        init {
            setWillNotDraw(false)
        }

        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        fun setActive(value: Boolean) {

            if (active == value) return

            active = value
            invalidate()
        }

        // Центр пятна — ровно центр кнопки, в координатах корневого слоя.
        // Берём из тех же границ View, что и сама кнопка: отдельного расчёта нет.
        fun refreshCenter() {

            if (micButton.width == 0) return

            centerX = micButton.x + micButton.width / 2f
            centerY = micButton.y + micButton.height / 2f

            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            post { refreshCenter() }
        }

        override fun onDraw(canvas: Canvas) {

            if (!active || centerX <= 0f || centerY <= 0f) return

            val ringRadius = dp(Metrics.GLOW_CORE_DP).toFloat()

            val glowRadius = dp(Metrics.GLOW_RADIUS_DP).toFloat()

            val base = RingPalette.LISTENING_GLOW

            // Ядро = радиус кнопки (36 dp): яркое вплотную под ней.
            glowPaint.shader = RadialGradient(
                centerX,
                centerY,
                ringRadius,
                intArrayOf(
                    (base and 0x00FFFFFF) or (0xB3 shl 24),   // 70%
                    (base and 0x00FFFFFF) or (0x66 shl 24),   // 40%
                    base and 0x00FFFFFF
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )

            canvas.drawCircle(centerX, centerY, ringRadius, glowPaint)

            // Ореол 100 dp от того же центра — свет расходится из-под кнопки.
            glowPaint.shader = RadialGradient(
                centerX,
                centerY,
                glowRadius,
                intArrayOf(
                    (base and 0x00FFFFFF) or (0x4D shl 24),   // 30%
                    base and 0x00FFFFFF
                ),
                floatArrayOf(0.36f, 1f),
                Shader.TileMode.CLAMP
            )

            canvas.drawCircle(centerX, centerY, glowRadius, glowPaint)
        }
    }

    // --- Кнопка: круг + ободок по контуру ---

    private inner class MicButton(context: android.content.Context) : View(context) {

        var onTap: (() -> Unit)? = null

        private var state = OrbState.IDLE

        private var pulse = 0f

        // Прогресс загрузки модели 0..1 (для режима MODEL_LOADING).
        private var loadProgress = 0f

        private var pulseAnimator: android.animation.ValueAnimator? = null

        private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG)

        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }

        private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        private val icon: android.graphics.drawable.Drawable?

        init {
            setWillNotDraw(false)
            isClickable = true

            @Suppress("DEPRECATION")
            icon = resources.getDrawable(R.drawable.ic_mic, null)?.mutate()

            icon?.setColorFilter(
                RingPalette.LISTENING,
                android.graphics.PorterDuff.Mode.SRC_IN
            )

            setOnClickListener { onTap?.invoke() }
        }

        fun setLoadProgress(value: Float) {
            loadProgress = value.coerceIn(0f, 1f)
            invalidate()
        }

        fun setState(value: OrbState) {

            state = value

            // По заданию «слушаю» — статичное пятно, без пульсации.
            stopPulse()

            // Пятно живёт на отдельном слое, не в границах кнопки.
            glowView.setActive(value == OrbState.LISTENING)

            invalidate()
        }

        private fun startPulse() {

            if (pulseAnimator != null) return

            // Период 1.1 с: 550 мс туда, 550 мс обратно.
            pulseAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 550
                repeatMode = android.animation.ValueAnimator.REVERSE
                repeatCount = android.animation.ValueAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener { animator ->
                    pulse = animator.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        private fun stopPulse() {
            pulseAnimator?.cancel()
            pulseAnimator = null
            pulse = 0f
        }


        // Голубое пятно под кнопкой: RadialGradient #7FB8DA 0.35 → 0, радиус 100 dp,
        // центр у нижней кромки — свет «выходит из-под кнопки», а не ореол вокруг.
        // Пунктирное кольцо «модель выгружена».
        private fun drawDashedRing(canvas: Canvas, cx: Float, cy: Float, radius: Float) {

            ringPaint.pathEffect = android.graphics.DashPathEffect(
                floatArrayOf(dp(5f).toFloat(), dp(4f).toFloat()), 0f
            )

            canvas.drawCircle(cx, cy, radius, ringPaint)

            ringPaint.pathEffect = null
        }

        fun resumeAnimations() {
            if (state == OrbState.LISTENING) startPulse()
        }

        fun pauseAnimations() {
            stopPulse()
        }

        override fun onDetachedFromWindow() {
            // hwui: аниматор не переживает detach — гасим, иначе invalidate
            // в уничтоженное окно (та же дисциплина, что была у сферы).
            stopPulse()
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {

            val w = width.toFloat()
            val h = height.toFloat()

            if (w <= 0f || h <= 0f) return

            val cx = w / 2f
            val cy = h / 2f

            val ringRadius = w / 2f - dp(2.5f)
            val circleRadius = ringRadius - dp(Metrics.RING_STROKE_DP) - dp(2f)

            // 2. Кольцо: в «слушаю» его нет; в остальных — по режиму.
            if (RingPalette.ringVisible(state)) {

                ringPaint.strokeWidth = dp(Metrics.RING_STROKE_DP).toFloat()
                ringPaint.color = RingPalette.color(state)
                ringPaint.alpha = 255

                if (RingPalette.dashed(state)) {
                    drawDashedRing(canvas, cx, cy, ringRadius)
                } else if (state == OrbState.MODEL_LOADING) {
                    ringPaint.alpha = 70
                    canvas.drawCircle(cx, cy, ringRadius, ringPaint)

                    ringPaint.alpha = 255
                    val sweep = (360f * loadProgress).coerceIn(0f, 360f)
                    canvas.drawArc(
                        cx - ringRadius, cy - ringRadius,
                        cx + ringRadius, cy + ringRadius,
                        -90f, sweep, false, ringPaint
                    )
                } else {
                    canvas.drawCircle(cx, cy, ringRadius, ringPaint)
                }
            }

            // 3. Матовый металлик: блик сверху, без свечения.
            circlePaint.shader = RadialGradient(
                cx - circleRadius * 0.4f,
                cy - circleRadius * 0.55f,
                circleRadius * 1.7f,
                intArrayOf(0xFFFFFFFF.toInt(), 0xFFEDF1F5.toInt(), 0xFFC7D1DA.toInt()),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )

            circlePaint.alpha = 255

            canvas.drawCircle(cx, cy, circleRadius, circlePaint)

            // Иконка микрофона по центру.
            icon?.let { drawable ->

                val iconSize = dp(26f)
                val left = (cx - iconSize / 2f).toInt()
                val top = (cy - iconSize / 2f).toInt()

                drawable.setBounds(left, top, left + iconSize, top + iconSize)
                drawable.draw(canvas)
            }
        }
    }
}
