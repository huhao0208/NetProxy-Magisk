package com.fanjv.netproxy.feature.dashboard.presentation

import com.fanjv.netproxy.core.module.ModuleAvailability
import com.fanjv.netproxy.core.module.ModuleConnectionState
import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogDashboardStateTest {
    @Test
    fun `start and stop operations expose distinct service transitions`() {
        val starting = CatalogDashboardUiState(serviceState = "stopped", operation = "start")
        val stopping = CatalogDashboardUiState(serviceState = "ready", operation = "stop")

        assertEquals(true, starting.isStarting)
        assertEquals(false, starting.isStopping)
        assertEquals(false, stopping.isStarting)
        assertEquals(true, stopping.isStopping)
        assertEquals(false, starting.isReady)
        assertEquals(false, stopping.isReady)
    }

    @Test
    fun `mode operation keeps ready service status`() {
        val state = CatalogDashboardUiState(serviceState = "ready", operation = "mode")

        assertEquals(false, state.isStarting)
        assertEquals(false, state.isStopping)
        assertEquals(true, state.isServiceControlBusy)
        assertEquals(true, state.isReady)
    }

    @Test
    fun `refresh mode and service operations invalidate in-flight dashboard snapshots`() {
        assertEquals(false, shouldApplyDashboardSnapshot(1, 2, ""))
        assertEquals(false, shouldApplyDashboardSnapshot(2, 2, "stop"))
        assertEquals(false, shouldApplyDashboardSnapshot(2, 2, "start"))
        assertEquals(false, shouldApplyDashboardSnapshot(2, 2, "mode"))
        assertEquals(true, shouldApplyDashboardSnapshot(2, 2, ""))
    }

    @Test
    fun `initial dashboard state stays in loading until connection and snapshot are known`() {
        assertEquals(true, CatalogDashboardUiState().isInitializing)
        assertEquals(true, CatalogDashboardUiState(loading = false, connection = null).isInitializing)
        assertEquals(
            true,
            CatalogDashboardUiState(
                connection = ModuleAvailability(ModuleConnectionState.READY),
                loading = true,
                serviceStatusKnown = false,
            ).isInitializing,
        )
        assertEquals(
            false,
            CatalogDashboardUiState(
                connection = ModuleAvailability(ModuleConnectionState.READY),
                loading = false,
                serviceStatusKnown = true,
            ).isInitializing,
        )
        assertEquals(
            false,
            CatalogDashboardUiState(
                connection = ModuleAvailability(ModuleConnectionState.UNAVAILABLE),
                loading = false,
            ).isInitializing,
        )
    }

}
