package team.bjtuss.bjtuselfservice.kmp

import android.app.Application
import team.bjtuss.bjtuselfservice.kmp.update.AndroidAppUpdateDownloads

class BjtuApplication : Application() {
    val appUpdates by lazy { AndroidAppUpdateDownloads(this) }
}
