package com.supermacaw.example

import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.supermacaw.sdk.Receipt
import com.supermacaw.sdk.SuperMacaw
import com.supermacaw.sdk.SuperMacawException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.launch

/** Test mode only. No real account or payment details are needed. */
class MainActivity : ComponentActivity() {
    private val consent = AtomicBoolean(false)
    private lateinit var status: TextView
    private val client by lazy {
        SuperMacaw(applicationContext, BuildConfig.APP_KEY, BuildConfig.LINK_HOST, test = true) { consent.get() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 120, 48, 72)
        }
        setContentView(ScrollView(this).apply { addView(content, MATCH_PARENT, WRAP_CONTENT) })
        content.addView(TextView(this).apply {
            text = "SuperMacaw\nReferral test"
            textSize = 30f
        })
        status = TextView(this).apply {
            textSize = 17f
            text = if (BuildConfig.APP_KEY.isEmpty()) "Set sampleAppKey and rebuild. See the example guide."
                else "Open a test link, then allow attribution to inspect this launch."
        }
        content.addView(status)
        if (BuildConfig.APP_KEY.isEmpty()) return

        content.addView(CheckBox(this).apply {
            text = "Allow test attribution for this session"
            setOnCheckedChangeListener { _, checked ->
                consent.set(checked)
                if (checked) show { client.start(intent) } else status.text = "Tracking paused."
            }
        })
        val code = EditText(this).apply { hint = "Test referral code" }
        content.addView(code)
        fun action(label: String, request: suspend () -> Receipt) {
            content.addView(Button(this).apply {
                text = label
                setOnClickListener { show(request) }
            })
        }
        action("Apply test referral") { client.redeem(code.text.toString()) }
        action("Observe test sign-in") { client.identify("example_customer") }
        action("Observe test signup") { client.signup("example_customer") }
        action("Complete tutorial") { client.track("completed_tutorial") }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (consent.get()) show { client.handleIntent(intent) }
    }

    private fun show(request: suspend () -> Receipt?) {
        if (!consent.get()) {
            status.text = "Allow test attribution first."
            return
        }
        lifecycleScope.launch {
            status.text = "Checking…"
            try {
                val receipt = request()
                if (consent.get()) status.text = when {
                    receipt == null -> "This route belongs to another feature."
                    receipt.attributed -> "Matched. Continue with server verification."
                    else -> "Unmatched. Try an explicit test code."
                }
            } catch (error: SuperMacawException) {
                if (consent.get()) status.text = error.message
            }
        }
    }
}
