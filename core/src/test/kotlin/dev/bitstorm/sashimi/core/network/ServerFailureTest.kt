package dev.bitstorm.sashimi.core.network

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

/** Only a server that can't be reached is said to be out of reach. */
class ServerFailureTest {
    @Test
    fun `a server that answers is never out of reach, and a proxy's answer for one that is down is`() {
        val http = listOf(400, 404, 500, 502, 503, 504).associateWith { ServerFailure.of(JellyfinError.HttpError(it)) }
        assertEquals(
            mapOf(
                400 to ServerFailure.ERROR,
                404 to ServerFailure.GONE,
                500 to ServerFailure.ERROR,
                502 to ServerFailure.UNREACHABLE,
                503 to ServerFailure.UNREACHABLE,
                504 to ServerFailure.UNREACHABLE,
            ),
            http,
        )
        assertEquals(ServerFailure.UNREACHABLE, ServerFailure.of(JellyfinError.NetworkError(IOException())))
        assertEquals(ServerFailure.NOT_ALLOWED, ServerFailure.of(JellyfinError.Forbidden))
        assertEquals(ServerFailure.ERROR, ServerFailure.of(JellyfinError.DecodingError))
    }
}
