package com.nothing.browse.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.PanZoomController
import kotlin.math.abs

/**
 * Vue Gecko avec « tirer pour actualiser » : seulement quand la page est tout en haut et
 * qu'elle ne gère pas elle-même le geste (cartes, carrousels, éditeurs…).
 */
class NbGeckoView(context: Context) : GeckoView(context) {
    var pullEnabled = true
    /** Avancement du geste (0 : rien, 1 : seuil atteint). */
    var onPull: ((Float) -> Unit)? = null
    var onRefresh: (() -> Unit)? = null

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val threshold = 80f * context.resources.displayMetrics.density
    private var canPull = false
    private var pulling = false
    private var startX = 0f
    private var startY = 0f

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!pullEnabled || session == null) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pulling = false
                canPull = false
                startX = event.x
                startY = event.y
                // Gecko dit si la page peut encore défiler vers le haut et si elle consomme le geste.
                onTouchEventForDetailResult(event).accept({ d ->
                    if (d != null) {
                        canPull = d.handledResult() != PanZoomController.INPUT_RESULT_HANDLED_CONTENT &&
                            d.scrollableDirections() and PanZoomController.SCROLLABLE_FLAG_TOP == 0 &&
                            d.overscrollDirections() and PanZoomController.OVERSCROLL_FLAG_VERTICAL != 0
                    }
                }, { })
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (!pulling) canPull = false
            MotionEvent.ACTION_MOVE -> {
                val dy = event.y - startY
                val dx = event.x - startX
                if (!pulling && canPull && event.pointerCount == 1 && dy > slop && dy > abs(dx) * 1.5f) {
                    pulling = true
                    // La page ne reçoit plus le geste (ni défilement, ni clic).
                    val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    super.onTouchEvent(cancel)
                    cancel.recycle()
                }
                if (pulling) {
                    onPull?.invoke(((dy - slop) / threshold).coerceAtLeast(0f))
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (pulling) {
                pulling = false
                val done = event.actionMasked == MotionEvent.ACTION_UP && event.y - startY - slop >= threshold
                onPull?.invoke(0f)
                if (done) onRefresh?.invoke()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
