package dev.omalauncher

import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AddWidgetActivity : ComponentActivity() {
    private val runtime get() = (application as App).runtime
    private val catalog get() = runtime.appWidgets
    private var id = NO_ID
    private var page = 1
    private var replacing: String? = null
    private var info: AppWidgetProviderInfo? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (application !is App) {
            finish()
            return
        }
        page = intent.getIntExtra(PAGE, 1)
        replacing = intent.getStringExtra(REPLACING)
        @Suppress("DEPRECATION")
        val provider = intent.getParcelableExtra<ComponentName>(PROVIDER)
        info = provider?.let(catalog::provider)
        val target = info
        if (target == null) {
            finish()
            return
        }
        id = savedInstanceState?.getInt(ID, NO_ID) ?: NO_ID
        if (id != NO_ID) return
        val reconfigureId = intent.getIntExtra(RECONFIGURE_ID, NO_ID)
        if (reconfigureId != NO_ID) {
            id = reconfigureId
            if (!catalog.configure(this, id, RECONFIGURE)) finish()
            return
        }
        id = catalog.allocate()
        lifecycleScope.launch {
            val bound = withContext(Dispatchers.IO) { catalog.bind(id, target) }
            if (bound) {
                configure(target)
            } else {
                @Suppress("DEPRECATION")
                startActivityForResult(catalog.bindIntent(id, target), BIND)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(ID, id)
    }

    @Deprecated("Android AppWidgetHost configure API uses startActivityForResult")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == RECONFIGURE) {
            finish()
            return
        }
        val target = info
        if (target == null || id == NO_ID) return finish()
        if (resultCode != RESULT_OK) return cancel()
        when (requestCode) {
            BIND -> configure(target)
            CONFIGURE -> add(target)
        }
    }

    private fun configure(info: AppWidgetProviderInfo) {
        if (!catalog.needsConfiguring(info)) return add(info)
        if (!catalog.configure(this, id, CONFIGURE)) add(info)
    }

    private fun add(info: AppWidgetProviderInfo) {
        val widgets = runtime.widgets
        val item = catalog.item(id, info, page, widgets.layout)
        val old = replacing?.let { key -> widgets.androidWidgets.items.firstOrNull { it.key == key } }
        if (old != null) widgets.androidWidgets.replace(old, item) else widgets.androidWidgets.add(item)
        catalog.updateListening(hasWidgets = widgets.androidWidgets.items.isNotEmpty())
        id = NO_ID
        finish()
    }

    private fun cancel() {
        catalog.delete(id)
        id = NO_ID
        finish()
    }

    companion object {
        private const val PROVIDER = "provider"
        private const val PAGE = "page"
        private const val ID = "id"
        private const val REPLACING = "replacing"
        private const val RECONFIGURE_ID = "reconfigure_id"
        private const val NO_ID = -1
        private const val BIND = 1
        private const val CONFIGURE = 2
        private const val RECONFIGURE = 3

        fun start(
            context: Context,
            provider: ComponentName,
            page: Int,
            replacing: String? = null,
        ) = context.startActivity(
            Intent(context, AddWidgetActivity::class.java)
                .putExtra(PROVIDER, provider)
                .putExtra(PAGE, page)
                .putExtra(REPLACING, replacing)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )

        fun reconfigure(
            context: Context,
            provider: ComponentName,
            id: Int,
        ) = context.startActivity(
            Intent(context, AddWidgetActivity::class.java)
                .putExtra(PROVIDER, provider)
                .putExtra(RECONFIGURE_ID, id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
