package chat.simplex.common.views.remote

import chat.simplex.common.model.RemoteCtrlAddress

// Shapat: a phone links to the computer only over the local Wi-Fi/LAN (no internet, relay or Tailscale).
// "Link a mobile" therefore offers only private IPv4 addresses (192.168/16, 10/8, 172.16/12) of real network
// adapters, Wi-Fi and Ethernet first. Tailscale/CGNAT (100.64/10), loopback, link-local, public addresses,
// IPv6 (the core binds and announces IPv4 only) and VPN or virtual adapters are never offered.

// Hyper-V "vEthernet (…)" adapters are dropped only for the internal WSL and Default Switch networks:
// with an external virtual switch the computer's real LAN address sits on a vEthernet adapter.
private val vpnOrVirtualNameParts = listOf(
  "tailscale", "wireguard", "zerotier", "openvpn", "nordlynx", "vpn", "tunnel",
  "wsl", "default switch", "virtualbox", "vmware", "docker", "virbr", "loopback", "pseudo-interface",
)
private val vpnOrVirtualNamePrefixes = listOf("wg", "zt", "tun", "tap", "ppp", "utun", "ipsec", "br-", "vmnet", "vboxnet")

fun isVpnOrVirtualInterface(name: String): Boolean {
  val n = name.trim().lowercase()
  return n == "lo" || n == "lo0" ||
      vpnOrVirtualNameParts.any { n.contains(it) } ||
      vpnOrVirtualNamePrefixes.any { n.startsWith(it) } ||
      (n.startsWith("veth") && !n.startsWith("vethernet")) // Linux container pairs, not Hyper-V "vEthernet"
}

private fun ipv4Octets(address: String): List<Int>? {
  val parts = address.trim().split(".")
  if (parts.size != 4) return null
  val octets = parts.map { it.toIntOrNull() ?: return null }
  return if (octets.all { it in 0..255 }) octets else null
}

fun isPrivateLanIPv4(address: String): Boolean {
  val (a, b) = ipv4Octets(address) ?: return false
  return a == 10 || (a == 192 && b == 168) || (a == 172 && b in 16..31)
}

fun isLanLinkAddress(addr: RemoteCtrlAddress): Boolean =
  isPrivateLanIPv4(addr.address) && !isVpnOrVirtualInterface(addr.`interface`)

private fun interfaceRank(name: String): Int {
  val n = name.trim().lowercase()
  return when {
    n.contains("wi-fi") || n.contains("wifi") || n.contains("wlan") || n.contains("wireless") || n.startsWith("wl") -> 0
    n.contains("ethernet") || n.startsWith("eth") || n.startsWith("en") -> 1
    else -> 2
  }
}

// withLoopback: developer tools keep 127.0.0.1 (last) for testing with an emulator
fun lanLinkAddresses(addrs: List<RemoteCtrlAddress>, withLoopback: Boolean = false): List<RemoteCtrlAddress> =
  addrs.filter(::isLanLinkAddress).sortedBy { interfaceRank(it.`interface`) } +
      (if (withLoopback) addrs.filter { it.address == "127.0.0.1" } else emptyList())
