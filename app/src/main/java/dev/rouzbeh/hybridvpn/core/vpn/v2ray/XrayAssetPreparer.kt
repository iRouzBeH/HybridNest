package dev.rouzbeh.hybridvpn.core.vpn.v2ray

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.CRC32
import java.util.zip.ZipFile

internal data class XrayAssetSpec(val fileName: String, val required: Boolean)

internal data class BundledGeoAsset(
    val size: Long,
    val crc: Long,
    val open: () -> InputStream
)

internal data class XrayAssetPreparationReport(
    val copiedAssets: List<String>,
    val reusedAssets: List<String>,
    val optionalFailures: List<String>
)

/** Prepares the app-owned assets before the single-process Xray runtime admits any readers. */
internal object XrayAssetPreparer {
    private const val BUFFER_SIZE = 32 * 1024
    private const val METADATA_NAME = ".xray-geo-assets-v1"
    private const val STAGING_DIRECTORY = ".xray-geo-staging"

    private val specs = listOf(
        XrayAssetSpec("geoip.dat", required = true),
        XrayAssetSpec("geosite.dat", required = true),
        XrayAssetSpec("geoip-only-cn-private.dat", required = false)
    )

    fun prepareFromApk(targetDir: File, baseApk: File, onLog: ((String) -> Unit)? = null) =
        ZipFile(baseApk).use { apk ->
            val bundled = buildMap {
                for (spec in specs) {
                    val entry = apk.getEntry("assets/${spec.fileName}") ?: continue
                    put(spec.fileName, BundledGeoAsset(entry.size, entry.crc) { apk.getInputStream(entry) })
                }
            }
            prepareAssets(targetDir, bundled, onLog = onLog)
        }

    @Synchronized
    fun prepareAssets(
        targetDir: File,
        bundled: Map<String, BundledGeoAsset>,
        atomicPublisher: (File, File) -> Boolean = { tmp, dest -> tmp.renameTo(dest) },
        onLog: ((String) -> Unit)? = null
    ): XrayAssetPreparationReport {
        val staging = File(targetDir, STAGING_DIRECTORY)
        val copied = mutableListOf<String>()
        val reused = mutableListOf<String>()
        val candidates = mutableListOf<XrayAssetSpec>()
        val optionalFailures = mutableListOf<String>()

        fun handleFailure(spec: XrayAssetSpec, failure: IOException) {
            if (spec.required) throw failure
            optionalFailures.add(spec.fileName)
            onLog?.invoke("Optional asset skipped (${spec.fileName}): ${failure.message}")
        }

        try {
            // Previous attempts can leave staged files if the process died before cleanup.
            if (!staging.deleteRecursively() || !staging.mkdirs()) {
                throw IOException("Unable to create Xray Geo staging directory")
            }
            for (spec in specs) {
                val name = spec.fileName
                try {
                    val asset = bundled[name] ?: throw IOException("Missing bundled Xray asset '$name'")
                    if (asset.size <= 0 || asset.crc < 0) throw IOException("Invalid APK metadata for '$name'")
                    val destination = File(targetDir, name)
                    // Validate bytes once per runtime initialization, including legacy files and
                    // same-size corruption. Once ready, the runtime does no preparation or I/O.
                    if (matches(destination, asset)) {
                        reused.add(name)
                    } else {
                        stageAsset(File(staging, name), asset)
                        candidates.add(spec)
                    }
                } catch (e: IOException) {
                    handleFailure(spec, e)
                }
            }

            // Stage and verify the required set before replacing anything. A failed/interrupted
            // required publication cannot ready the runtime. On retry the APK and on-disk bytes
            // determine which publications still need work.
            for (spec in candidates) {
                val name = spec.fileName
                try {
                    publish(File(staging, name), File(targetDir, name), atomicPublisher)
                    copied.add(name)
                    onLog?.invoke("Asset refreshed: $name")
                } catch (e: IOException) {
                    handleFailure(spec, e)
                }
            }

            val manifest = buildString {
                appendLine("xray-geo-assets-v1")
                for (spec in specs) {
                    val name = spec.fileName
                    if (name in copied || name in reused) {
                        val asset = bundled.getValue(name)
                        appendLine("$name ${asset.size} ${asset.crc}")
                    }
                }
            }
            val marker = File(targetDir, METADATA_NAME)
            if (!marker.isFile || marker.length() != manifest.length.toLong() || marker.readText() != manifest) {
                val stagedMarker = File(staging, METADATA_NAME)
                FileOutputStream(stagedMarker).use { output ->
                    output.write(manifest.toByteArray(Charsets.UTF_8))
                    output.fd.sync()
                }
                publish(stagedMarker, marker, atomicPublisher)
            }
        } catch (e: IOException) {
            throw XrayRuntimeInitializationException("Failed to prepare Xray Geo assets: ${e.message}", e)
        } finally {
            staging.deleteRecursively()
        }
        return XrayAssetPreparationReport(copied, reused, optionalFailures)
    }

    private fun stageAsset(candidate: File, asset: BundledGeoAsset) {
        val crc = CRC32()
        val size = asset.open().use { input ->
            FileOutputStream(candidate).use { output ->
                val count = transfer(input, crc, output)
                output.fd.sync()
                count
            }
        }
        if (size != asset.size || crc.value != asset.crc || candidate.length() != size) {
            throw IOException("Bundled Xray asset '${candidate.name}' failed size or CRC validation")
        }
    }

    private fun matches(file: File, asset: BundledGeoAsset): Boolean {
        if (!file.isFile || file.length() != asset.size) return false
        val crc = CRC32()
        return try {
            file.inputStream().use { transfer(it, crc) } == asset.size && crc.value == asset.crc
        } catch (_: IOException) {
            false
        }
    }

    private fun transfer(input: InputStream, crc: CRC32, output: FileOutputStream? = null): Long {
        val buffer = ByteArray(BUFFER_SIZE)
        var size = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return size
            output?.write(buffer, 0, count)
            crc.update(buffer, 0, count)
            size += count
        }
    }

    private fun publish(candidate: File, target: File, publisher: (File, File) -> Boolean) {
        if (!publisher(candidate, target)) throw IOException("Atomic rename failed for '${target.name}'")
    }
}
