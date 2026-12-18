package com.lastwave.app.data.companion

import fi.iki.elonen.NanoHTTPD
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Opt-in ephemeral LAN Peer Transfer server (Module A5.27).
 * Active ONLY while the user keeps the transfer screen/toggle open:
 *  - Requires 6-digit pairing PIN exchanged for an HMAC session token
 *  - Enforces canonical path containment inside [downloadsRoot]
 *  - Attaches `X-LastWave-Sha256` for client-side verification
 */
class LanPeerTransferServer(
    private val downloadsRoot: File,
    port: Int = 0,
) : NanoHTTPD(port) {

    val pairingPin: String = "%06d".format(SecureRandom().nextInt(1_000_000))
    private val sessionSecret = ByteArray(32).also { SecureRandom().nextBytes(it) }

    fun issueTokenForPin(pin: String): String? {
        if (pin != pairingPin) return null
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(sessionSecret, "HmacSHA256"))
        return mac.doFinal(pin.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    override fun serve(session: IHTTPSession): Response {
        val uri = session.uri ?: "/"
        if (uri == "/pair" && session.method == Method.POST) {
            val pin = session.parms["pin"] ?: ""
            val token = issueTokenForPin(pin)
                ?: return newFixedLengthResponse(Response.Status.UNAUTHORIZED, MIME_PLAINTEXT, "Invalid PIN")
            return newFixedLengthResponse(Response.Status.OK, "application/json", """{"token":"$token"}""")
        }

        val auth = session.headers["authorization"] ?: ""
        val expectedToken = issueTokenForPin(pairingPin)
        if (auth != "Bearer $expectedToken") {
            return newFixedLengthResponse(Response.Status.UNAUTHORIZED, MIME_PLAINTEXT, "Unauthorized")
        }

        if (uri == "/manifest") {
            val rootCanonical = downloadsRoot.canonicalFile
            val files = if (rootCanonical.exists()) {
                rootCanonical.walkTopDown()
                    .filter { it.isFile && !it.name.endsWith(".part") }
                    .map { it.relativeTo(rootCanonical).path.replace('\\', '/') }
                    .toList()
            } else {
                emptyList()
            }
            val json = files.joinToString(",", "[", "]") { "\"${it.replace("\"", "\\\"")}\"" }
            return newFixedLengthResponse(Response.Status.OK, "application/json", json)
        }

        if (uri.startsWith("/file/")) {
            val relPath = uri.removePrefix("/file/")
            val target = resolveContainedFile(downloadsRoot, relPath)
                ?: return newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "Forbidden")
            if (!target.exists() || !target.isFile) {
                return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not found")
            }
            val sha256 = sha256Hex(target)
            val resp = newFixedLengthResponse(
                Response.Status.OK,
                "application/octet-stream",
                FileInputStream(target),
                target.length(),
            )
            resp.addHeader("X-LastWave-Sha256", sha256)
            return resp
        }

        return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not found")
    }

    companion object {
        internal fun resolveContainedFile(root: File, relativePath: String): File? {
            if (relativePath.isBlank() || relativePath.contains("..")) return null
            val rootCanonical = root.canonicalFile
            val candidate = File(rootCanonical, relativePath).canonicalFile
            val rootPath = rootCanonical.path.trimEnd(File.separatorChar) + File.separatorChar
            return if (candidate.path.startsWith(rootPath)) candidate else null
        }

        private fun sha256Hex(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(16 * 1024)
            FileInputStream(file).use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
