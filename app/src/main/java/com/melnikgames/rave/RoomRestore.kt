package com.melnikgames.rave
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Parcel
import android.util.Base64
object RoomRestore {
    const val EXTRA_RESTORE = "rave_restore_flag"
    private const val PREFS = "rave_restore"
    private const val KEY_DATA = "extras"
    private const val KEY_TS = "ts"
    private const val MAX_AGE_MS = 24L * 60L * 60L * 1000L
    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun save(ctx: Context, src: Intent) {
        try {
            val ex = src.extras ?: return
            val copy = Bundle(ex)
            copy.remove(EXTRA_RESTORE)
            val p = Parcel.obtain()
            try {
                p.writeBundle(copy)
                val s = Base64.encodeToString(p.marshall(), Base64.NO_WRAP)
                prefs(ctx).edit()
                    .putString(KEY_DATA, s)
                    .putLong(KEY_TS, System.currentTimeMillis())
                    .apply()
            } finally {
                p.recycle()
            }
        } catch (e: Exception) {
        }
    }
    fun clear(ctx: Context) {
        try {
            prefs(ctx).edit().clear().apply()
        } catch (e: Exception) {
        }
    }
    @Suppress("DEPRECATION")
    fun restoreIfNeeded(activity: Activity, savedInstanceState: Bundle?): Boolean {
        if (savedInstanceState != null) return false
        val launch = activity.intent
        if (launch != null && launch.action != Intent.ACTION_MAIN) return false
        val sp = prefs(activity)
        val s = sp.getString(KEY_DATA, null) ?: return false
        val ts = sp.getLong(KEY_TS, 0L)
        if (System.currentTimeMillis() - ts > MAX_AGE_MS) {
            clear(activity)
            return false
        }
        val p = Parcel.obtain()
        try {
            val bytes = Base64.decode(s, Base64.NO_WRAP)
            p.unmarshall(bytes, 0, bytes.size)
            p.setDataPosition(0)
            val bundle = p.readBundle(RoomRestore::class.java.classLoader)
            if (bundle == null) {
                clear(activity)
                return false
            }
            val i = Intent(activity, WatchActivity::class.java)
            i.putExtras(bundle)
            i.putExtra(EXTRA_RESTORE, true)
            activity.startActivity(i)
            activity.overridePendingTransition(0, 0)
            return true
        } catch (e: Exception) {
            clear(activity)
            return false
        } finally {
            p.recycle()
        }
    }
}
