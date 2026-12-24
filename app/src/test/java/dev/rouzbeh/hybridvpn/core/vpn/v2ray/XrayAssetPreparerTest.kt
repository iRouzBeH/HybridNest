package dev.rouzbeh.hybridvpn.core.vpn.v2ray

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class XrayAssetPreparerTest {
    @get:Rule val folder = TemporaryFolder()

    private val dir get() = folder.root
    private val marker get() = file(".xray-geo-assets-v1")
    private val ip = "geoip.dat"
    private val domains = "geosite.dat"
    private val cn = "geoip-only-cn-private.dat"

    private fun file(name: String) = File(dir, name)

    private fun prepare(
        assets: Map<String, BundledGeoAsset> = bundle(),
        publish: (File, File) -> Boolean = { tmp, dest -> tmp.renameTo(dest) }
    ) = XrayAssetPreparer.prepareAssets(dir, assets, atomicPublisher = publish)

    @Test
    fun `fresh installation publishes all bundled assets then metadata`() {
        val report = prepare()
        assertEquals(listOf(ip, domains, cn), report.copiedAssets)
        assertTrue(report.reusedAssets.isEmpty())
        assertTrue(report.optionalFailures.isEmpty())
        listOf(ip, domains, cn).forEach { assertEquals("new-$it", file(it).readText()) }
        assertTrue(marker.readText().contains(cn))
        assertFalse(file(".xray-geo-staging").exists())
    }

    @Test
    fun `upgrade replaces only assets with different contents`() {
        prepare(bundle(ipData = "old-geoip.dat"))
        val report = prepare()
        assertEquals(listOf(ip), report.copiedAssets)
        assertEquals(listOf(domains, cn), report.reusedAssets)
        assertEquals("new-geoip.dat", file(ip).readText())
    }

    @Test
    fun `legacy files without metadata are refreshed or adopted based on actual bytes`() {
        file(ip).writeText("old-geoip.dat")
        file(domains).writeText("new-geosite.dat")
        file("custom-routes.dat").writeText("user data")
        val report = prepare()
        assertEquals(listOf(ip, cn), report.copiedAssets)
        assertEquals(listOf(domains), report.reusedAssets)
        assertEquals("user data", file("custom-routes.dat").readText())
        assertTrue(marker.isFile)
    }

    @Test
    fun `unchanged files and metadata need no publication or bundled stream reads`() {
        val assets = bundle()
        prepare(assets)
        val unreadable = assets.mapValues { (_, asset) ->
            asset.copy(open = { error("Do not read unchanged bundled bytes") })
        }
        val report = prepare(unreadable) { _, _ -> error("Do not replace unchanged files") }
        assertEquals(listOf(ip, domains, cn), report.reusedAssets)
    }

    @Test
    fun `missing empty truncated and same size corrupt files are repaired`() {
        prepare()
        assertTrue(file(ip).delete())
        file(domains).writeText("")
        file(cn).writeText("truncated")
        assertEquals(listOf(ip, domains, cn), prepare().copiedAssets)
        val originalTime = file(ip).lastModified()
        file(ip).writeText("bad-geoip.dat")
        assertTrue(file(ip).setLastModified(originalTime))
        assertEquals(listOf(ip), prepare().copiedAssets)
        assertEquals("new-geoip.dat", file(ip).readText())
    }

    @Test
    fun `same APK path with same length but changed bytes refreshes by ZIP identity`() {
        val apk = file("synthetic.apk")
        fun writeZip(ipBytes: String) {
            ZipOutputStream(apk.outputStream()).use { zip ->
                mapOf(ip to ipBytes, domains to "same").forEach { (name, data) ->
                    zip.putNextEntry(ZipEntry("assets/$name"))
                    zip.write(data.toByteArray())
                    zip.closeEntry()
                }
            }
        }
        writeZip("first")
        XrayAssetPreparer.prepareFromApk(dir, apk)
        writeZip("other")
        val report = XrayAssetPreparer.prepareFromApk(dir, apk)
        assertEquals(listOf(ip), report.copiedAssets)
        assertEquals(listOf(domains), report.reusedAssets)
        assertEquals("other", file(ip).readText())
    }

    @Test
    fun `interrupted stream preserves previous set and does not record success`() {
        prepare(bundle(ipData = "old-geoip.dat", siteData = "old-geosite.dat"))
        val previousMarker = marker.readBytes()
        val assets = bundle().toMutableMap()
        assets[domains] = assets.getValue(domains).copy(open = {
            object : InputStream() {
                private var emitted = false
                override fun read(): Int {
                    if (emitted) throw IOException("Interrupted bundled stream")
                    emitted = true
                    return 42
                }
                override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                    bytes[offset] = read().toByte()
                    return 1
                }
            }
        })
        assertThrows(XrayRuntimeInitializationException::class.java) { prepare(assets) }
        assertEquals("old-geoip.dat", file(ip).readText())
        assertEquals("old-geosite.dat", file(domains).readText())
        assertArrayEquals(previousMarker, marker.readBytes())
        assertFalse(file(".xray-geo-staging").exists())
        assertEquals(listOf(ip, domains), prepare().copiedAssets)
    }

    @Test
    fun `failed second rename preserves its old destination and retry completes interrupted set`() {
        prepare(bundle(ipData = "old-geoip.dat", siteData = "old-geosite.dat"))
        val previousMarker = marker.readBytes()
        assertThrows(XrayRuntimeInitializationException::class.java) {
            prepare { tmp, dest -> dest.name != domains && tmp.renameTo(dest) }
        }
        assertArrayEquals(previousMarker, marker.readBytes())
        assertEquals("old-geosite.dat", file(domains).readText())
        assertEquals("new-geoip.dat", file(ip).readText())
        val abandoned = file(".xray-geo-staging/geoip.dat")
        assertTrue(abandoned.parentFile!!.mkdirs())
        abandoned.writeText("interrupted publication")
        assertEquals(listOf(domains), prepare().copiedAssets)
        assertEquals("new-geosite.dat", file(domains).readText())
        assertFalse(abandoned.exists())
    }

    @Test
    fun `absent and corrupt optional assets preserve a local file and allow retry`() {
        file(cn).writeText("local only")
        val report = prepare(bundle() - cn)
        assertEquals(listOf(cn), report.optionalFailures)
        assertEquals("local only", file(cn).readText())
        val malformed = asset("valid").copy(open = { "wrong".byteInputStream() })
        assertEquals(listOf(cn), prepare(bundle() + (cn to malformed)).optionalFailures)
        assertEquals("local only", file(cn).readText())
        assertFalse(marker.readText().contains(cn))
        assertEquals(listOf(cn), prepare().copiedAssets)
        assertTrue(marker.readText().contains(cn))
    }

    @Test
    fun `missing required bundle fails before publishing any file`() {
        assertThrows(XrayRuntimeInitializationException::class.java) { prepare(bundle() - domains) }
        assertFalse(file(ip).exists())
        assertFalse(marker.exists())
    }

    @Test
    fun `concurrent callers publish a single complete set`() {
        val firstOpen = CountDownLatch(1)
        val secondStarted = CountDownLatch(1)
        val finishCopy = CountDownLatch(1)
        val opens = AtomicInteger()
        val assets = bundle().mapValues { (name, original) ->
            original.copy(open = {
                opens.incrementAndGet()
                if (name == ip) {
                    firstOpen.countDown()
                    check(finishCopy.await(5, TimeUnit.SECONDS))
                }
                original.open()
            })
        }
        val pool = Executors.newFixedThreadPool(2)
        try {
            val first = pool.submit<XrayAssetPreparationReport> { prepare(assets) }
            assertTrue(firstOpen.await(5, TimeUnit.SECONDS))
            val second = pool.submit<XrayAssetPreparationReport> {
                secondStarted.countDown()
                prepare(assets)
            }
            assertTrue(secondStarted.await(5, TimeUnit.SECONDS))
            assertFalse(marker.exists())
            finishCopy.countDown()
            assertEquals(listOf(ip, domains, cn), first.get(5, TimeUnit.SECONDS).copiedAssets)
            assertEquals(listOf(ip, domains, cn), second.get(5, TimeUnit.SECONDS).reusedAssets)
            assertEquals(3, opens.get())
        } finally {
            finishCopy.countDown()
            pool.shutdownNow()
        }
    }

    private fun bundle(ipData: String = "new-$ip", siteData: String = "new-$domains") =
        mapOf(ip to asset(ipData), domains to asset(siteData), cn to asset("new-$cn"))

    private fun asset(text: String): BundledGeoAsset {
        val bytes = text.toByteArray()
        return BundledGeoAsset(bytes.size.toLong(), CRC32().apply { update(bytes) }.value) {
            ByteArrayInputStream(bytes)
        }
    }
}
