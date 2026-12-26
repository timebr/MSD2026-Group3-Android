package com.example.oweowe.notifications

import com.example.oweowe.sync.SyncEvent

interface NotificationPresenter {
    fun show(action: NotificationAction)
    fun showSynced(event: SyncEvent)
}
