package app.readshelf

import android.app.Application
import app.readshelf.data.sync.SyncWorker

class ReadShelfApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SyncWorker.schedule(this)
    }
}
