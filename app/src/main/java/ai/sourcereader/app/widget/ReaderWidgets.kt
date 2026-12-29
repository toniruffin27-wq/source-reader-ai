package ai.sourcereader.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import ai.sourcereader.app.MainActivity
import ai.sourcereader.app.R
import ai.sourcereader.app.data.ReaderStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class WidgetEvent(
    val action: String,
    val docId: String? = null,
    val nonce: Long = System.nanoTime(),
)

/**
 * Shared state for the four home screen widgets.
 * The app writes playback state here and the widgets read it on update.
 */
object ReaderWidgets {
    const val ACTION_PREFIX = "ai.sourcereader.app.widget."
    const val ACTION_PASTE = ACTION_PREFIX + "PASTE"
    const val ACTION_CONTINUE = ACTION_PREFIX + "CONTINUE"
    const val ACTION_OPEN = ACTION_PREFIX + "OPEN"
    const val ACTION_TOGGLE = ACTION_PREFIX + "TOGGLE"
    const val ACTION_NEXT = ACTION_PREFIX + "NEXT"
    const val ACTION_PREV = ACTION_PREFIX + "PREV"
    const val ACTION_STOP = ACTION_PREFIX + "STOP"
    const val EXTRA_DOC_ID = "doc_id"

    private const val PREFS = "reader-widget"
    private const val KEY_DOC_ID = "doc_id"
    private const val KEY_TITLE = "title"
    private const val KEY_DETAIL = "detail"
    private const val KEY_PLAYING = "playing"

    private val events = MutableStateFlow<WidgetEvent?>(null)
    val actions: StateFlow<WidgetEvent?> = events.asStateFlow()

    fun dispatchWidgetIntent(intent: Intent?) {
        val action = intent?.action ?: return
        if (!action.startsWith(ACTION_PREFIX)) return
        events.value = WidgetEvent(action, intent.getStringExtra(EXTRA_DOC_ID))
        intent.action = null
    }

    fun saveState(
        context: Context,
        docId: String?,
        title: String,
        detail: String,
        isPlaying: Boolean,
    ) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_DOC_ID, docId.orEmpty())
            .putString(KEY_TITLE, title)
            .putString(KEY_DETAIL, detail)
            .putBoolean(KEY_PLAYING, isPlaying)
            .apply()
        refreshAll(context)
    }

    fun refreshAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        for (provider in listOf(
            ContinueWidgetProvider::class.java,
            PasteWidgetProvider::class.java,
            PlaybackWidgetProvider::class.java,
            ShelfWidgetProvider::class.java,
        )) {
            val ids = manager.getAppWidgetIds(ComponentName(context, provider))
            if (ids.isEmpty()) continue
            when (provider) {
                ContinueWidgetProvider::class.java -> renderContinue(context, manager, ids)
                PasteWidgetProvider::class.java -> renderPaste(context, manager, ids)
                PlaybackWidgetProvider::class.java -> renderPlayback(context, manager, ids)
                else -> renderShelf(context, manager, ids)
            }
        }
    }

}

private fun sharedPrefs(context: Context) = context.getSharedPreferences("reader-widget", Context.MODE_PRIVATE)

internal fun renderContinue(context: Context, manager: AppWidgetManager, ids: IntArray) {
    val prefs = sharedPrefs(context)
    val title = prefs.getString("title", "").orEmpty().ifBlank { context.getString(R.string.widget_default_title) }
    val docId = prefs.getString("doc_id", "").orEmpty().takeIf(String::isNotBlank)
    val detail = prefs.getString("detail", "").orEmpty().ifBlank {
        context.getString(R.string.widget_continue_hint)
    }
    ids.forEach { id ->
        val views = RemoteViews(context.packageName, R.layout.widget_continue)
        views.setTextViewText(R.id.widget_title, title)
        views.setTextViewText(R.id.widget_detail, detail)
        views.setOnClickPendingIntent(R.id.widget_root, actionIntent(context, id * 100 + 1, ReaderWidgets.ACTION_CONTINUE, docId))
        manager.updateAppWidget(id, views)
    }
}

internal fun renderPaste(context: Context, manager: AppWidgetManager, ids: IntArray) {
    ids.forEach { id ->
        val views = RemoteViews(context.packageName, R.layout.widget_paste)
        views.setOnClickPendingIntent(R.id.widget_root, actionIntent(context, id * 100 + 21, ReaderWidgets.ACTION_PASTE))
        manager.updateAppWidget(id, views)
    }
}

internal fun renderPlayback(context: Context, manager: AppWidgetManager, ids: IntArray) {
    val prefs = sharedPrefs(context)
    val title = prefs.getString("title", "").orEmpty().ifBlank { context.getString(R.string.widget_default_title) }
    val detail = prefs.getString("detail", "").orEmpty().ifBlank { context.getString(R.string.widget_playback_idle) }
    val playing = prefs.getBoolean("playing", false)
    val docId = prefs.getString("doc_id", "").orEmpty().takeIf(String::isNotBlank)
    ids.forEach { id ->
        val views = RemoteViews(context.packageName, R.layout.widget_playback)
        views.setTextViewText(R.id.widget_title, title)
        views.setTextViewText(R.id.widget_detail, detail)
        views.setTextViewText(
            R.id.btn_play_pause,
            context.getString(if (playing) R.string.widget_pause else R.string.widget_play),
        )
        views.setOnClickPendingIntent(R.id.widget_title, actionIntent(context, id * 100 + 10, ReaderWidgets.ACTION_CONTINUE, docId))
        views.setOnClickPendingIntent(R.id.btn_play_pause, actionIntent(context, id * 100 + 11, ReaderWidgets.ACTION_TOGGLE, docId))
        views.setOnClickPendingIntent(R.id.btn_prev, actionIntent(context, id * 100 + 12, ReaderWidgets.ACTION_PREV, docId))
        views.setOnClickPendingIntent(R.id.btn_next, actionIntent(context, id * 100 + 13, ReaderWidgets.ACTION_NEXT, docId))
        views.setOnClickPendingIntent(R.id.btn_stop, actionIntent(context, id * 100 + 14, ReaderWidgets.ACTION_STOP, docId))
        manager.updateAppWidget(id, views)
    }
}

internal fun renderShelf(context: Context, manager: AppWidgetManager, ids: IntArray) {
    val documents = runCatching { ReaderStore(context).all() }.getOrDefault(emptyList()).asReversed().take(3)
    val rows = intArrayOf(R.id.widget_doc_1, R.id.widget_doc_2, R.id.widget_doc_3)
    ids.forEach { id ->
        val views = RemoteViews(context.packageName, R.layout.widget_shelf)
        views.setOnClickPendingIntent(R.id.widget_shelf_header, actionIntent(context, id * 100 + 29, ReaderWidgets.ACTION_OPEN))
        if (documents.isEmpty()) {
            views.setViewVisibility(R.id.widget_empty, View.VISIBLE)
            rows.forEach { row -> views.setViewVisibility(row, View.GONE) }
        } else {
            views.setViewVisibility(R.id.widget_empty, View.GONE)
            rows.forEachIndexed { index, row ->
                val document = documents.getOrNull(index)
                if (document == null) {
                    views.setViewVisibility(row, View.GONE)
                } else {
                    views.setViewVisibility(row, View.VISIBLE)
                    views.setTextViewText(row, document.title)
                    views.setOnClickPendingIntent(
                        row,
                        actionIntent(context, id * 100 + 30 + index, ReaderWidgets.ACTION_OPEN, document.id),
                    )
                }
            }
        }
        manager.updateAppWidget(id, views)
    }
}

class ContinueWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        renderContinue(context, appWidgetManager, appWidgetIds)
    }
}

class PasteWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        renderPaste(context, appWidgetManager, appWidgetIds)
    }
}

class PlaybackWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        renderPlayback(context, appWidgetManager, appWidgetIds)
    }
}

class ShelfWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        renderShelf(context, appWidgetManager, appWidgetIds)
    }
}

private fun actionIntent(context: Context, requestCode: Int, action: String, docId: String? = null): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).apply {
        this.action = action
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (docId != null) putExtra(ReaderWidgets.EXTRA_DOC_ID, docId)
    }
    return PendingIntent.getActivity(
        context,
        requestCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
