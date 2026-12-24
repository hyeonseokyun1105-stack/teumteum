package app.teumteum

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        SyncJob.schedule(this)
    }
}

/** 휴대폰을 다시 켜거나 앱을 업데이트한 뒤에 화면 감지를 다시 시작한다. */
class StartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = ScreenService.refresh(context)
}
