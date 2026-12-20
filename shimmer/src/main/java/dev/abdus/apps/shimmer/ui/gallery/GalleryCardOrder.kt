package dev.abdus.apps.shimmer.ui.gallery

import android.content.Context
import android.content.SharedPreferences
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import org.json.JSONArray
import kotlin.math.abs

/** 仅图库的展示顺序；不写来源表、播放队列或当前图片。 */
object GalleryCardOrder {
    const val HOLD_MILLIS = 2500L

    fun reconcile(live: List<String>, saved: List<String>): List<String> {
        val remaining = live.toMutableSet()
        return buildList {
            saved.forEach { if (remaining.remove(it)) add(it) }
            live.forEach { if (remaining.remove(it)) add(it) }
        }
    }

    fun isPermutation(live: List<String>, proposed: List<String>): Boolean =
        proposed.size == live.size && proposed.toSet().size == proposed.size && proposed.toSet() == live.toSet()

    fun move(ids: List<String>, id: String, over: String): List<String> {
        val from = ids.indexOf(id); val to = ids.indexOf(over)
        if (from < 0 || to < 0 || from == to) return ids
        return ids.toMutableList().apply { add(to, removeAt(from)) }
    }

    data class Slot(val id: String, val top: Float, val bottom: Float)

    fun over(ids: List<String>, id: String, y: Float, slots: List<Slot>): String? {
        if (!y.isFinite()) return null
        val from = ids.indexOf(id)
        val hit = slots.firstOrNull { it.id != id && y >= it.top && y <= it.bottom } ?: return null
        val to = ids.indexOf(hit.id)
        val middle = (hit.top + hit.bottom) / 2f
        return hit.id.takeIf { from >= 0 && to >= 0 && ((to > from && y > middle) || (to < from && y < middle)) }
    }

    /** 边缘自动滚动，时间步长有界；不随卡片数量或图库图片数量分配对象。 */
    fun scrollDelta(y: Float, height: Float, edge: Float, seconds: Float): Float {
        if (!y.isFinite() || height <= 0 || edge <= 0 || !seconds.isFinite()) return 0f
        val speed = when {
            y < edge -> -((edge - y) / edge).coerceIn(0f, 1f)
            y > height - edge -> ((y - height + edge) / edge).coerceIn(0f, 1f)
            else -> 0f
        }
        return speed * 720f * seconds.coerceIn(0f, 0.05f)
    }
}

class GalleryHoldGate(private val started: Long, private val x: Float, private val y: Float, private val slop: Float) {
    var valid = true
        private set

    fun update(nowX: Float, nowY: Float, pointers: Int, pressed: Boolean): Boolean {
        if (!pressed || pointers != 1 || !nowX.isFinite() || !nowY.isFinite() ||
            (nowX - x) * (nowX - x) + (nowY - y) * (nowY - y) > slop * slop) valid = false
        return valid
    }

    fun ready(now: Long): Boolean = valid && now >= started && now - started >= GalleryCardOrder.HOLD_MILLIS
}

class GalleryCardOrderStore(private val preferences: SharedPreferences) {
    constructor(context: Context, target: WallpaperTarget) : this(
        context.applicationContext.getSharedPreferences("gallery_card_order_${target.name}", Context.MODE_PRIVATE))

    fun load(): List<String> = try {
        val json = JSONArray(preferences.getString("order", "[]"))
        List(json.length()) { json.getString(it) }.distinct()
    } catch (_: Exception) { emptyList() }

    fun save(ids: List<String>) {
        require(ids.distinct().size == ids.size)
        val before = preferences.getString("order", "[]")
        if (!preferences.edit().putString("order", JSONArray(ids).toString()).commit()) {
            // Android commit can update memory even when the disk write fails.
            preferences.edit().putString("order", before).apply()
            error("图库顺序未保存")
        }
    }
}
