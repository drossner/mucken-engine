package io.github.rossner.mucken.engine.server

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.test.*

class StaticContentTest {
    @Test fun `existing assets are served before the SPA fallback`() = testApplication {
        application { gameModule(frontendPackage = "test-frontend") }
        val script = client.get("/_nuxt/test.js")
        assertEquals(HttpStatusCode.OK, script.status)
        assertTrue(script.headers[HttpHeaders.ContentType].orEmpty().contains("javascript"))
        assertTrue(script.bodyAsText().startsWith("export const fixture"))
        val css = client.get("/_nuxt/test.css")
        assertEquals(HttpStatusCode.OK, css.status)
        assertTrue(css.headers[HttpHeaders.ContentType].orEmpty().startsWith("text/css"))
        assertEquals("body { color: green; }", css.bodyAsText().trim())
    }

    @Test fun `root and client-side routes return revalidated HTML`() = testApplication {
        application { gameModule(frontendPackage = "test-frontend") }
        for (path in listOf("/", "/room/ABCD", "/viz")) {
            val response = client.get(path)
            assertEquals(HttpStatusCode.OK, response.status, path)
            assertTrue(response.headers[HttpHeaders.ContentType].orEmpty().startsWith("text/html"), path)
            assertTrue(response.bodyAsText().contains("SPA fixture"), path)
            assertEquals("no-cache", response.headers[HttpHeaders.CacheControl], path)
        }
        val head = client.head("/_nuxt/test.js")
        assertEquals(HttpStatusCode.OK, head.status)
        assertTrue(head.headers[HttpHeaders.ContentType].orEmpty().contains("javascript"))
        assertEquals("", head.bodyAsText())
    }

    @Test fun `missing assets and server endpoints never receive the SPA shell`() = testApplication {
        application { gameModule(frontendPackage = "test-frontend") }
        for (path in listOf("/_nuxt/missing.js", "/_nuxt/builds/meta/missing.json", "/_nuxt/missing",
            "/missing.css", "/favicon.ico", "/api/missing", "/game/missing", "/health/missing")) {
            val response = client.get(path)
            assertEquals(HttpStatusCode.NotFound, response.status, path)
            assertFalse(response.bodyAsText().contains("SPA fixture"), path)
        }
        assertEquals("ok", client.get("/health").bodyAsText())
    }
}
