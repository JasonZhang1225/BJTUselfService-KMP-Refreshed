package team.bjtuss.bjtuselfservice.kmp.update

import team.bjtuss.bjtuselfservice.kmp.BjtuApplication

// Keep application-loader classes free of references into the replaceable app dex.
internal val BjtuApplication.appUpdates: AndroidAppUpdateDownloads
    get() = synchronized(this) {
        updates as? AndroidAppUpdateDownloads ?: AndroidAppUpdateDownloads(this).also { updates = it }
    }
