package jp.nuits.echomuse.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.view.accessibility.AccessibilityEvent

/**
 * 画面オフ専用のユーザー補助サービス。
 *
 * Echo Show 5 には電源ボタンがなく、ミュートボタンは WAKEUP に付け替えてあるため、
 * 端末の前で画面を消す手段がなかった。待機画面の電源ボタンから
 * GLOBAL_ACTION_LOCK_SCREEN を呼んでロック／消灯する。
 * 画面の内容は読まない（canRetrieveWindowContent=false）。
 */
class ScreenOffAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile
        private var instance: ScreenOffAccessibilityService? = null

        /** サービスが有効化されて接続済みかどうか。 */
        fun isConnected(): Boolean = instance != null

        /** サービスが有効化されていてロックできた場合だけ true。 */
        fun lockScreen(): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
            val service = instance ?: return false
            return service.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        }
    }
}
