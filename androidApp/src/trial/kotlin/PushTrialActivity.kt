package im.savy.app

import android.app.Activity
import android.os.Bundle
import im.savy.app.push.Push

/** In the build `trial` alone, which is otherwise what people get: `am start -n im.savy.app/.PushTrialActivity --es company <address> --es key <VAPID>` asks for a push address. */
class PushTrialActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val company = intent.getStringExtra("company"); val key = intent.getStringExtra("key")
        if (company != null && key != null) Push.register(applicationContext, company, key)
        finish()
    }
}
