package com.lastwave.app.data.mornye

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MornyeSflxParserTest {

    @Test
    fun parseRegistry_readsExtensions() {
        val json = """
            {
              "version": 1,
              "extensions": [
                {
                  "id": "soundcloud",
                  "name": "soundcloud",
                  "display_name": "SoundCloud",
                  "version": "1.0.15",
                  "description": "SoundCloud downloads",
                  "download_url": "https://example.com/soundcloud.sflx",
                  "sha256": "ABCD",
                  "category": "download",
                  "tags": ["soundcloud", "aac"]
                }
              ]
            }
        """.trimIndent()

        val entries = MornyeSflxParser.parseRegistry(json)
        assertThat(entries).hasSize(1)
        assertThat(entries[0].id).isEqualTo("soundcloud")
        assertThat(entries[0].displayName).isEqualTo("SoundCloud")
        assertThat(entries[0].sha256).isEqualTo("abcd")
        assertThat(entries[0].tags).containsExactly("soundcloud", "aac")
    }

    @Test
    fun parseManifest_detectsSignedSessionRequirement() {
        val signedJson = """
            {
              "name": "tidal-web",
              "displayName": "Tidal",
              "version": "1.2.19",
              "type": ["metadata_provider", "download_provider"],
              "requiredRuntimeFeatures": ["signedSession@3", "sessionGrant@1"],
              "signedSession": { "baseUrl": "https://api.zarz.moe/v2" },
              "settings": [
                { "key": "customEndpoint", "label": "Custom endpoint", "type": "string", "default": "" }
              ]
            }
        """.trimIndent()
        val signed = MornyeSflxParser.parseManifest(signedJson)!!
        assertThat(signed.needsCustomEndpointOrMornyeApp).isTrue()
        assertThat(signed.isDownloadProvider).isTrue()
        assertThat(signed.settings).hasSize(1)

        val openJson = """
            {
              "name": "soundcloud",
              "displayName": "SoundCloud",
              "version": "1.0.15",
              "type": ["download_provider"],
              "requiredRuntimeFeatures": ["preparedContext@1"]
            }
        """.trimIndent()
        val open = MornyeSflxParser.parseManifest(openJson)!!
        assertThat(open.needsCustomEndpointOrMornyeApp).isFalse()
    }

    @Test
    fun extractSflxArchive_readsManifestAndIndexJs() {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write("""{"name":"jiosaavn","displayName":"JioSaavn","version":"1.0.0"}""".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("index.js"))
            zos.write("function initialize() { return true; }".toByteArray())
            zos.closeEntry()
        }
        val bytes = baos.toByteArray()
        val extracted = MornyeSflxParser.extractSflxArchive(bytes)
        assertThat(extracted).isNotNull()
        assertThat(extracted!!.manifest.name).isEqualTo("jiosaavn")
        assertThat(extracted.indexJs).contains("function initialize()")
        assertThat(MornyeSflxParser.sha256Hex(bytes)).hasLength(64)
    }
}
