package com.emy.cycling

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.concurrent.thread

/** VPN lokal khusus DNS: hanya paket DNS yang lewat sini, lalu diteruskan memakai DNS-over-TLS (port 853). */
class DnsVpn : VpnService() {
    @Volatile private var session = 0
    private var tun: ParcelFileDescriptor? = null
    private val main = Handler(Looper.getMainLooper())

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val host = intent?.getStringExtra("host")
        shutdown()
        if (host == null) { stopSelf(); return START_NOT_STICKY }
        val my = session
        thread {
            // Alamat server dicari sebelum VPN aktif agar tidak berputar ke dirinya sendiri.
            val ips = try { InetAddress.getAllByName(host).toList() } catch (_: Exception) { emptyList() }
            main.post { if (my == session) start(host, ips, my) }
        }
        return START_NOT_STICKY
    }

    private fun start(host: String, ips: List<InetAddress>, my: Int) {
        val fd = if (ips.isEmpty()) null else try {
            Builder().setSession("Emy DNS ($host)")
                .addAddress("10.111.222.1", 32)
                .addDnsServer("10.111.222.2")
                .addRoute("10.111.222.2", 32)
                .allowFamily(OsConstants.AF_INET6)
                .setMtu(4096)
                .addAllowedApplication(packageName) // DNS ini hanya untuk Emy Cycling
                .establish()
        } catch (_: Exception) { null }
        if (fd == null) {
            Toast.makeText(this, "DNS gagal diaktifkan: periksa hostname dan internet", Toast.LENGTH_LONG).show()
            stopSelf()
            return
        }
        tun = fd
        active = host
        changed?.invoke()
        thread { loop(fd, host, ips, my) }
    }

    private fun loop(fd: ParcelFileDescriptor, host: String, ips: List<InetAddress>, my: Int) {
        val input = FileInputStream(fd.fileDescriptor)
        val output = FileOutputStream(fd.fileDescriptor)
        val pool = ThreadPoolExecutor(4, 4, 0, TimeUnit.SECONDS, ArrayBlockingQueue<Runnable>(64), ThreadPoolExecutor.DiscardOldestPolicy())
        val conn = ThreadLocal<SSLSocket?>()
        val buf = ByteArray(4096)
        val poll = StructPollfd().apply { this.fd = fd.fileDescriptor; events = OsConstants.POLLIN.toShort() }
        try {
            while (my == session) {
                if (Os.poll(arrayOf(poll), 500) <= 0) continue
                val n = input.read(buf)
                if (n < 28) continue
                val ihl = (buf[0].toInt() and 15) * 4
                // Hanya IPv4 + UDP ke port 53
                if ((buf[0].toInt() and 0xf0) != 0x40 || buf[9].toInt() != 17 || n < ihl + 20) continue
                if (u16(buf, ihl + 2) != 53) continue
                val packet = buf.copyOf(n)
                pool.execute {
                    val query = packet.copyOfRange(ihl + 8, packet.size)
                    // Koneksi lama bisa sudah ditutup server, jadi dicoba dua kali.
                    for (attempt in 0..1) {
                        try {
                            val s = conn.get() ?: connect(host, ips).also { conn.set(it) }
                            val out = DataOutputStream(s.outputStream)
                            out.write(byteArrayOf((query.size shr 8).toByte(), query.size.toByte()) + query)
                            out.flush()
                            val inp = DataInputStream(s.inputStream)
                            val answer = ByteArray(inp.readUnsignedShort())
                            inp.readFully(answer)
                            val reply = reply(packet, ihl, answer)
                            if (my == session && reply.size <= 4096) synchronized(output) { output.write(reply) }
                            break
                        } catch (_: Exception) {
                            try { conn.get()?.close() } catch (_: Exception) {}
                            conn.set(null)
                        }
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            pool.shutdownNow()
        }
    }

    private fun connect(host: String, ips: List<InetAddress>): SSLSocket {
        var last: Exception? = null
        for (ip in ips) {
            val raw = Socket()
            try {
                raw.bind(null)
                protect(raw)
                raw.connect(InetSocketAddress(ip, 853), 5000)
                raw.soTimeout = 5000
                val s = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, 853, true) as SSLSocket
                s.sslParameters = s.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
                s.startHandshake()
                return s
            } catch (e: Exception) {
                last = e
                raw.close()
            }
        }
        throw last ?: IllegalStateException("tidak ada alamat")
    }

    private fun u16(b: ByteArray, i: Int) = ((b[i].toInt() and 255) shl 8) or (b[i + 1].toInt() and 255)

    private fun put16(b: ByteArray, i: Int, v: Int) { b[i] = (v shr 8).toByte(); b[i + 1] = v.toByte() }

    /** Paket IPv4/UDP balasan: alamat dan port asal-tujuan ditukar. */
    private fun reply(q: ByteArray, ihl: Int, dns: ByteArray): ByteArray {
        val r = ByteArray(28 + dns.size)
        r[0] = 0x45
        put16(r, 2, r.size)
        r[8] = 64
        r[9] = 17
        q.copyInto(r, 12, 16, 20)
        q.copyInto(r, 16, 12, 16)
        var sum = 0
        for (i in 0 until 20 step 2) sum += u16(r, i)
        while (sum > 0xffff) sum = (sum and 0xffff) + (sum shr 16)
        put16(r, 10, sum.inv() and 0xffff)
        put16(r, 20, 53)
        put16(r, 22, u16(q, ihl))
        put16(r, 24, 8 + dns.size) // checksum UDP 0 sah pada IPv4
        dns.copyInto(r, 28)
        return r
    }

    private fun shutdown() {
        session++
        try { tun?.close() } catch (_: Exception) {}
        tun = null
        active = null
        changed?.invoke()
    }

    override fun onRevoke() { shutdown(); stopSelf() }

    override fun onDestroy() { shutdown(); super.onDestroy() }

    companion object {
        var active: String? = null
        var changed: (() -> Unit)? = null
        private val providers = listOf("AdGuard" to "dns.adguard.com", "Google" to "dns.google", "Cloudflare" to "one.one.one.one")

        fun openSystem(act: Activity) {
            try { act.startActivity(Intent("android.settings.PRIVATE_DNS_SETTINGS")) }
            catch (_: Exception) {
                try { act.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } catch (_: Exception) {}
            }
        }

        fun stop(ctx: Context) { ctx.startService(Intent(ctx, DnsVpn::class.java)) }

        fun choose(act: Activity, onPick: (String?) -> Unit) {
            val names = providers.map { "${it.first} (${it.second})" } + "Hostname sendiri" + "Matikan"
            AlertDialog.Builder(act).setTitle("Custom DNS").setItems(names.toTypedArray()) { _, i ->
                when {
                    i < providers.size -> onPick(providers[i].second)
                    i == providers.size -> askHost(act, onPick)
                    else -> onPick(null)
                }
            }.show()
        }

        private fun askHost(act: Activity, onPick: (String?) -> Unit) {
            val et = EditText(act).apply { hint = "contoh: dns.contoh.com"; setSingleLine() }
            AlertDialog.Builder(act).setTitle("Hostname DNS-over-TLS").setView(et)
                .setPositiveButton("Pakai") { _, _ ->
                    val h = et.text.toString().trim().lowercase()
                    if (h.matches(Regex("([a-z0-9-]+\\.)+[a-z]{2,}"))) onPick(h)
                    else Toast.makeText(act, "Hostname tidak valid", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Batal", null).show()
        }
    }
}
