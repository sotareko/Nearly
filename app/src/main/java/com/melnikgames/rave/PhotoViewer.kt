package com.melnikgames.rave

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import coil.load
import coil.size.Size

/** Просмотр фото на весь экран с зумом. Грузит по ссылке (url, при сбое — alt) или показывает bitmap. */
object PhotoViewer {

    fun show(ctx: Context, url: String?, alt: String?, bmp: Bitmap?, placeholder: Drawable?) {
        val dlg = Dialog(ctx, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val d = ctx.resources.displayMetrics.density

        val root = FrameLayout(ctx)
        root.setBackgroundColor(Color.BLACK)

        val zoom = ZoomImageView(ctx)
        root.addView(zoom, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val close = ImageView(ctx)
        close.setImageResource(R.drawable.ic_close)
        close.setBackgroundResource(R.drawable.bg_scrim_circle)
        close.contentDescription = "Закрыть"
        val pad = (10 * d).toInt()
        close.setPadding(pad, pad, pad, pad)
        val lp = FrameLayout.LayoutParams((44 * d).toInt(), (44 * d).toInt(), Gravity.TOP or Gravity.END)
        lp.setMargins(0, (28 * d).toInt(), (16 * d).toInt(), 0)
        root.addView(close, lp)

        close.setOnClickListener { dlg.dismiss() }
        zoom.onSingleTap = { if (!zoom.isZoomed()) dlg.dismiss() }

        if (bmp != null) {
            zoom.setImageDrawable(BitmapDrawable(ctx.resources, bmp))
        } else if (url != null) {
            val ph = placeholder?.constantState?.newDrawable()?.mutate()
            if (ph != null) zoom.setImageDrawable(ph)
            zoom.load(url) {
                size(Size.ORIGINAL)
                listener(onError = { _, _ ->
                    if (alt != null && alt != url) zoom.load(alt) { size(Size.ORIGINAL) }
                })
            }
        }

        dlg.setContentView(root)
        root.alpha = 0f
        dlg.show()
        root.animate().alpha(1f).setDuration(160).start()
    }
}
