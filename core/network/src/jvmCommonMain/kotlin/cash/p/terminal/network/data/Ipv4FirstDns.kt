package cash.p.terminal.network.data

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import okhttp3.Dns
import java.net.Inet6Address
import java.net.InetAddress

/** OkHttp 4 tries addresses one by one, so with broken IPv6 it waits out the connect timeout on each of them. */
internal class Ipv4FirstDns(private val dns: Dns = Dns.SYSTEM) : Dns {
    override fun lookup(hostname: String): List<InetAddress> = dns.lookup(hostname).sortedBy { it is Inet6Address }
}

internal actual fun networkEngine(): HttpClientEngine = OkHttp.create { config { dns(Ipv4FirstDns()) } }
