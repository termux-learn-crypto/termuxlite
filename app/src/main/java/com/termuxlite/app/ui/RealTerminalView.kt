package com.termuxlite.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import androidx.compose.ui.graphics.Color
import com.termuxlite.app.terminal.ClipboardHistoryManager
import com.termuxlite.app.terminal.TerminalSession
import com.termuxlite.app.terminal.TerminalStyle
import com.termuxlite.app.terminal.TerminalTheme
import com.termuxlite.app.viewmodel.TerminalViewModel
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Real terminal renderer: draws a cell grid directly from the VT100 buffer and
 * feeds keyboard/touch input to the active PTY session.
 */
class RealTerminalView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /** Invoked on ACTION_DOWN so split panes can immediately claim focus. */
    var onPaneTouched: (() -> Unit)? = null

    var session: TerminalSession? = null
        set(value) {
            field = value
            scrollOffsetRows = 0
            lastRevision = -1L
            lastKnownTrimmedRows = -1L
            lastKnownResetCount = -1
            lastKnownAltChanges = -1
            clearSelection()
            clearSearch()
            requestLayout()
            invalidate()
            postInvalidateOnAnimation()
        }

    fun attachSession(newSession: TerminalSession?) {
        if (session !== newSession) {
            session = newSession
            post {
                recomputeGrid(forceResize = true)
                invalidate()
            }
        } else {
            postInvalidateOnAnimation()
        }
    }

    var terminalTheme: TerminalTheme = com.termuxlite.app.terminal.TerminalThemes.TermuxDark
        set(value) { field = value; invalidate() }

    var fontSizeSp: Float = 13f
        set(value) {
            if (field == value) return
            field = value
            applyFontMetrics()
            recomputeGrid(forceResize = true)
            invalidate()
        }

    var onFontSizeChanged: ((Float) -> Unit)? = null
    var viewModel: TerminalViewModel? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        style = Paint.Style.FILL
        isSubpixelText = true
    }
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private var cellWidthPx: Float = 1f
    private var cellHeightPx: Float = 1f
    private var baselinePx: Float = 0f

    private var lastCols = -1
    private var lastRows = -1
    private var lastRevision = -1L

    // Scrollback offset in rows from bottom (0 = follow live output)
    private var scrollOffsetRows: Int = 0

    // Touch drag accumulator. dy = currentY - previousY: positive (finger down)
    // reveals older lines at the top, negative moves toward the newest output.
    private var lastTouchY: Float = 0f
    private var scrollAccum: Float = 0f
    private var touchDidScroll: Boolean = false

    // ---- Search ----------------------------------------------------------
    private data class SearchMatch(val absRow: Int, val startCol: Int, val endCol: Int)

    private var searchQuery: String = ""
    private var searchMatches: List<SearchMatch> = emptyList()
    private var activeMatchIndex: Int = -1
    private var lastSearchRevision: Long = -1L
    private var lastSearchScrollbackSize: Int = -1

    // ---- Text selection ---------------------------------------------------
    private data class CellPos(val absRow: Int, val col: Int) : Comparable<CellPos> {
        override fun compareTo(other: CellPos): Int =
            if (absRow != other.absRow) absRow.compareTo(other.absRow) else col.compareTo(other.col)
    }
    private var selStart: CellPos? = null
    private var selEnd: CellPos? = null
    private var selectionActive: Boolean = false
    private var draggingHandle: Int = 0 // 0 none, 1 start, 2 end
    private var actionPopup: PopupWindow? = null

    // Edge auto-scroll while a selection handle is being dragged.
    private val autoScrollHandler = Handler(Looper.getMainLooper())
    private var autoScrollEdge: Int = 0 // +1 top edge (older), -1 bottom edge (newer), 0 none
    private val autoScrollRunnable = object : Runnable {
        override fun run() {
            if (!selectionActive || draggingHandle == 0 || autoScrollEdge == 0) {
                autoScrollEdge = 0
                return
            }
            val s = session ?: run {
                stopEdgeAutoScroll()
                return
            }
            val before = scrollOffsetRows
            val maxScroll = maxScrollbackRows(s)
            val next = (before + autoScrollEdge).coerceIn(0, maxScroll)
            if (next != before) {
                scrollOffsetRows = next
                // The viewport moved exactly one row; move the dragged anchor by one
                // row too instead of jumping to the top/bottom of the buffer.
                val dragged = when (draggingHandle) {
                    1 -> selStart
                    2 -> selEnd
                    else -> null
                }
                dragged?.let {
                    val absDelta = if (autoScrollEdge > 0) -1 else 1
                    setDraggedHandle(it.copy(absRow = it.absRow + absDelta))
                    clampSelectionToBuffer(s, allowInvalidate = false)
                }
                invalidate()
            }
            autoScrollHandler.postDelayed(this, AUTO_SCROLL_INTERVAL_MS)
        }
    }

    // History counters from the buffer; used to keep absolute selections attached to text.
    private var lastKnownTrimmedRows: Long = -1L
    private var lastKnownResetCount: Int = -1
    private var lastKnownAltChanges: Int = -1

    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val imm: InputMethodManager?
        get() = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val factor = detector.scaleFactor
            if (abs(factor - 1f) < 0.01f) return true
            val newSize = (fontSizeSp * factor).coerceIn(8f, 30f)
            if (abs(newSize - fontSizeSp) >= 0.2f) {
                fontSizeSp = newSize
                onFontSizeChanged?.invoke(newSize)
            }
            return true
        }
    })

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (touchDidScroll) return false
            // A single tap outside the handles/action bar leaves selection mode and
            // restores normal keyboard input.
            if (selectionActive || actionPopup?.isShowing == true) {
                clearSelection()
            }
            requestFocus()
            showKeyboard()
            // If user was scrolled up, a tap snaps to bottom for input.
            if (scrollOffsetRows != 0) {
                scrollOffsetRows = 0
                invalidate()
            }
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            if (touchDidScroll) return
            requestFocus()
            // Termux-style: long-press immediately selects the word under the finger.
            val cell = screenToCell(e.x, e.y)
            selectWordAt(cell)
            showSelectionActionBar()
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            // Vertical dragging is handled by the scrollAccum logic in onTouchEvent,
            // using currY - prevY so normal and selection-mode scrolls share one sign.
            return false
        }
    })

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        applyFontMetrics()
    }

    private fun applyFontMetrics() {
        val px = fontSizeSp * resources.displayMetrics.scaledDensity
        textPaint.textSize = px
        textPaint.typeface = Typeface.MONOSPACE
        val fm = textPaint.fontMetrics
        cellHeightPx = max(1f, (fm.descent - fm.ascent) * 1.15f)
        baselinePx = -fm.ascent * 1.05f
        cellWidthPx = max(1f, textPaint.measureText("M"))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            // Wait for a settled layout pass before resizing the PTY/buffer.
            post {
                if (isAttachedToWindow) recomputeGrid(forceResize = true)
            }
        }
    }

    private fun recomputeGrid(forceResize: Boolean = false) {
        val s = session ?: return
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        if (!isLaidOut) return
        val padX = paddingLeft + paddingRight
        val padY = paddingTop + paddingBottom
        val usableW = (w - padX).coerceAtLeast(1)
        val usableH = (h - padY).coerceAtLeast(1)
        // Safety margin prevents rightmost glyph clipping from float rounding/font hinting.
        val cols = kotlin.math.floor(((usableW.toFloat() - 4f).coerceAtLeast(1f)) / cellWidthPx).toInt()
        val rows = kotlin.math.floor(((usableH.toFloat() - 2f).coerceAtLeast(1f)) / cellHeightPx).toInt()
        // Guard transient/tiny layout dimensions (e.g. during Settings -> Terminal return).
        if (cols < 20 || rows < 5) return
        val safeCols = cols.coerceIn(20, 240)
        val safeRows = rows.coerceIn(8, 140)

        val (bufferRows, bufferCols) = synchronized(s.emulator) {
            s.emulator.buffer.rows to s.emulator.buffer.cols
        }
        val sizeChanged = safeCols != lastCols || safeRows != lastRows
        val bufferMismatch = safeCols != bufferCols || safeRows != bufferRows
        if (!bufferMismatch && !sizeChanged) return
        if (!bufferMismatch && !forceResize) return

        lastCols = safeCols
        lastRows = safeRows
        if (bufferMismatch) {
            // Resize PTY+buffer to exact grid (drives TIOCSWINSZ/SIGWINCH in TerminalSession)
            s.resize(safeRows, safeCols)
        }
    }

    private fun maxScrollbackRows(s: TerminalSession): Int {
        return synchronized(s.emulator) {
            if (s.emulator.buffer.isAlternateScreen()) 0 else s.emulator.buffer.scrollback.size
        }
    }

    /**
     * `lines > 0` means the finger moved down, so older lines are revealed at the
     * top (scrollOffset grows). `lines < 0` moves toward the newest output.
     */
    private fun applyScrollLines(lines: Int) {
        val s = session ?: return
        val isAlt = synchronized(s.emulator) { s.emulator.buffer.isAlternateScreen() }
        if (isAlt) {
            val up = lines > 0
            repeat(abs(lines)) {
                val mouse = synchronized(s.emulator) { s.emulator.buffer.mouseTrackingEnabled }
                val seq = if (mouse) {
                    if (up) "\u001B[<64;20;10M" else "\u001B[<65;20;10M"
                } else {
                    if (up) "\u001B[A" else "\u001B[B"
                }
                s.write(seq)
            }
        } else {
            val maxScroll = maxScrollbackRows(s)
            val next = (scrollOffsetRows + lines).coerceIn(0, maxScroll)
            if (next != scrollOffsetRows) {
                scrollOffsetRows = next
                invalidate()
            }
        }
    }

    fun showKeyboard() {
        imm?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
    }

    fun hideKeyboard() {
        imm?.hideSoftInputFromWindow(windowToken, 0)
    }

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_NULL
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        return object : BaseInputConnection(this, false) {
            override fun performContextMenuAction(id: Int): Boolean {
                return when (id) {
                    android.R.id.paste, android.R.id.pasteAsPlainText -> {
                        pasteFromClipboard()
                        true
                    }
                    android.R.id.copy, android.R.id.cut -> {
                        copySelection()
                        true
                    }
                    android.R.id.selectAll -> {
                        selectAllVisible()
                        true
                    }
                    else -> super.performContextMenuAction(id)
                }
            }

            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                val t = text?.toString() ?: return true
                if (t.isNotEmpty()) {
                    scrollOffsetRows = 0
                    val bracketed = session?.emulator?.buffer?.bracketedPasteMode == true
                    val payload = if (bracketed && (t.contains('\n') || t.contains('\r'))) {
                        // IME/clipboard multi-line commits should not auto-execute.
                        val sanitized = t
                            .replace("\r\n", "\n")
                            .replace('\r', '\n')
                            .trimEnd('\n')
                            .replace("\u001b[201~", "")
                        "\u001b[200~$sanitized\u001b[201~"
                    } else {
                        t
                    }
                    viewModel?.sendTextOrControl(payload) ?: session?.write(payload)
                    postInvalidateOnAnimation()
                }
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                // Backspace
                repeat(beforeLength.coerceAtLeast(1)) {
                    session?.write("\u007F")
                }
                scrollOffsetRows = 0
                postInvalidateOnAnimation()
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    dispatchKeyToSession(event)
                }
                return true
            }
        }
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        return dispatchKeyToSession(event) || super.onKeyDown(keyCode, event)
    }

    private fun dispatchKeyToSession(event: KeyEvent): Boolean {
        val s = session ?: return false

        // If the shell has exited, Enter restarts the session in-place.
        if (!s.isRunning.value) {
            if (event.keyCode == KeyEvent.KEYCODE_ENTER) {
                scrollOffsetRows = 0
                viewModel?.handleEnterKey() ?: viewModel?.restartSession()
                invalidate()
                return true
            }
            return false
        }

        // Let system handle volume when viewmodel says so (activity handles globally), but safe here.
        val ctrl = event.isCtrlPressed
        val alt = event.isAltPressed
        val seq: String? = when (event.keyCode) {
            KeyEvent.KEYCODE_DEL -> "\u007F"
            KeyEvent.KEYCODE_ENTER -> "\r"
            KeyEvent.KEYCODE_TAB -> "\t"
            KeyEvent.KEYCODE_DPAD_UP -> "\u001B[A"
            KeyEvent.KEYCODE_DPAD_DOWN -> "\u001B[B"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "\u001B[C"
            KeyEvent.KEYCODE_DPAD_LEFT -> "\u001B[D"
            KeyEvent.KEYCODE_MOVE_HOME -> "\u001B[H"
            KeyEvent.KEYCODE_MOVE_END -> "\u001B[F"
            KeyEvent.KEYCODE_PAGE_UP -> "\u001B[5~"
            KeyEvent.KEYCODE_PAGE_DOWN -> "\u001B[6~"
            KeyEvent.KEYCODE_ESCAPE -> "\u001B"
            else -> {
                val unicode = event.unicodeChar
                if (unicode != 0) {
                    val ch = unicode.toChar()
                    if (ctrl) {
                        val mapped = com.termuxlite.app.viewmodel.ExtraKeysConfig.mapCtrlKey(ch)
                        if (mapped != null) {
                            scrollOffsetRows = 0
                            s.writeBytes(byteArrayOf(mapped))
                            invalidate()
                            return true
                        }
                    }
                    // Alt/meta prefix
                    if (alt && ch.isDefined()) {
                        scrollOffsetRows = 0
                        s.write("\u001B${ch}")
                        invalidate()
                        return true
                    }
                    // Printable
                    if (!ch.isISOControl()) {
                        scrollOffsetRows = 0
                        viewModel?.sendTextOrControl(ch.toString()) ?: s.write(ch.toString())
                        invalidate()
                        return true
                    }
                    null
                } else null
            }
        }
        if (seq != null) {
            scrollOffsetRows = 0
            s.write(seq)
            invalidate()
            return true
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        session?.let { syncSelectionState(it, allowInvalidate = false) }
        val action = event.actionMasked
        val isDown = action == MotionEvent.ACTION_DOWN
        if (isDown) {
            onPaneTouched?.invoke()
        }

        if (isDown) {
            // Claim the gesture up front so Compose parents can't take over the
            // vertical drag before the first full cell of movement accumulates.
            lastTouchY = event.y
            scrollAccum = 0f
            touchDidScroll = false
            parent?.requestDisallowInterceptTouchEvent(true)
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            parent?.requestDisallowInterceptTouchEvent(false)
        }

        if (selectionActive) {
            when (action) {
                MotionEvent.ACTION_DOWN -> {
                    val cell = screenToCell(event.x, event.y)
                    val nearStart = selStart?.let { isNearCell(event.x, event.y, it) } == true
                    val nearEnd = selEnd?.let { isNearCell(event.x, event.y, it) } == true
                    draggingHandle = when {
                        nearStart && !nearEnd -> 1
                        nearEnd && !nearStart -> 2
                        nearStart && nearEnd -> if (cell <= (selStart ?: cell)) 1 else 2
                        else -> 0
                    }
                    if (draggingHandle != 0) {
                        dismissActionPopup()
                        updateEdgeAutoScroll(event.y)
                        return true
                    }
                    // Any touch that reaches the view while the bar is showing is
                    // outside of it; drop the bar and let the gesture finish the exit.
                    if (actionPopup?.isShowing == true) dismissActionPopup()
                }
                MotionEvent.ACTION_MOVE -> {
                    if (draggingHandle != 0) {
                        // Keep raw anchors; min/max normalization handles a start
                        // dragged past the end. Auto-scroll may override the row.
                        setDraggedHandle(screenToCell(event.x, event.y))
                        updateEdgeAutoScroll(event.y)
                        invalidate()
                        return true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (draggingHandle != 0) {
                        stopEdgeAutoScroll()
                        draggingHandle = 0
                        if (action == MotionEvent.ACTION_UP && selectionActive) {
                            showSelectionActionBar()
                        }
                        invalidate()
                        return true
                    }
                    // Taps outside the selection are handled by GestureDetector's
                    // onSingleTapUp; don't clear here or a normal scroll would drop it.
                }
            }
        }

        scaleDetector.onTouchEvent(event)
        if (action == MotionEvent.ACTION_MOVE) {
            val dy = event.y - lastTouchY
            lastTouchY = event.y
            if (draggingHandle == 0 && event.pointerCount == 1 &&
                !scaleDetector.isInProgress()
            ) {
                parent?.requestDisallowInterceptTouchEvent(true)
                scrollAccum += dy
                val cellHeight = max(1f, cellHeightPx)
                if (abs(scrollAccum) >= cellHeight) {
                    val lines = (scrollAccum / cellHeight).toInt()
                    scrollAccum -= lines * cellHeight
                    touchDidScroll = true
                    applyScrollLines(lines)
                }
            }
        }

        val gestured = gestureDetector.onTouchEvent(event)
        // Always consume ACTION_DOWN; otherwise the parent may cancel the stream
        // before ACTION_MOVE ever reaches the accumulator above.
        if (isDown) return true
        return true
    }

    override fun onDetachedFromWindow() {
        stopEdgeAutoScroll()
        dismissActionPopup()
        super.onDetachedFromWindow()
    }

    private fun visibleRows(): Int =
        ((height - paddingTop - paddingBottom) / cellHeightPx).toInt().coerceAtLeast(1)

    /** Absolute row currently drawn at display row 0. */
    private fun firstVisibleAbsRow(s: TerminalSession): Int = synchronized(s.emulator) {
        val buffer = s.emulator.buffer
        if (buffer.isAlternateScreen()) {
            0
        } else {
            (buffer.scrollback.size - scrollOffsetRows.coerceIn(0, buffer.scrollback.size)).coerceAtLeast(0)
        }
    }

    private fun displayToAbs(displayRow: Int, s: TerminalSession): Int =
        firstVisibleAbsRow(s) + displayRow

    private fun absToDisplay(absRow: Int, s: TerminalSession): Int =
        absRow - firstVisibleAbsRow(s)

    private fun screenToCell(x: Float, y: Float): CellPos {
        val cols = lastCols.coerceAtLeast(1)
        val col = ((x - paddingLeft) / cellWidthPx).toInt().coerceIn(0, cols - 1)
        val visRow = ((y - paddingTop) / cellHeightPx).toInt().coerceIn(0, visibleRows() - 1)
        val s = session
        val absRow = if (s != null) displayToAbs(visRow, s) else visRow
        return CellPos(absRow, col)
    }

    private data class ContentMetrics(val topIndex: Int, val isAlt: Boolean, val scrollbackSize: Int)

    private fun contentMetrics(s: TerminalSession): ContentMetrics = synchronized(s.emulator) {
        val buffer = s.emulator.buffer
        val isAlt = buffer.isAlternateScreen()
        val sbSize = if (isAlt) 0 else buffer.scrollback.size
        val first = if (isAlt) 0 else (sbSize - scrollOffsetRows.coerceIn(0, sbSize)).coerceAtLeast(0)
        ContentMetrics(first, isAlt, sbSize)
    }

    private fun isNearCell(x: Float, y: Float, cell: CellPos): Boolean {
        val s = session ?: return false
        val visRow = absToDisplay(cell.absRow, s)
        if (visRow !in 0 until visibleRows()) return false
        val cx = paddingLeft + cell.col * cellWidthPx + cellWidthPx / 2f
        val cy = paddingTop + visRow * cellHeightPx + cellHeightPx
        val r = max(cellWidthPx, cellHeightPx) * 1.2f
        return abs(x - cx) <= r && abs(y - cy) <= r
    }

    private fun isCellInSelection(cell: CellPos): Boolean {
        if (!selectionActive) return false
        val a = selStart ?: return false
        val b = selEnd ?: return false
        val lo = if (a <= b) a else b
        val hi = if (a <= b) b else a
        return cell >= lo && cell <= hi
    }

    private fun clearSelection(allowInvalidate: Boolean = true) {
        stopEdgeAutoScroll()
        selectionActive = false
        selStart = null
        selEnd = null
        draggingHandle = 0
        dismissActionPopup()
        if (allowInvalidate) invalidate()
    }

    private fun setDraggedHandle(pos: CellPos) {
        when (draggingHandle) {
            1 -> selStart = pos
            2 -> selEnd = pos
        }
    }

    private fun edgeFor(y: Float): Int {
        // Only the thin strip of one cell at the very top/bottom triggers scrolling,
        // so the whole visible screen can be selected first.
        val edgePx = max(1f, cellHeightPx)
        return when {
            y <= paddingTop + edgePx -> 1
            y >= height - paddingBottom - edgePx -> -1
            else -> 0
        }
    }

    private fun updateEdgeAutoScroll(y: Float) {
        val s = session
        val edge = if (s != null && maxScrollbackRows(s) > 0) edgeFor(y) else 0
        if (edge == 0) {
            stopEdgeAutoScroll()
            return
        }
        if (autoScrollEdge != edge) {
            autoScrollEdge = edge
            autoScrollHandler.removeCallbacks(autoScrollRunnable)
            autoScrollHandler.postDelayed(autoScrollRunnable, AUTO_SCROLL_INTERVAL_MS)
        }
    }

    private fun stopEdgeAutoScroll() {
        autoScrollEdge = 0
        autoScrollHandler.removeCallbacks(autoScrollRunnable)
    }

    /**
     * Keeps absolute selection rows meaningful when the buffer evicts scrollback,
     * clears history, or switches between primary and alternate screens.
     */
    private fun syncSelectionState(s: TerminalSession, allowInvalidate: Boolean = true) {
        val state = synchronized(s.emulator) {
            val buffer = s.emulator.buffer
            Triple(buffer.scrollbackTrimmedRows, buffer.scrollbackResetCount, buffer.alternateScreenChanges)
        }
        if (lastKnownTrimmedRows < 0L) {
            lastKnownTrimmedRows = state.first
            lastKnownResetCount = state.second
            lastKnownAltChanges = state.third
            clampSelectionToBuffer(s, allowInvalidate)
            return
        }
        val resetChanged = state.second != lastKnownResetCount
        val altChanged = state.third != lastKnownAltChanges
        val trimmed = (state.first - lastKnownTrimmedRows).coerceAtLeast(0L)
        lastKnownTrimmedRows = state.first
        lastKnownResetCount = state.second
        lastKnownAltChanges = state.third

        if (resetChanged || altChanged) {
            clearSelection(allowInvalidate)
            return
        }
        if (trimmed > 0) {
            val delta = trimmed.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            selStart?.let { selStart = it.copy(absRow = it.absRow - delta) }
            selEnd?.let { selEnd = it.copy(absRow = it.absRow - delta) }
        }
        clampSelectionToBuffer(s, allowInvalidate)
    }

    private fun clampSelectionToBuffer(s: TerminalSession, allowInvalidate: Boolean = true) {
        if (!selectionActive) return
        val (totalRows, cols) = synchronized(s.emulator) {
            val buffer = s.emulator.buffer
            val rows = if (buffer.isAlternateScreen()) buffer.rows else buffer.scrollback.size + buffer.rows
            Pair(rows, buffer.cols)
        }
        if (totalRows <= 0 || cols <= 0) {
            clearSelection(allowInvalidate)
            return
        }
        selStart?.let {
            val clamped = it.copy(
                absRow = it.absRow.coerceIn(0, totalRows - 1),
                col = it.col.coerceIn(0, cols - 1)
            )
            if (clamped != it) selStart = clamped
        }
        selEnd?.let {
            val clamped = it.copy(
                absRow = it.absRow.coerceIn(0, totalRows - 1),
                col = it.col.coerceIn(0, cols - 1)
            )
            if (clamped != it) selEnd = clamped
        }
    }

    private fun dismissActionPopup() {
        actionPopup?.dismiss()
        actionPopup = null
    }

    private fun isWordChar(ch: Char): Boolean {
        if (ch.isWhitespace() || ch.isISOControl()) return false
        if (ch == '_') return true
        return when (Character.getType(ch).toInt()) {
            Character.CONNECTOR_PUNCTUATION.toInt(),
            Character.DASH_PUNCTUATION.toInt(),
            Character.START_PUNCTUATION.toInt(),
            Character.END_PUNCTUATION.toInt(),
            Character.INITIAL_QUOTE_PUNCTUATION.toInt(),
            Character.FINAL_QUOTE_PUNCTUATION.toInt(),
            Character.OTHER_PUNCTUATION.toInt(),
            Character.MATH_SYMBOL.toInt(),
            Character.CURRENCY_SYMBOL.toInt(),
            Character.MODIFIER_SYMBOL.toInt(),
            Character.OTHER_SYMBOL.toInt() -> false
            else -> true
        }
    }

    private fun selectWordAt(cell: CellPos) {
        val s = session ?: return
        val line = getContentRowText(s, cell.absRow).orEmpty()
        val c = cell.col.coerceIn(0, (line.length - 1).coerceAtLeast(0))
        val ch = line.getOrNull(c) ?: ' '
        if (!isWordChar(ch)) {
            // Empty cell / whitespace: select exactly that cell.
            selStart = CellPos(cell.absRow, c)
            selEnd = CellPos(cell.absRow, c)
        } else {
            var l = c
            while (l > 0 && isWordChar(line[l - 1])) l--
            var r = c
            while (r < line.length - 1 && isWordChar(line[r + 1])) r++
            selStart = CellPos(cell.absRow, l)
            selEnd = CellPos(cell.absRow, r)
        }
        selectionActive = true
        invalidate()
    }

    private fun selectAllVisible() {
        val s = session ?: return
        syncSelectionState(s)
        val (topIndex, isAlt, _) = contentMetrics(s)
        val totalRows = synchronized(s.emulator) {
            val buffer = s.emulator.buffer
            if (isAlt) buffer.rows else buffer.scrollback.size + buffer.rows
        }
        val lastVisibleRow = topIndex + visibleRows() - 1
        val firstRow = topIndex.coerceIn(0, (totalRows - 1).coerceAtLeast(0))
        val lastRow = min(lastVisibleRow, (totalRows - 1).coerceAtLeast(firstRow))
        val lastCol = (
            min(
                (width - paddingLeft - paddingRight) / cellWidthPx,
                synchronized(s.emulator) { s.emulator.buffer.cols.toFloat() }
            ).toInt() - 1
        ).coerceAtLeast(0)
        selStart = CellPos(firstRow, 0)
        selEnd = CellPos(max(firstRow, lastRow), lastCol)
        selectionActive = true
        dismissActionPopup()
        invalidate()
        showSelectionActionBar()
    }

    private fun copySelection() {
        val s = session
        s?.let { syncSelectionState(it) }
        val text = if (s != null) getSelectedText(s) else ""
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (text.isNotEmpty()) {
            cm?.setPrimaryClip(ClipData.newPlainText("Terminal", text))
            ClipboardHistoryManager.add(context, text)
        }
        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
        clearSelection()
    }

    private fun showSelectionActionBar() {
        dismissActionPopup()
        val s = session ?: return
        val a = selStart ?: return
        val b = selEnd ?: return
        val density = resources.displayMetrics.density

        val bg = GradientDrawable().apply {
            cornerRadius = 8f * density
            setColor(Color(0xFF1E242B).toArgbInt())
            setStroke((1 * density).toInt(), Color(0x66FFFFFF).toArgbInt())
        }
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = bg
            val padV = (6 * density).toInt()
            val padH = (4 * density).toInt()
            setPadding(padH, padV, padH, padV)
        }

        fun addAction(label: String, onClick: () -> Unit) {
            val tv = TextView(context).apply {
                text = label
                setTextColor(Color.White.toArgbInt())
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                val hp = (12 * density).toInt()
                val vp = (7 * density).toInt()
                setPadding(hp, vp, hp, vp)
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
            }
            container.addView(tv)
        }

        addAction("COPY") { copySelection() }
        addAction("PASTE") {
            pasteFromClipboard()
            clearSelection()
        }
        addAction("SELECT ALL") { selectAllVisible() }

        container.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val pw = container.measuredWidth
        val ph = container.measuredHeight

        val minRow = min(a.absRow, b.absRow)
        val maxRow = max(a.absRow, b.absRow)
        val minCol = min(a.col, b.col)
        val maxCol = max(a.col, b.col)
        val lastVisRow = visibleRows() - 1
        val topVis = absToDisplay(minRow, s).coerceIn(0, lastVisRow)
        val bottomVis = absToDisplay(maxRow, s).coerceIn(topVis, lastVisRow)
        val viewLeft = paddingLeft.toFloat()
        val viewRight = (width - paddingRight).toFloat().coerceAtLeast(viewLeft + cellWidthPx)
        val left = (paddingLeft + minCol * cellWidthPx).coerceIn(viewLeft, viewRight)
        val right = (paddingLeft + (maxCol + 1) * cellWidthPx).coerceIn(left, viewRight)
        val selectionTop = paddingTop + topVis * cellHeightPx
        val selectionBottom = paddingTop + (bottomVis + 1) * cellHeightPx

        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val gap = (8f * density).toInt()
        val aboveY = loc[1] + selectionTop - ph - gap
        val desiredY = if (aboveY < loc[1] + paddingTop) {
            loc[1] + selectionBottom + gap
        } else aboveY
        val minY = loc[1] + paddingTop
        val maxY = (loc[1] + height - paddingBottom - ph).coerceAtLeast(minY)
        val y = desiredY.toInt().coerceIn(minY, maxY)
        val x = (loc[0] + (left + right) / 2f - pw / 2f).toInt()
            .coerceIn(loc[0], (loc[0] + width - pw).coerceAtLeast(loc[0]))

        val popup = PopupWindow(
            container,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            false
        ).apply {
            isOutsideTouchable = true
            isTouchable = true
            elevation = 8f * density
        }
        actionPopup = popup
        popup.showAtLocation(this, Gravity.NO_GRAVITY, x, y)
    }

    private fun getContentRowText(s: TerminalSession, absRow: Int): String? {
        return synchronized(s.emulator) {
            val buffer = s.emulator.buffer
            val isAlt = buffer.isAlternateScreen()
            val rowCells = when {
                isAlt -> buffer.activeGrid().getOrNull(absRow)
                absRow < 0 -> null
                absRow < buffer.scrollback.size -> buffer.scrollback.getOrNull(absRow)
                else -> buffer.activeGrid().getOrNull(absRow - buffer.scrollback.size)
            } ?: return@synchronized null
            buildString(rowCells.size) { rowCells.forEach { append(it.char) } }
        }
    }

    private fun getSelectedText(s: TerminalSession): String {
        val a = selStart ?: return ""
        val b = selEnd ?: return ""
        val lo = if (a <= b) a else b
        val hi = if (a <= b) b else a
        return synchronized(s.emulator) {
            val buffer = s.emulator.buffer
            val isAlt = buffer.isAlternateScreen()
            fun rowAt(absRow: Int) = when {
                isAlt -> buffer.activeGrid().getOrNull(absRow)
                absRow < 0 -> null
                absRow < buffer.scrollback.size -> buffer.scrollback.getOrNull(absRow)
                else -> buffer.activeGrid().getOrNull(absRow - buffer.scrollback.size)
            }
            val sb = StringBuilder()
            for (row in lo.absRow..hi.absRow) {
                val cells = rowAt(row)
                if (cells != null && cells.isNotEmpty()) {
                    val startCol = if (row == lo.absRow) lo.col else 0
                    val endCol = if (row == hi.absRow) hi.col else (cells.size - 1)
                    val from = startCol.coerceIn(0, cells.size - 1)
                    val to = endCol.coerceIn(0, cells.size - 1)
                    if (from <= to) {
                        val line = buildString { for (i in from..to) append(cells[i].char) }.trimEnd()
                        sb.append(line)
                    }
                }
                if (row != hi.absRow) sb.append('\n')
            }
            sb.toString()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = session
        val theme = terminalTheme
        canvas.drawColor(theme.background.toArgbInt())

        if (s == null) return

        // Auto-snap to bottom when new output arrives and user hasn't scrolled up manually.
        val rev = s.renderRevision.value
        if (rev != lastRevision) {
            val wasAtBottom = scrollOffsetRows == 0
            lastRevision = rev
            if (wasAtBottom) scrollOffsetRows = 0
            // Ensure grid matches current view size
            recomputeGrid(forceResize = false)
        }
        syncSelectionState(s, allowInvalidate = false)
        val scrollbackSizeNow = synchronized(s.emulator) {
            if (s.emulator.buffer.isAlternateScreen()) 0 else s.emulator.buffer.scrollback.size
        }
        if (searchQuery.isNotEmpty() && (rev != lastSearchRevision || scrollbackSizeNow != lastSearchScrollbackSize)) {
            val activeAbs = searchMatches.getOrNull(activeMatchIndex)?.absRow
            recomputeSearchMatches()
            activeMatchIndex = if (searchMatches.isEmpty()) {
                -1
            } else {
                val idx = if (activeAbs == null) 0 else searchMatches.indexOfFirst { it.absRow >= activeAbs }
                (if (idx < 0) searchMatches.lastIndex else idx).coerceIn(0, searchMatches.lastIndex)
            }
            lastSearchRevision = rev
            lastSearchScrollbackSize = scrollbackSizeNow
        } else if (searchQuery.isEmpty()) {
            lastSearchRevision = rev
            lastSearchScrollbackSize = scrollbackSizeNow
        }

        val buffer = s.emulator.buffer
        val rowsToDraw = visibleRows()
        val usableW = (width - paddingLeft - paddingRight).toFloat()
        val colsToDraw = kotlin.math.floor(((usableW - 4f).coerceAtLeast(1f)) / cellWidthPx).toInt().coerceAtLeast(1)
        val (topIndex, isAlt, _) = contentMetrics(s)

        synchronized(s.emulator) {
            val grid = buffer.activeGrid()
            val sb = if (isAlt) emptyList() else buffer.scrollback.toList()

            for (visRow in 0 until rowsToDraw) {
                val contentRow = topIndex + visRow
                val yTop = paddingTop + visRow * cellHeightPx
                val yBase = yTop + baselinePx

                val rowCells = when {
                    isAlt -> grid.getOrNull(contentRow)
                    contentRow < 0 -> null
                    contentRow < sb.size -> sb[contentRow]
                    else -> grid.getOrNull(contentRow - sb.size)
                } ?: continue

                // Draw backgrounds per cell (simple per-cell; good enough without extra deps)
                var c = 0
                while (c < min(colsToDraw, rowCells.size)) {
                    val cell = rowCells[c]
                    val bg = resolveColor(cell.style.bgColor, theme, false)
                    val x = paddingLeft + c * cellWidthPx
                    if (bg != null) {
                        bgPaint.color = bg
                        canvas.drawRect(x, yTop, x + cellWidthPx, yTop + cellHeightPx, bgPaint)
                    }
                    // Search match highlight (under selection)
                    if (searchQuery.isNotEmpty()) {
                        val isActiveMatch = searchHighlightFor(contentRow, c)
                        if (isActiveMatch != null) {
                            selectionPaint.color = (if (isActiveMatch) Color(0xAAF59E0B) else Color(0x55FACC15)).toArgbInt()
                            canvas.drawRect(x, yTop, x + cellWidthPx, yTop + cellHeightPx, selectionPaint)
                        }
                    }
                    // Selection highlight overlay
                    if (selectionActive) {
                        val contentRow = topIndex + visRow
                        val pos = CellPos(contentRow, c)
                        if (isCellInSelection(pos)) {
                            // Visible semi-transparent accent, like Termux.
                            selectionPaint.color = Color(0x6638BDF8).toArgbInt()
                            canvas.drawRect(x, yTop, x + cellWidthPx, yTop + cellHeightPx, selectionPaint)
                        }
                    }
                    c++
                }

                // Draw text
                for (col in 0 until min(colsToDraw, rowCells.size)) {
                    val cell = rowCells[col]
                    val ch = cell.char
                    if (ch == ' ' && cell.style.bgColor == TerminalStyle.DEFAULT_BG && !cell.style.inverse) continue
                    var fg = resolveColor(cell.style.fgColor, theme, true) ?: theme.foreground.toArgbInt()
                    var bg = resolveColor(cell.style.bgColor, theme, false)
                    var drawCh = ch
                    if (cell.style.inverse) {
                        val tmp = fg
                        fg = bg ?: theme.background.toArgbInt()
                        val invBg = tmp
                        bgPaint.color = invBg
                        val x = paddingLeft + col * cellWidthPx
                        canvas.drawRect(x, yTop, x + cellWidthPx, yTop + cellHeightPx, bgPaint)
                    }
                    textPaint.color = fg
                    textPaint.isFakeBoldText = cell.style.bold
                    textPaint.isUnderlineText = cell.style.underline
                    textPaint.textSkewX = if (cell.style.italic) -0.25f else 0f
                    val x = paddingLeft + col * cellWidthPx
                    if (drawCh != ' ') {
                        canvas.drawText(drawCh.toString(), x, yBase, textPaint)
                    }
                    if (cell.style.underline) {
                        // Paint flag handles underline; no-op
                    }
                }
            }

            // Cursor (only when following bottom / alt screen position visible)
            if (buffer.cursorVisible) {
                val cursorContentRow = if (isAlt) buffer.cursorRow else (sb.size + buffer.cursorRow)
                val visRow = cursorContentRow - topIndex
                val visCol = buffer.cursorCol
                if (visRow in 0 until rowsToDraw && visCol in 0 until colsToDraw) {
                    val x = paddingLeft + visCol * cellWidthPx
                    val yTop = paddingTop + visRow * cellHeightPx
                    cursorPaint.color = theme.cursor.toArgbInt()
                    cursorPaint.alpha = 190
                    canvas.drawRect(x, yTop, x + cellWidthPx, yTop + cellHeightPx, cursorPaint)
                    // draw char under cursor in inverse if present
                    val rowCells = when {
                        isAlt -> grid.getOrNull(buffer.cursorRow)
                        buffer.cursorRow < grid.size -> grid[buffer.cursorRow]
                        else -> null
                    }
                    val under = rowCells?.getOrNull(buffer.cursorCol)
                    if (under != null && under.char != ' ') {
                        textPaint.color = theme.background.toArgbInt()
                        textPaint.isFakeBoldText = under.style.bold
                        textPaint.isUnderlineText = false
                        textPaint.textSkewX = 0f
                        canvas.drawText(under.char.toString(), x, yTop + baselinePx, textPaint)
                    }
                }
            }

            // Teardrop-style selection handles: knob below the bottom-left of the
            // start cell and below the bottom-right of the end cell.
            if (selectionActive) {
                handlePaint.style = Paint.Style.FILL
                handlePaint.color = Color(0xFF38BDF8).toArgbInt()
                fun drawHandle(cell: CellPos, atEnd: Boolean) {
                    val visRow = cell.absRow - topIndex
                    if (visRow !in 0 until rowsToDraw) return
                    val r = max(6f, cellWidthPx * 0.45f)
                    val minX = paddingLeft + r
                    val maxX = (width - paddingRight - r).coerceAtLeast(minX)
                    val x = (paddingLeft + (cell.col + if (atEnd) 1 else 0) * cellWidthPx)
                        .coerceIn(minX, maxX)
                    val cellBottom = paddingTop + (visRow + 1) * cellHeightPx
                    val maxKnobY = (height - paddingBottom - r).coerceAtLeast(cellBottom)
                    val knobY = (cellBottom + max(10f, cellHeightPx * 0.45f)).coerceAtMost(maxKnobY)
                    canvas.drawRect(x - densityStroke(), cellBottom, x + densityStroke(), knobY, handlePaint)
                    canvas.drawCircle(x, knobY, r, handlePaint)
                    val fill = handlePaint.color
                    handlePaint.style = Paint.Style.STROKE
                    handlePaint.color = Color.White.toArgbInt()
                    handlePaint.strokeWidth = densityStroke()
                    canvas.drawCircle(x, knobY, r, handlePaint)
                    handlePaint.style = Paint.Style.FILL
                    handlePaint.color = fill
                }
                selStart?.let { drawHandle(it, atEnd = false) }
                selEnd?.let { drawHandle(it, atEnd = true) }
            }
        }
    }

    private fun resolveColor(code: Int, theme: TerminalTheme, isFg: Boolean): Int? {
        return when {
            code == TerminalStyle.DEFAULT_FG -> theme.foreground.toArgbInt()
            code == TerminalStyle.DEFAULT_BG -> null
            code in 0..15 -> theme.palette[code].toArgbInt()
            code in 16..231 -> {
                val idx = code - 16
                val r = (idx / 36) * 51
                val g = ((idx / 6) % 6) * 51
                val b = (idx % 6) * 51
                (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            code in 232..255 -> {
                val v = (code - 232) * 10 + 8
                (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            }
            (code ushr 24) == 0xFF -> code
            else -> if (isFg) theme.foreground.toArgbInt() else null
        }
    }

    private fun Color.toArgbInt(): Int {
        val a = (alpha * 255).roundToInt().coerceIn(0, 255)
        val r = (red * 255).roundToInt().coerceIn(0, 255)
        val g = (green * 255).roundToInt().coerceIn(0, 255)
        val b = (blue * 255).roundToInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun densityStroke(): Float = max(1f, resources.displayMetrics.density)

    /** Convenience for Compose side to force redraw on revision ticks. */
    fun notifyRevisionChanged() {
        postInvalidateOnAnimation()
    }

    fun resetViewportToBottom() {
        scrollOffsetRows = 0
        postInvalidateOnAnimation()
    }

    fun setSearchQuery(query: String): String {
        val q = query.trimEnd()
        if (q == searchQuery && searchMatches.isNotEmpty() == q.isNotEmpty()) {
            return searchStatusLabel()
        }
        searchQuery = q
        recomputeSearchMatches()
        if (searchMatches.isNotEmpty()) {
            activeMatchIndex = 0
            jumpToActiveMatch()
        } else {
            activeMatchIndex = -1
            invalidate()
        }
        return searchStatusLabel()
    }

    fun clearSearch() {
        if (searchQuery.isEmpty() && searchMatches.isEmpty()) return
        searchQuery = ""
        searchMatches = emptyList()
        activeMatchIndex = -1
        lastSearchRevision = -1L
        lastSearchScrollbackSize = -1
        invalidate()
    }

    fun jumpToNextMatch(): String {
        if (searchMatches.isEmpty()) return searchStatusLabel()
        activeMatchIndex = (activeMatchIndex + 1).mod(searchMatches.size)
        jumpToActiveMatch()
        return searchStatusLabel()
    }

    fun jumpToPrevMatch(): String {
        if (searchMatches.isEmpty()) return searchStatusLabel()
        activeMatchIndex = if (activeMatchIndex <= 0) searchMatches.lastIndex else activeMatchIndex - 1
        jumpToActiveMatch()
        return searchStatusLabel()
    }

    private fun searchStatusLabel(): String {
        val total = searchMatches.size
        val current = if (activeMatchIndex in searchMatches.indices) activeMatchIndex + 1 else 0
        return "$current/$total"
    }

    private fun recomputeSearchMatches() {
        val q = searchQuery
        if (q.isEmpty()) {
            searchMatches = emptyList()
            activeMatchIndex = -1
            return
        }
        val s = session ?: run {
            searchMatches = emptyList()
            activeMatchIndex = -1
            return
        }
        val needle = q.lowercase()
        val found = ArrayList<SearchMatch>()
        synchronized(s.emulator) {
            val buffer = s.emulator.buffer
            val isAlt = buffer.isAlternateScreen()
            val sb = if (isAlt) null else buffer.scrollback
            val grid = buffer.activeGrid()
            val totalRows = if (isAlt) buffer.rows else (buffer.scrollback.size + buffer.rows)
            for (absRow in 0 until totalRows) {
                val rowCells = when {
                    isAlt -> grid.getOrNull(absRow)
                    absRow < (sb?.size ?: 0) -> sb?.getOrNull(absRow)
                    else -> grid.getOrNull(absRow - (sb?.size ?: 0))
                } ?: continue
                val line = buildString(rowCells.size) { rowCells.forEach { append(it.char) } }
                val hay = line.lowercase()
                var start = 0
                while (start <= hay.length - needle.length) {
                    val idx = hay.indexOf(needle, start)
                    if (idx < 0) break
                    val endCol = (idx + needle.length - 1).coerceAtMost(rowCells.lastIndex.coerceAtLeast(0))
                    found.add(SearchMatch(absRow = absRow, startCol = idx, endCol = endCol))
                    start = idx + max(1, needle.length)
                }
            }
        }
        searchMatches = found
        if (activeMatchIndex >= searchMatches.size) activeMatchIndex = searchMatches.lastIndex
    }

    private fun jumpToActiveMatch() {
        val match = searchMatches.getOrNull(activeMatchIndex) ?: return
        val s = session ?: return
        val isAlt = synchronized(s.emulator) { s.emulator.buffer.isAlternateScreen() }
        if (!isAlt) {
            val sbSize = synchronized(s.emulator) { s.emulator.buffer.scrollback.size }
            val rowsVisible = visibleRows()
            val targetTop = (match.absRow - rowsVisible / 3).coerceAtLeast(0)
            val maxTop = sbSize // top can be at most scrollback.size (bottom of buffer)
            val clampedTop = targetTop.coerceIn(0, maxTop)
            scrollOffsetRows = (sbSize - clampedTop).coerceIn(0, sbSize)
        }
        invalidate()
    }

    private fun searchHighlightFor(absRow: Int, col: Int): Boolean? {
        if (searchQuery.isEmpty() || searchMatches.isEmpty()) return null
        var found = false
        var active = false
        for (i in searchMatches.indices) {
            val m = searchMatches[i]
            if (m.absRow != absRow) continue
            if (col < m.startCol || col > m.endCol) continue
            found = true
            if (i == activeMatchIndex) {
                active = true
                break
            }
        }
        return if (!found) null else active
    }

    fun copyVisibleText(): String? {
        val s = session ?: return null
        return synchronized(s.emulator) {
            s.emulator.buffer.toPlainTextLines().joinToString("\n")
        }
    }

    fun pasteFromClipboard() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString() ?: return
        if (clip.isEmpty()) return
        if (clip.length > 256 * 1024) {
            Toast.makeText(context, "Clipboard too large to paste safely (max 256 KB)", Toast.LENGTH_SHORT).show()
            return
        }

        // Normalize line endings and strip trailing newlines so a copied command
        // never auto-executes on paste. (User presses Enter intentionally.)
        val bracketed = session?.emulator?.buffer?.bracketedPasteMode == true
        var sanitized = clip
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trimEnd('\n')
        // Neutralize ESC to prevent breaking out of bracketed paste / injecting controls.
        sanitized = sanitized.replace("\u001B", "")

        if (sanitized.isEmpty()) return

        ClipboardHistoryManager.add(context, sanitized)

        val payload = if (bracketed) {
            "\u001b[200~$sanitized\u001b[201~"
        } else {
            sanitized
        }

        scrollOffsetRows = 0
        viewModel?.sendTextOrControl(payload) ?: session?.write(payload)
        invalidate()
    }

    companion object {
        private const val AUTO_SCROLL_INTERVAL_MS = 120L
    }
}
