package com.fishingapp.backend

import com.fishingapp.backend.alerts.AlertPollingWorker
import com.fishingapp.backend.api.configureHttpApi
import com.fishingapp.backend.notifications.FcmPushGateway
import com.fishingapp.backend.storage.PostgresAlertRepository
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

fun main() {
    val repository = PostgresAlertRepository.fromEnvironment()
    val pushGateway = FcmPushGateway.fromEnvironment()
    val pollingScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    if (System.getenv("FISHINGAPP_ALERT_POLLING_ENABLED").equals("true", ignoreCase = true)) {
        pollingScope.launch {
            AlertPollingWorker(
                repository = repository,
                pushGateway = pushGateway,
                apiKey = System.getenv("USGS_API_KEY"),
            ).runForever()
        }
    }

    val port = System.getenv("PORT")?.toIntOrNull()?.coerceIn(1, 65_535) ?: 8080
    val host = System.getenv("BACKEND_HOST")?.takeIf(String::isNotBlank) ?: "127.0.0.1"
    val server = embeddedServer(Netty, host = host, port = port) {
        configureHttpApi(repository)
    }

    try {
        server.start(wait = true)
    } finally {
        pollingScope.cancel()
        repository.close()
    }
}
