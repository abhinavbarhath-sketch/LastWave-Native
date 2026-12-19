package com.lastwave.app.playback

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DohJsonParseTest {

    @Test
    fun `parses A and bracketed AAAA answers`() {
        val json = """{"Status":0,"Answer":[
            {"name":"example.com","type":1,"TTL":300,"data":"93.184.216.34"},
            {"name":"example.com","type":28,"TTL":300,"data":"[2606:2800:220:1:248:1893:25c8:1946]"},
            {"name":"example.com","type":5,"TTL":300,"data":"other.example.net."}
        ]}"""
        assertThat(parseDohJsonAnswers(json).map { it.hostAddress }).containsExactly(
            "93.184.216.34",
            "2606:2800:220:1:248:1893:25c8:1946",
        ).inOrder()
    }

    @Test
    fun `missing or malformed answers parse to empty`() {
        assertThat(parseDohJsonAnswers("""{"Status":3}""")).isEmpty()
        assertThat(parseDohJsonAnswers("not json")).isEmpty()
        assertThat(parseDohJsonAnswers("")).isEmpty()
    }
}
