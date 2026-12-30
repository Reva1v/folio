package app.folio.exact.edit

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Gate C5: opening it runs [EditGate], then it goes to the background by itself for five minutes. Opened again after
 * that, it finishes the check. Touches only its own copies of documents.
 */
class EditGateActivity : Activity() {
    private val scope = MainScope()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val text = TextView(this).apply {
            textSize = 14f
            setPadding(32, 32, 32, 32)
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply {
            addView(text)
            setOnApplyWindowInsetsListener { view: View, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        setContentView(scroll)
        scope.launch { EditGate.report.collect { text.text = it } }
        // `am start … --ez order true` runs only the check of the order.
        val orderOnly = intent.getBooleanExtra("order", false)
        EditGate.start(applicationContext, orderOnly)
        scope.launch {
            EditGate.away.first { it }
            EditGate.away.value = false
            moveTaskToBack(true)
        }
    }

    override fun onResume() {
        super.onResume()
        scope.launch(Dispatchers.Default) { EditGate.checkBackground() }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
