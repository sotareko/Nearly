package com.melnikgames.rave
import android.graphics.Typeface
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.RecyclerView
import com.melnikgames.rave.databinding.ItemRecentBinding
class RecentAdapter(
    private val onClick: (VideoInfo, View) -> Unit,
    private val onLongClick: (VideoInfo) -> Unit = {}
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    companion object {
        private const val INITIAL_COUNT = 3
        private const val TYPE_VIDEO = 0
        private const val TYPE_MORE = 1
    }
    private var items: List<VideoInfo> = emptyList()
    private var expanded = false
    fun submit(list: List<VideoInfo>) {
        items = list
        if (list.size <= INITIAL_COUNT) expanded = false
        notifyDataSetChanged()
    }
    private fun hasMore(): Boolean = !expanded && items.size > INITIAL_COUNT
    private fun shownVideos(): Int = if (expanded) items.size else minOf(items.size, INITIAL_COUNT)
    class VH(val b: ItemRecentBinding) : RecyclerView.ViewHolder(b.root)
    class MoreVH(val tv: TextView) : RecyclerView.ViewHolder(tv)
    override fun getItemViewType(position: Int): Int =
        if (position < shownVideos()) TYPE_VIDEO else TYPE_MORE
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        if (viewType == TYPE_MORE) {
            val ctx = parent.context
            val d = ctx.resources.displayMetrics.density
            val tv = TextView(ctx).apply {
                gravity = Gravity.CENTER
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(ctx, R.color.nm_accent))
                val tvOut = android.util.TypedValue()
                if (ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tvOut, true)) {
                    setBackgroundResource(tvOut.resourceId)
                }
                isClickable = true
                isFocusable = true
                val p = (14 * d).toInt()
                setPadding(p, p, p, p)
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            return MoreVH(tv)
        }
        return VH(ItemRecentBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    }
    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (holder is MoreVH) {
            holder.tv.text = "Показать ещё (" + (items.size - INITIAL_COUNT) + ")"
            holder.tv.setOnClickListener {
                if (expanded) return@setOnClickListener
                expanded = true
                notifyItemRemoved(INITIAL_COUNT)
                notifyItemRangeInserted(INITIAL_COUNT, items.size - INITIAL_COUNT)
            }
            return
        }
        val h = holder as VH
        val v = items[position]
        h.b.txtName.text = v.name
        h.b.txtInfo.text = Util.formatTime(v.durationMs) + " · " + Util.formatSize(v.size)
        h.b.txtCloud.visibility = if (v.cloud) View.VISIBLE else View.GONE
        Thumbs.load(h.itemView.context, v.uri, h.b.imgThumb)
        ViewCompat.setTransitionName(h.b.cardRecent, "video_" + v.hash)
        h.b.cardRecent.setOnClickListener { onClick(v, h.b.cardRecent) }
        h.b.cardRecent.setOnLongClickListener {
            onLongClick(v)
            true
        }
    }
    override fun getItemCount(): Int = shownVideos() + if (hasMore()) 1 else 0
}
