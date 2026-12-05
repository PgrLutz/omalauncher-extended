package dev.omalauncher.system

import android.app.Activity
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import android.util.Log
import java.net.URLEncoder

object SearchIntents {
    private const val TAG = "search"
    private const val GOOGLE_PKG = "com.google.android.googlequicksearchbox"
    private const val ACTION_TEXT_ASSIST = "$GOOGLE_PKG.TEXT_ASSIST"
    private const val ACTION_GOOGLE_SEARCH = "$GOOGLE_PKG.GOOGLE_SEARCH"
    private const val CATEGORY_SEARCH_WIDGET = "$GOOGLE_PKG.category.SEARCH_WIDGET"
    private const val ACTION_VOICE_SEARCH = "$GOOGLE_PKG.action.CLASSIC_GSA_VOICE_SEARCH"
    private const val ACTION_MUSIC_SEARCH = "$GOOGLE_PKG.MUSIC_SEARCH"
    private const val LENS_MAIN = "com.google.android.apps.lens.MainActivity"
    private const val REQUEST_LENS = 0x4c45

    fun open(
        context: Context,
        provider: String,
        query: String = "",
    ): Boolean {
        val q = query.trim()
        return when (provider) {
            "qsb" -> if (q.isNotEmpty()) openGoogleSearch(context, q) else openGoogleQsb(context)
            "voice" -> openGoogleVoice(context)
            "song" -> openSongSearch(context)
            "lens" -> openGoogleLens(context)
            "ai" -> openGoogleAi(context, q)
            "google" -> openGoogleSearch(context, q)
            "ddg" -> openEncoded(context, if (q.isEmpty()) "https://duckduckgo.com/" else "https://duckduckgo.com/?q=", q)
            "wiki" -> openEncoded(context, if (q.isEmpty()) "https://en.wikipedia.org/" else "https://en.wikipedia.org/w/index.php?search=", q)
            "yt" -> openEncoded(context, if (q.isEmpty()) "https://www.youtube.com/" else "https://www.youtube.com/results?search_query=", q)
            "play" -> openEncoded(context, if (q.isEmpty()) "https://play.google.com/store" else "https://play.google.com/store/search?c=apps&q=", q)
            "github" -> openEncoded(context, if (q.isEmpty()) "https://github.com/" else "https://github.com/search?q=", q)
            "maps" -> openEncoded(context, if (q.isEmpty()) "https://maps.google.com/" else "https://www.google.com/maps/search/?api=1&query=", q)
            "web" -> openWeb(context, q)
            else -> false
        }
    }

    fun openGoogleQsb(context: Context): Boolean =
        tryStart(
            context,
            Intent(SearchManager.INTENT_ACTION_GLOBAL_SEARCH).addCategory(CATEGORY_SEARCH_WIDGET).setPackage(GOOGLE_PKG),
            Intent(ACTION_TEXT_ASSIST).addCategory(CATEGORY_SEARCH_WIDGET).setPackage(GOOGLE_PKG),
            Intent(ACTION_TEXT_ASSIST).addCategory(CATEGORY_SEARCH_WIDGET),
            Intent().setClassName(GOOGLE_PKG, "$GOOGLE_PKG.SearchActivity"),
            Intent(Intent.ACTION_WEB_SEARCH).setPackage(GOOGLE_PKG),
            Intent(Intent.ACTION_WEB_SEARCH),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/")),
        )

    fun openGoogleVoice(context: Context): Boolean =
        tryStart(
            context,
            Intent(ACTION_VOICE_SEARCH).addCategory(CATEGORY_SEARCH_WIDGET).setPackage(GOOGLE_PKG),
            Intent(ACTION_VOICE_SEARCH).setPackage(GOOGLE_PKG),
            Intent(RecognizerIntent.ACTION_WEB_SEARCH).setPackage(GOOGLE_PKG),
            Intent(RecognizerIntent.ACTION_VOICE_SEARCH_HANDS_FREE),
            Intent(RecognizerIntent.ACTION_WEB_SEARCH),
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            ),
        )

    fun openSongSearch(context: Context): Boolean =
        tryStart(
            context,
            Intent(ACTION_MUSIC_SEARCH).setPackage(GOOGLE_PKG),
            Intent(ACTION_MUSIC_SEARCH),
        ) || openGoogleVoice(context)

    fun openGoogleLens(context: Context): Boolean {
        val activity = findActivity(context)
        if (activity != null &&
            tryStartForResult(
                activity,
                Intent(Intent.ACTION_VIEW, Uri.parse("google://lens")).setPackage(GOOGLE_PKG),
                Intent(Intent.ACTION_VIEW, Uri.parse("google://lens")),
                Intent().setClassName(GOOGLE_PKG, LENS_MAIN),
            )
        ) {
            return true
        }
        return tryStart(
            context,
            Intent(Intent.ACTION_MAIN).setPackage("com.google.ar.lens"),
            Intent(Intent.ACTION_VIEW, Uri.parse("google://lens")).setPackage(GOOGLE_PKG),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://lens.google.com/")),
        )
    }

    fun openGoogleAi(
        context: Context,
        query: String = "",
    ): Boolean {
        val enc = encode(query)
        val appUrl = if (enc.isEmpty()) "https://www.google.com/gasearch?udm=50" else "https://www.google.com/gasearch?udm=50&q=$enc"
        val webUrl = if (enc.isEmpty()) "https://www.google.com/search?udm=50" else "https://www.google.com/search?udm=50&q=$enc"
        return tryStart(
            context,
            Intent(Intent.ACTION_VIEW, Uri.parse(appUrl)).setPackage(GOOGLE_PKG),
            Intent(Intent.ACTION_VIEW, Uri.parse(webUrl)),
        )
    }

    fun openGoogleSearch(
        context: Context,
        query: String,
    ): Boolean {
        val enc = encode(query)
        if (enc.isEmpty()) return openGoogleQsb(context)
        return tryStart(
            context,
            Intent(Intent.ACTION_WEB_SEARCH).setPackage(GOOGLE_PKG).putExtra(SearchManager.QUERY, query),
            Intent(ACTION_GOOGLE_SEARCH).setPackage(GOOGLE_PKG).putExtra(SearchManager.QUERY, query),
            Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$enc")),
        )
    }

    private fun openWeb(
        context: Context,
        query: String,
    ): Boolean {
        if (query.isEmpty()) return openGoogleQsb(context)
        val target = if (query.startsWith("http://") || query.startsWith("https://")) query else "https://$query"
        return context.openUrl(target)
    }

    private fun openEncoded(
        context: Context,
        prefix: String,
        query: String,
    ): Boolean = context.openUrl(if (query.isEmpty()) prefix else prefix + encode(query))

    private fun encode(text: String): String =
        if (text.isEmpty()) "" else URLEncoder.encode(text, Charsets.UTF_8.name())

    private fun findActivity(context: Context): Activity? {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun tryStartForResult(
        activity: Activity,
        vararg intents: Intent,
    ): Boolean {
        for (intent in intents) {
            try {
                activity.startActivityForResult(intent, REQUEST_LENS)
                return true
            } catch (_: ActivityNotFoundException) {
                continue
            } catch (e: RuntimeException) {
                Log.w(TAG, "intent ${intent.action} for result failed: ${e.message}")
            }
        }
        return false
    }

    private fun tryStart(
        context: Context,
        vararg intents: Intent,
    ): Boolean {
        for (intent in intents) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (_: ActivityNotFoundException) {
                continue
            } catch (e: RuntimeException) {
                Log.w(TAG, "intent ${intent.action} failed: ${e.message}")
            }
        }
        return false
    }
}
