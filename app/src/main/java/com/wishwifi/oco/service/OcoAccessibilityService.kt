package com.wishwifi.oco.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.wishwifi.oco.core.ScreenNode
import com.wishwifi.oco.core.ScreenRect

/**
 * Reads the current screen into [ScreenNode]s and performs taps / typing / scrolling / Back / Home /
 * app launches for the agent loop.
 *
 * Structure adapted from joungminsung/OpenPhoneUse's `AccessibilityTreeReader` +
 * `PhoneUseAccessibilityService` (MIT, see NOTICE.md): windows → node tree with (windowId, child path)
 * so a node can be re-resolved right before acting on it, with a gesture-tap fallback.
 *
 * OCO only calls [snapshot] while the user has an active task running; nothing is collected in the
 * background and no screen content is stored.
 */
class OcoAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    /**
     * Pre-order snapshot of readable elements of every app window except our own app and the keyboard.
     * The list index is the number shown to the model ("[12] Button ...").
     */
    fun snapshot(maxNodes: Int = 140): List<ScreenNode> {
        val out = ArrayList<ScreenNode>()
        val windowList = try {
            windows
        } catch (_: Throwable) {
            return out
        }
        val own = packageName
        for (w in windowList) {
            val type = w.type
            if (type == AccessibilityWindowInfo.TYPE_INPUT_METHOD ||
                type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY
            ) continue
            val root = try {
                w.root
            } catch (_: Throwable) {
                null
            } ?: continue
            if (root.packageName?.toString() == own) continue
            collect(w.id, root, emptyList(), out, maxNodes, 0)
            if (out.size >= maxNodes) break
        }
        return out
    }

    private fun collect(
        windowId: Int,
        node: AccessibilityNodeInfo,
        path: List<Int>,
        out: MutableList<ScreenNode>,
        maxNodes: Int,
        depth: Int,
    ) {
        if (out.size >= maxNodes || depth > MAX_DEPTH) return
        val r = Rect()
        node.getBoundsInScreen(r)
        val rect = ScreenRect(r.left, r.top, r.right, r.bottom)
        val text = node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val desc = node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val hint = node.hintText?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val readable = node.isVisibleToUser && rect.width > 0 && rect.height > 0 &&
            (text != null || desc != null || node.isClickable || node.isEditable || node.isScrollable)
        if (readable) {
            out.add(
                ScreenNode(
                    windowId = windowId,
                    path = path,
                    className = node.className?.toString(),
                    text = text,
                    contentDescription = desc,
                    hint = hint,
                    viewId = node.viewIdResourceName,
                    bounds = rect,
                    clickable = node.isClickable,
                    editable = node.isEditable,
                    scrollable = node.isScrollable,
                    password = node.isPassword,
                    enabled = node.isEnabled,
                ),
            )
        }
        val count = node.childCount
        for (i in 0 until count) {
            if (out.size >= maxNodes) break
            val child = try {
                node.getChild(i)
            } catch (_: Throwable) {
                null
            } ?: continue
            collect(windowId, child, path + i, out, maxNodes, depth + 1)
        }
    }

    /** Re-finds the live node for a snapshot entry: same window + same child path. */
    private fun resolve(node: ScreenNode): AccessibilityNodeInfo? {
        val windowList = try {
            windows
        } catch (_: Throwable) {
            return null
        }
        val w = windowList.firstOrNull { it.id == node.windowId } ?: return null
        var cur: AccessibilityNodeInfo = try {
            w.root
        } catch (_: Throwable) {
            null
        } ?: return null
        for (idx in node.path) {
            val next = try {
                cur.getChild(idx)
            } catch (_: Throwable) {
                null
            } ?: return null
            cur = next
        }
        return cur
    }

    /** Taps [node]: click the node (or its nearest clickable ancestor); fall back to a gesture tap. */
    fun click(node: ScreenNode): Boolean {
        val live = resolve(node)
        if (live != null) {
            var target: AccessibilityNodeInfo? = live
            var hops = 0
            while (target != null && hops < 8) {
                if (target.isClickable && target.isEnabled) {
                    if (target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                    break
                }
                target = try {
                    target.parent
                } catch (_: Throwable) {
                    null
                }
                hops++
            }
        }
        return tapAt(node.bounds.centerX, node.bounds.centerY)
    }

    fun tapAt(x: Int, y: Int): Boolean = try {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        dispatchGesture(gesture, null, null)
    } catch (_: Throwable) {
        false
    }

    /** Sets text on an editable field (focus first if the field isn't ready). */
    fun type(node: ScreenNode, text: String): Boolean {
        val live = resolve(node) ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return try {
            if (live.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) true
            else {
                live.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                live.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            }
        } catch (_: Throwable) {
            false
        }
    }

    /** Scrolls the first scrollable container of the foreground app. */
    fun scroll(forward: Boolean): Boolean {
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        val windowList = try {
            windows
        } catch (_: Throwable) {
            emptyList()
        }
        for (w in windowList) {
            val root = try {
                w.root
            } catch (_: Throwable) {
                null
            } ?: continue
            if (root.packageName?.toString() == packageName) continue
            val scrollable = findScrollable(root, 0) ?: continue
            if (scrollable.performAction(action)) return true
        }
        return false
    }

    private fun findScrollable(node: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
        if (depth > 40) return null
        if (node.isScrollable && node.isEnabled) return node
        for (i in 0 until node.childCount) {
            val child = try {
                node.getChild(i)
            } catch (_: Throwable) {
                null
            } ?: continue
            findScrollable(child, depth + 1)?.let { return it }
        }
        return null
    }

    fun pressBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun pressHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    /** Launches an app by package name (e.g. com.android.settings, com.kakao.talk). */
    fun openApp(packageName: String): Boolean = try {
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        startActivity(launch)
        true
    } catch (_: Throwable) {
        false
    }

    companion object {
        private const val MAX_DEPTH = 50

        @Volatile
        var instance: OcoAccessibilityService? = null
            private set
    }
}
