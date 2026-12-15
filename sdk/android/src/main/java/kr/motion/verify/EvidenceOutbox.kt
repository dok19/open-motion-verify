package kr.motion.verify

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.UUID

/** An application-supplied surveyed reference point using mean sea level height in meters. */
data class SummitPoint(val id: String, val latitude: Double, val longitude: Double, val height: Double) {
    init {
        require(id.matches(Regex("[a-zA-Z0-9_-]{1,64}")))
        require(latitude in -90.0..90.0 && longitude in -180.0..180.0 && height in -600.0..9200.0)
    }
}

/** Use identical detector thresholds on the device and the trusted server. */
class SummitCatalog(
    points: List<SummitPoint>,
    val horizontalAccuracy: Double = 12.0,
    val verticalAccuracy: Double = 12.0,
    val visitRadius: Double = 250.0,
    val visitTolerance: Double = 150.0
) {
    val points = points.toList()
    init {
        require(this.points.size in 1..128 && this.points.distinctBy { it.id }.size == this.points.size)
        require(horizontalAccuracy in 1.0..25.0 && verticalAccuracy in 1.0..12.0)
        require(visitRadius in 1.0..250.0 && visitTolerance in 1.0..150.0)
    }
}

data class PendingEvidence(val sessionId: String, val envelope: String)
enum class Delivery { ACCEPTED, DUPLICATE, RETRY, REJECTED }
data class DeliveryResult(val sessionId: String, val delivery: Delivery)

/** Access app-private signed reports on a worker thread. Transport and account auth belong to the host. */
class EvidenceOutbox(context: Context) {
    private val folder = File(context.noBackupFilesDir, "open-motion-verify-outbox")
    companion object {
        private val lock = Any()
        private const val ALIAS = "open-motion-verify-v1"
    }

    internal fun record(summary: JSONObject): PendingEvidence = synchronized(lock) {
        val id = UUID.fromString(summary.getString("id")).toString()
        val bytes = summary.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= 5_000_000)
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!keys.containsAlias(ALIAS)) {
            val generator = KeyPairGenerator.getInstance("EC", "AndroidKeyStore")
            val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build()
            generator.initialize(spec)
            generator.generateKeyPair()
        }
        val signature = Signature.getInstance("SHA256withECDSA").apply {
            initSign(keys.getKey(ALIAS, null) as PrivateKey)
            update(bytes)
        }
        val key = keys.getCertificate(ALIAS).publicKey.encoded
        val fingerprint = MessageDigest.getInstance("SHA-256").digest(key)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val envelope = JSONObject()
            .put("payload", bytes.toString(Charsets.UTF_8))
            .put("sig", Base64.encodeToString(signature.sign(), Base64.NO_WRAP))
            .put("key", Base64.encodeToString(key, Base64.NO_WRAP))
            .put("fingerprint", fingerprint)
            .toString()
        check(folder.isDirectory || folder.mkdirs())
        check((folder.list()?.size ?: 0) < 128) { "Evidence queue is full" }
        val file = AtomicFile(File(folder, "$id.json"))
        val output = file.startWrite()
        try {
            output.write(envelope.toByteArray(Charsets.UTF_8))
            file.finishWrite(output)
        } catch (failure: Exception) {
            file.failWrite(output)
            throw failure
        }
        PendingEvidence(id, envelope)
    }

    fun pending(account: UUID): List<PendingEvidence> = synchronized(lock) {
        // AtomicFile may leave a missing base while recovering an interrupted write.
        folder.listFiles().orEmpty().map { it.name.removeSuffix(".bak").removeSuffix(".new") }
            .filter { it.endsWith(".json") }.distinct().sorted().mapNotNull { name ->
                val id = runCatching { UUID.fromString(name.removeSuffix(".json")).toString() }.getOrNull()
                    ?: return@mapNotNull null
                val envelope = runCatching { AtomicFile(File(folder, name)).readFully().toString(Charsets.UTF_8) }
                    .getOrNull() ?: return@mapNotNull null
                val subject = JSONObject(JSONObject(envelope).getString("payload")).getString("account")
                if (subject != account.toString()) null else PendingEvidence(id, envelope)
            }
    }

    /** Call after connectivity returns. RETRY, I/O failures and rejected evidence stay on disk for review. */
    fun sync(account: UUID, send: (PendingEvidence) -> Delivery): List<DeliveryResult> =
        pending(account).map { evidence ->
            val result = try { send(evidence) } catch (_: java.io.IOException) { Delivery.RETRY }
            if (result == Delivery.ACCEPTED || result == Delivery.DUPLICATE) {
                discard(account, UUID.fromString(evidence.sessionId))
            }
            DeliveryResult(evidence.sessionId, result)
        }

    fun discard(account: UUID, sessionId: UUID) = synchronized(lock) {
        if (pending(account).any { it.sessionId == sessionId.toString() }) {
            AtomicFile(File(folder, "$sessionId.json")).delete()
        }
    }
}
