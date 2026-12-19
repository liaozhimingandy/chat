package com.aim.core.common

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Bridge implemented by CallRepository so notification actions can act on real SDK calls. */
interface CallActionHandler {
    suspend fun acceptFromNotification(accountID: String, callID: String, groupCall: Boolean): Boolean
    suspend fun rejectFromNotification(accountID: String, callID: String, groupCall: Boolean): Boolean
    suspend fun endFromNotification(accountID: String, callID: String, groupCall: Boolean): Boolean
}

object CallActionBridge {
    @Volatile
    var handler: CallActionHandler? = null
}

/** Handles reject / hang-up notification actions in the background without faking SDK state. */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != ACTION_REJECT_CALL && action != ACTION_END_CALL) return
        val accountID = intent.getStringExtra(EXTRA_ACCOUNT_ID).orEmpty()
        val callID = intent.getStringExtra(EXTRA_CALL_ID).orEmpty()
        val groupCall = intent.getBooleanExtra(EXTRA_GROUP_CALL, false)
        if (callID.isBlank()) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val handler = CallActionBridge.handler
                val handled = if (action == ACTION_REJECT_CALL) {
                    handler?.rejectFromNotification(accountID, callID, groupCall) ?: false
                } else {
                    handler?.endFromNotification(accountID, callID, groupCall) ?: false
                }
                if (action == ACTION_REJECT_CALL) {
                    // Remove the ringing notification even when the call was already stale/cancelled.
                    runCatching {
                        context.getSystemService(android.app.NotificationManager::class.java)
                            ?.cancel(accountID, CALL_NOTIFICATION_ID)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_ACCEPT_CALL = "com.aim.core.common.action.ACCEPT_CALL"
        const val ACTION_REJECT_CALL = "com.aim.core.common.action.REJECT_CALL"
        const val ACTION_END_CALL = "com.aim.core.common.action.END_CALL"
        const val EXTRA_ACCOUNT_ID = "aim_account_id"
        const val EXTRA_CALL_ID = "aim_call_id"
        const val EXTRA_GROUP_CALL = "aim_group_call"
        const val EXTRA_OPEN_CALL = "openCall"
        private const val CALL_NOTIFICATION_ID = 2001
    }
}