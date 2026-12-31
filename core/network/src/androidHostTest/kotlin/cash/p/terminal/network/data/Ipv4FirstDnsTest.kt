package cash.p.terminal.network.data

import io.mockk.every
import io.mockk.mockk
import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.InetAddress

class Ipv4FirstDnsTest {

    @Test
    fun lookup_mixedAddresses_putsIpv4FirstAndKeepsIpv6() {
        val dns = mockk<Dns> {
            every { lookup("host") } returns addresses("2001:db8::1", "192.0.2.2", "2001:db8::2", "192.0.2.1")
        }

        assertEquals(
            addresses("192.0.2.2", "192.0.2.1", "2001:db8::1", "2001:db8::2"),
            Ipv4FirstDns(dns).lookup("host")
        )
    }

    private fun addresses(vararg ips: String) = ips.map(InetAddress::getByName)
}
