package com.vyro.app

/**
 * Second independent foreground-service slot.
 * It has its own poll loop, OkHttp client, notification and persisted status.
 */
class BotServiceSecondary : BotService() {
    override val serviceSlot: Int = 1
}
