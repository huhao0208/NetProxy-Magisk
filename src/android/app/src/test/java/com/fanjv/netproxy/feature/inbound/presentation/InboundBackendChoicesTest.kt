package com.fanjv.netproxy.feature.inbound.presentation

import org.junit.Assert.assertEquals
import org.junit.Test

class InboundBackendChoicesTest {
    @Test fun unsupportedEbpfIsHiddenUnlessCurrentlySelected() {
        assertEquals(listOf("tun"), inboundBackendChoices("tun", false))
        assertEquals(listOf("ebpf", "tun"), inboundBackendChoices("ebpf", false))
        assertEquals(listOf("ebpf", "tun"), inboundBackendChoices("tun", true))
        assertEquals(listOf("ebpf", "tun"), inboundBackendChoices("tun", null))
    }
}
