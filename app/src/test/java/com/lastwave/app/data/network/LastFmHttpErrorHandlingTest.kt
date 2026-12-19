package com.lastwave.app.data.network

import com.google.common.truth.Truth.assertThat
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import retrofit2.Response

class LastFmHttpErrorHandlingTest {

    @Test
    fun `successful response reads body`() {
        val response = Response.success("{\"user\":{}}".toResponseBody("application/json".toMediaType()))
        assertThat(response.lastFmBodyText()).isEqualTo("{\"user\":{}}")
    }

    @Test
    fun `http error reads error body instead of losing the document`() {
        val errorJson = """{"error":17,"message":"This user is private"}"""
        val response = Response.error<okhttp3.ResponseBody>(
            403,
            errorJson.toResponseBody("application/json".toMediaType()),
        )
        assertThat(response.body()).isNull()
        assertThat(response.lastFmBodyText()).isEqualTo(errorJson)
    }

    @Test
    fun `blank bodies stay null so callers show the http code`() {
        val response = Response.error<okhttp3.ResponseBody>(
            503,
            "  ".toResponseBody("application/json".toMediaType()),
        )
        assertThat(response.lastFmBodyText()).isNull()
    }

    @Test
    fun `error 17 is the private profile message`() {
        assertThat(LastFmErrors.friendlyMessage(17, "This user is private"))
            .isEqualTo("That profile is private.")
    }
}
