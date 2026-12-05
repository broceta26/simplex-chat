package chat.simplex.app

import chat.simplex.common.model.RemoteCtrlAddress
import chat.simplex.common.views.remote.isLanLinkAddress
import chat.simplex.common.views.remote.lanLinkAddresses
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// Shapat: the phone links to the computer only over the local Wi-Fi/LAN. "Link a mobile" must never offer
// a Tailscale/CGNAT, VPN, virtual, loopback or link-local address, and Wi-Fi/Ethernet go first.
class SapatLanAddressTest {
  private fun a(address: String, iface: String) = RemoteCtrlAddress(address, iface)

  @Test
  fun privateLanRangesAreKept() {
    assertTrue(isLanLinkAddress(a("192.168.1.23", "Wi-Fi")))
    assertTrue(isLanLinkAddress(a("10.0.0.5", "Ethernet")))
    assertTrue(isLanLinkAddress(a("172.16.4.2", "Ethernet 2")))
    assertTrue(isLanLinkAddress(a("172.31.255.1", "en0")))
  }

  @Test
  fun tailscaleCgnatIsDropped() {
    assertFalse(isLanLinkAddress(a("100.64.0.1", "Ethernet")))
    assertFalse(isLanLinkAddress(a("100.101.4.7", "Tailscale")))
    assertFalse(isLanLinkAddress(a("100.127.255.254", "eth0")))
  }

  @Test
  fun loopbackLinkLocalAndPublicAreDropped() {
    assertFalse(isLanLinkAddress(a("127.0.0.1", "Loopback Pseudo-Interface 1")))
    assertFalse(isLanLinkAddress(a("169.254.10.3", "Ethernet")))
    assertFalse(isLanLinkAddress(a("148.251.84.251", "eth0")))
    assertFalse(isLanLinkAddress(a("172.32.0.1", "Ethernet")))
    assertFalse(isLanLinkAddress(a("fe80::1", "Wi-Fi")))
    assertFalse(isLanLinkAddress(a("fd7a:115c:a1e0::1", "Tailscale")))
  }

  @Test
  fun vpnAndVirtualInterfacesAreDroppedByName() {
    listOf(
      "Tailscale", "tailscale0", "wg0", "WireGuard Tunnel", "ZeroTier One [abc]", "zt5u4y", "tun0", "tap0",
      "TAP-Windows Adapter V9", "ppp0", "utun3", "OpenVPN Data Channel Offload", "NordLynx",
      "vEthernet (WSL)", "vEthernet (WSL (Hyper-V firewall))", "vEthernet (Default Switch)", "VirtualBox Host-Only Network", "VMware Network Adapter VMnet8",
      "docker0", "br-1a2b3c", "virbr0", "veth3f2a1b",
    ).forEach { assertFalse(isLanLinkAddress(a("192.168.56.1", it)), it) }
  }

  @Test
  fun wifiAndEthernetGoFirst() {
    val addrs = listOf(
      a("100.88.1.2", "Tailscale"),
      a("10.8.0.2", "Ethernet 3"),
      a("127.0.0.1", "Loopback Pseudo-Interface 1"),
      a("192.168.1.40", "Wi-Fi"),
      a("172.20.0.9", "Local Area Connection* 2"),
    )
    assertEquals(
      listOf(a("192.168.1.40", "Wi-Fi"), a("10.8.0.2", "Ethernet 3"), a("172.20.0.9", "Local Area Connection* 2")),
      lanLinkAddresses(addrs)
    )
  }

  @Test
  fun hyperVExternalSwitchKeepsTheRealLanAddress() {
    assertTrue(isLanLinkAddress(a("192.168.1.20", "vEthernet (External Switch)")))
  }

  @Test
  fun developerToolsKeepLoopbackLast() {
    val addrs = listOf(a("127.0.0.1", "lo"), a("192.168.1.40", "Wi-Fi"))
    assertEquals(listOf(a("192.168.1.40", "Wi-Fi"), a("127.0.0.1", "lo")), lanLinkAddresses(addrs, withLoopback = true))
    assertEquals(listOf(a("192.168.1.40", "Wi-Fi")), lanLinkAddresses(addrs))
  }

  @Test
  fun noLanAddressGivesEmptyList() {
    assertEquals(emptyList(), lanLinkAddresses(listOf(a("100.64.3.3", "Tailscale"), a("127.0.0.1", "lo"))))
  }
}
