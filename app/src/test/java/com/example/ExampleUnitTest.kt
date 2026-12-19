package com.example

import com.example.core.model.ConnectionStatus
import com.example.core.model.DeviceMode
import com.example.core.model.UserRole
import com.example.ui.viewmodel.PosMawarViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun `viewmodel initializes Posyandu Mawar Indah identity and demo summaries`() {
        val viewModel = PosMawarViewModel()
        val state = viewModel.uiState.value

        assertEquals("Posyandu Mawar Indah", state.profile.institutionName)
        assertEquals("RW 04, Kelurahan Manyaran", state.profile.regionName)
        assertEquals(5, state.participantSummaries.size)
        assertEquals(6, state.dashboardMenus.size)
        assertEquals(10, state.profile.protectionPrinciples.size)
        assertEquals(DeviceMode.UNCONFIGURED, state.selectedDeviceMode)
        assertEquals(ConnectionStatus.STANDBY_LOCAL, state.connectionStatus)
        assertTrue(state.connectionStatus.isDemoSimulated)
    }

    @Test
    fun `selecting Host and Client mode updates connection preview status`() {
        val viewModel = PosMawarViewModel()

        viewModel.selectDeviceMode(DeviceMode.HOST)
        assertEquals(DeviceMode.HOST, viewModel.uiState.value.selectedDeviceMode)
        assertEquals(ConnectionStatus.HOST_DEMO_READY, viewModel.uiState.value.connectionStatus)

        viewModel.selectDeviceMode(DeviceMode.CLIENT)
        assertEquals(DeviceMode.CLIENT, viewModel.uiState.value.selectedDeviceMode)
        assertEquals(ConnectionStatus.CLIENT_DEMO_READY, viewModel.uiState.value.connectionStatus)

        viewModel.selectPreviewRole(UserRole.KETUA_POSYANDU)
        assertEquals(UserRole.KETUA_POSYANDU, viewModel.uiState.value.previewRole)
    }
}
