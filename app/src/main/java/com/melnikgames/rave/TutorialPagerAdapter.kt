package com.melnikgames.rave
import android.animation.ObjectAnimator
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
class TutorialPagerAdapter(
    private val icons: Array<String>,
    private val titles: Array<String>,
    private val texts: Array<String>
) : RecyclerView.Adapter<TutorialPagerAdapter.VH>() {
    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val card: View = v.findViewById(R.id.stepCard)
        val iconWrap: View = v.findViewById(R.id.stepIconWrap)
        val iconBox: View = v.findViewById(R.id.stepIconBox)
        val ringOuter: View = v.findViewById(R.id.ringOuter)
        val ringInner: View = v.findViewById(R.id.ringInner)
        val icon: TextView = v.findViewById(R.id.stepIcon)
        val title: TextView = v.findViewById(R.id.stepTitle)
        val text: TextView = v.findViewById(R.id.stepText)
        val badge: TextView = v.findViewById(R.id.stepBadge)
        val anims = ArrayList<ObjectAnimator>()
    }
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_tutorial_step, parent, false)
        return VH(v)
    }
    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.icon.text = icons[position]
        holder.title.text = titles[position]
        holder.text.text = texts[position]
        holder.badge.text = holder.itemView.context.getString(R.string.tutorial_step_fmt, position + 1, itemCount)
    }
    override fun onViewAttachedToWindow(holder: VH) {
        super.onViewAttachedToWindow(holder)
        if (holder.anims.isNotEmpty()) return
        val d = holder.itemView.resources.displayMetrics.density
        val a1 = ObjectAnimator.ofFloat(holder.ringOuter, View.ROTATION, 0f, 360f)
        a1.duration = 3600
        a1.interpolator = LinearInterpolator()
        a1.repeatCount = ObjectAnimator.INFINITE
        a1.repeatMode = ObjectAnimator.RESTART
        val a2 = ObjectAnimator.ofFloat(holder.ringInner, View.ROTATION, 360f, 0f)
        a2.duration = 5400
        a2.interpolator = LinearInterpolator()
        a2.repeatCount = ObjectAnimator.INFINITE
        a2.repeatMode = ObjectAnimator.RESTART
        val a3 = ObjectAnimator.ofFloat(holder.icon, View.TRANSLATION_Y, 0f, -7f * d)
        a3.duration = 1500
        a3.interpolator = AccelerateDecelerateInterpolator()
        a3.repeatCount = ObjectAnimator.INFINITE
        a3.repeatMode = ObjectAnimator.REVERSE
        val a4 = ObjectAnimator.ofPropertyValuesHolder(
            holder.iconBox,
            android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.06f),
            android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.06f)
        )
        a4.duration = 1800
        a4.interpolator = AccelerateDecelerateInterpolator()
        a4.repeatCount = ObjectAnimator.INFINITE
        a4.repeatMode = ObjectAnimator.REVERSE
        for (a in listOf(a1, a2, a3, a4)) {
            a.start()
            holder.anims.add(a)
        }
    }
    override fun onViewDetachedFromWindow(holder: VH) {
        super.onViewDetachedFromWindow(holder)
        for (a in holder.anims) a.cancel()
        holder.anims.clear()
        holder.ringOuter.rotation = 0f
        holder.ringInner.rotation = 0f
        holder.icon.translationY = 0f
        holder.iconBox.scaleX = 1f
        holder.iconBox.scaleY = 1f
    }
    override fun getItemCount(): Int = minOf(icons.size, minOf(titles.size, texts.size))
}
