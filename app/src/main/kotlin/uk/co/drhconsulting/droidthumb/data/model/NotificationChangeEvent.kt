package uk.co.drhconsulting.droidthumb.data.model

import uk.co.drhconsulting.droidthumb.services.notifications.NotificationData

data class NotificationChangeEvent(
    val eventType: NotificationChangeType,
    val notification: NotificationData,
)

enum class NotificationChangeType {
    POSTED,
    REMOVED,
}
