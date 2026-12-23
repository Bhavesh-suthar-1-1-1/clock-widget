package com.app.dialclock

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import java.util.Calendar

/**
 * v3.11: the Nothing dial's widget is swipeable — an AdapterViewFlipper
 * with six faces, one per face of the dial. The factory renders each face
 * as a bitmap with DialRenderer (the same code as the in-app previews),
 * so the widget faces ARE the preview faces. A fling on the widget flips
 * to the next face; a tap opens the app, never changes the face. The
 * provider only re-applies the start face when the chosen face changes,
 * so a swipe is never snapped back by a re-render.
 */
class NothingWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        NothingFactory(applicationContext, intent)

    class NothingFactory(
        private val ctx: Context,
        intent: Intent
    ) : RemoteViewsService.RemoteViewsFactory {
        private val sizePx = intent.getIntExtra("size_px", 480).coerceIn(120, 720)
        private var time = Calendar.getInstance()
        private var settings = DialSettings()

        override fun onCreate() {}

        override fun onDataSetChanged() {
            time = Calendar.getInstance()
            DialWeather.refreshIfStale(ctx)
            settings = DialWeather.enrich(ctx, DialPrefs.settings(ctx))
        }

        override fun onDestroy() {}

        override fun getCount(): Int = 6

        override fun getViewAt(position: Int): RemoteViews? {
            return try {
                val dial = Dials.byId("nothing", DialPrefs.customs(ctx)) ?: return null
                val bmp = DialRenderer.render(dial, sizePx, time, settings.copy(nothingFace = position))
                val views = RemoteViews(ctx.packageName, R.layout.widget_nothing_item)
                views.setImageViewBitmap(R.id.nothing_face_image, bmp)
                val openIntent = Intent(ctx, MainActivity::class.java)
                val pi = PendingIntent.getActivity(
                    ctx, 1003, openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.nothing_face_image, pi)
                views
            } catch (_: Exception) {
                null
            }
        }

        override fun getLoadingView(): RemoteViews? = null

        override fun getViewTypeCount(): Int = 1

        override fun getItemId(position: Int): Long = position.toLong()

        override fun hasStableIds(): Boolean = true
    }
}
