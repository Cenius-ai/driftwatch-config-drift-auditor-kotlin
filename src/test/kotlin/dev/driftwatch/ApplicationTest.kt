package dev.driftwatch

import dev.driftwatch.model.DriftFilter
import dev.driftwatch.model.DriftStatus
import dev.driftwatch.model.RunStatus
import io.ktor.client.HttpClient
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ApplicationTest {

    private fun withApp(block: suspend ApplicationTestBuilder.(AppServices, HttpClient) -> Unit) = testApplication {
        val services = testServices()
        application { configure(services) }
        val client = createClient { install(HttpCookies) }
        block(services, client)
    }

    @Test
    fun `health endpoint answers ok`() = withApp { _, client ->
        val response = client.get("/healthz")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("ok", response.bodyAsText())
    }

    @Test
    fun `the front door answers 200 with the rendered sign-in screen`() = withApp { _, client ->
        val response = client.get("/")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("/", response.path(), "the front door must render the sign-in screen, not redirect")
        assertTrue(
            response.headers["Content-Type"].orEmpty().startsWith("text/html"),
            "the front door must be HTML, got ${response.headers["Content-Type"]}",
        )
        val html = response.bodyAsText()
        assertTrue(html.contains("Sign in to Driftwatch"), "sign-in heading missing")
        assertTrue(html.contains("cenius@cenius.ai / cenius"), "demo credential hint missing")
        assertTrue(html.contains("name=\"_csrf\""), "the sign-in form must carry a CSRF token")
        assertTrue(html.contains("/static/styles.css"), "the front door must load the stylesheet")
    }

    @Test
    fun `login page renders the demo credential and a csrf token`() = withApp { _, client ->
        val html = client.get("/login").bodyAsText()
        assertTrue(html.contains("Demo: cenius@cenius.ai / cenius"), "demo hint missing")
        assertTrue(html.contains("name=\"_csrf\""), "csrf field missing")
        assertTrue(html.contains("name=\"identifier\""), "identifier field missing")
        assertTrue(html.contains("type=\"password\""), "password field missing")
    }

    @Test
    fun `demo login clears the wall and renders the dashboard`() = withApp { _, client ->
        val login = client.login()
        assertEquals(HttpStatusCode.Found, login.status)
        assertEquals("/", login.location())

        val dashboard = client.get("/")
        assertEquals(HttpStatusCode.OK, dashboard.status)
        assertEquals("/", dashboard.path())
        val html = dashboard.bodyAsText()
        assertTrue(html.contains("Drift overview"), "dashboard heading missing")
        assertTrue(html.contains("Open findings"), "dashboard stats missing")
        assertTrue(html.contains("<svg"), "the drift trend must be inline SVG")
        assertTrue(html.contains("Line chart of open drift item counts"), "the inline chart needs an accessible label")
        assertTrue(!html.contains("/charts/trend.svg"), "the trend must not be an image reference")
    }

    @Test
    fun `wrong password is rejected with a generic message`() = withApp { _, client ->
        val response = client.login(password = "***REDACTED-SECRET***")
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertTrue(response.bodyAsText().contains("did not match"), "expected the generic credential error")
    }

    @Test
    fun `a signed-out visitor cannot reach any protected screen`() = withApp { _, client ->
        listOf("/drift", "/hosts", "/groups", "/baselines", "/audits", "/hosts/new").forEach { path ->
            val response = client.get(path)
            assertEquals(HttpStatusCode.OK, response.status, "$path should land on a rendered page")
            assertEquals("/login", response.path(), "$path should bounce to login")
        }
    }

    @Test
    fun `tampered session cookie is rejected`() = withApp { _, client ->
        val response = client.get("/drift") {
            header("Cookie", "dw_session=1.tampered-signature")
        }
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("/login", response.path())
        assertTrue(response.bodyAsText().contains("Sign in to Driftwatch"))
    }

    @Test
    fun `posting without a csrf token is rejected and does not mutate state`() = withApp { services, client ->
        client.login()
        val item = services.drift.list(DriftFilter(status = DriftStatus.OPEN)).first()
        val response = client.submit("/drift/${item.id}/acknowledge", csrf = null, fields = mapOf("note" to "x"))
        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertTrue(
            response.headers["Content-Type"].orEmpty().startsWith("text/html"),
            "a CSRF rejection must render the error page, not plain text",
        )
        val html = response.bodyAsText()
        assertTrue(html.contains("Request rejected"), "the rendered error page is missing")
        assertTrue(html.contains("/static/styles.css"), "the error page must load the stylesheet")
        assertEquals(DriftStatus.OPEN, services.drift.byId(item.id)?.status)
    }

    @Test
    fun `cross-origin form submissions are rejected`() = withApp { services, client ->
        client.login()
        val csrf = client.csrfToken("/drift")
        val item = services.drift.list(DriftFilter(status = DriftStatus.OPEN)).first()
        val response = client.submit(
            "/drift/${item.id}/acknowledge",
            csrf = csrf,
            fields = mapOf("note" to "cross-site"),
            origin = "https://attacker.example",
        )
        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals(DriftStatus.OPEN, services.drift.byId(item.id)?.status)
    }

    @Test
    fun `drift report renders seeded findings and honours the severity filter`() = withApp { _, client ->
        client.login()
        val html = client.get("/drift").bodyAsText()
        assertTrue(html.contains("security.ssh.permit_root_login"), "expected seeded setting drift")
        assertTrue(html.contains("Drift report"))

        val criticalHtml = client.get("/drift?severity=CRITICAL").bodyAsText()
        assertTrue(criticalHtml.contains("filtered by severity critical"))
        assertTrue(!criticalHtml.contains("severity medium"), "medium rows should be filtered out")
    }

    @Test
    fun `acknowledging a finding leaves the baseline untouched`() = withApp { services, client ->
        client.login()
        val item = services.drift.list(DriftFilter(status = DriftStatus.OPEN)).first { it.actualValue != null }
        val baselineBefore = services.baselines.findFor(item.groupId, item.kind, item.key)
        assertNotNull(baselineBefore)

        val csrf = client.csrfToken("/drift/${item.id}")
        val response = client.submit(
            "/drift/${item.id}/acknowledge",
            csrf = csrf,
            fields = mapOf("note" to "Reviewed during the change window."),
        )
        assertEquals(HttpStatusCode.Found, response.status)
        val location = response.location().orEmpty()
        assertEquals("/drift/${item.id}", location.locationPath())
        assertEquals("ACKNOWLEDGED", location.locationParam("flash"))

        assertEquals(DriftStatus.ACKNOWLEDGED, services.drift.byId(item.id)?.status)
        assertEquals(
            baselineBefore.expectedValue,
            services.baselines.findFor(item.groupId, item.kind, item.key)?.expectedValue,
            "acknowledging must never rewrite the baseline",
        )
    }

    @Test
    fun `accepting a finding rewrites the baseline but not earlier runs`() = withApp { services, client ->
        client.login()
        val latest = services.audits.latestCompleted()
        val item = services.drift.list(DriftFilter(status = DriftStatus.OPEN))
            .first { it.actualValue != null && it.runId == latest?.id }
        val recorded = item.actualValue!!
        val findingsBefore = services.drift.count()
        val previousRunFindings = services.drift.forRun(item.runId).size

        val csrf = client.csrfToken("/drift/${item.id}")
        val response = client.submit("/drift/${item.id}/accept-baseline", csrf = csrf, fields = emptyMap())
        assertEquals(HttpStatusCode.Found, response.status)
        assertEquals("BASELINE_ACCEPTED", response.location().orEmpty().locationParam("flash"))

        assertEquals(
            recorded,
            services.baselines.findFor(item.groupId, item.kind, item.key)?.expectedValue,
            "accepting must adopt the recorded value as the baseline",
        )
        assertEquals(DriftStatus.ACCEPTED, services.drift.byId(item.id)?.status)
        assertEquals(findingsBefore, services.drift.count(), "accepting must not rewrite historical findings")
        assertEquals(previousRunFindings, services.drift.forRun(item.runId).size)
    }

    @Test
    fun `running an audit records a new completed run`() = withApp { services, client ->
        client.login()
        val before = services.audits.count()
        val csrf = client.csrfToken("/audits")
        val response = client.submit("/audits", csrf = csrf, fields = emptyMap())

        assertEquals(HttpStatusCode.Found, response.status)
        val location = response.location().orEmpty()
        val runId = location.locationPath().removePrefix("/audits/").toLongOrNull()
        assertNotNull(runId, "expected a redirect into the new run, got $location")
        assertEquals("AUDIT_COMPLETE", location.locationParam("flash"))

        val run = services.audits.byId(runId)
        assertNotNull(run)
        assertEquals(RunStatus.COMPLETED, run.status)
        assertTrue(run.hostsChecked > 0, "the audit should evaluate the seeded hosts")
        assertEquals(before + 1, services.audits.count())
        assertTrue(client.get("/audits/$runId").bodyAsText().contains("Run #$runId"))
    }

    @Test
    fun `enrolling a host persists it and it survives a reload`() = withApp { services, client ->
        client.login()
        val group = services.hosts.groups().first()
        val csrf = client.csrfToken("/hosts/new")
        val response = client.submit(
            "/hosts",
            csrf = csrf,
            fields = mapOf(
                "hostname" to "edge-fra-09",
                "groupId" to group.id.toString(),
                "os" to "Ubuntu 24.04 LTS",
                "ipAddress" to "10.20.4.19",
                "agentVersion" to "1.8.2",
            ),
        )
        assertEquals(HttpStatusCode.Found, response.status)
        val location = response.location().orEmpty()
        val hostId = location.locationPath().removePrefix("/hosts/").toLongOrNull()
        assertNotNull(hostId, "expected a redirect to the new host, got $location")
        assertEquals("HOST_CREATED", location.locationParam("flash"))

        assertEquals("edge-fra-09", services.hosts.byId(hostId)?.hostname)

        val detail = client.get("/hosts/$hostId")
        assertEquals(HttpStatusCode.OK, detail.status)
        assertTrue(detail.bodyAsText().contains("edge-fra-09"))
        assertTrue(client.get("/hosts").bodyAsText().contains("edge-fra-09"), "new host must appear in the list")
    }

    @Test
    fun `invalid host submission keeps the typed values and reports the field error`() = withApp { _, client ->
        client.login()
        val csrf = client.csrfToken("/hosts/new")
        val response = client.submit(
            "/hosts",
            csrf = csrf,
            fields = mapOf(
                "hostname" to "Not A Host!",
                "groupId" to "0",
                "os" to "Ubuntu 24.04 LTS",
                "ipAddress" to "999",
                "agentVersion" to "1.8.2",
            ),
        )
        assertEquals(HttpStatusCode.BadRequest, response.status)
        val html = response.bodyAsText()
        assertTrue(html.contains("Use 2-63 lowercase characters"), "hostname error missing")
        assertTrue(html.contains("Not A Host!"), "typed value must be preserved")
        assertTrue(html.contains("aria-invalid=\"true\""), "invalid field must be announced")
    }

    @Test
    fun `host detail renders the baseline comparison`() = withApp { services, client ->
        client.login()
        val host = services.hosts.list().first { it.driftCount > 0 }
        val response = client.get("/hosts/${host.id}")
        assertEquals(HttpStatusCode.OK, response.status)
        val html = response.bodyAsText()
        assertTrue(html.contains("Baseline vs recorded"))
        assertTrue(html.contains("Compliance at a glance"))
        assertTrue(html.contains(host.hostname))
    }

    @Test
    fun `every primary screen renders seeded content`() = withApp { _, client ->
        client.login()
        val expectations = mapOf(
            "/" to "Drift overview",
            "/drift" to "Drift report",
            "/hosts" to "Host inventory",
            "/groups" to "Host groups",
            "/baselines" to "Baselines",
            "/audits" to "Audit runs",
        )
        expectations.forEach { (path, marker) ->
            val response = client.get(path)
            assertEquals(HttpStatusCode.OK, response.status, "$path should render")
            val html = response.bodyAsText()
            assertTrue(html.contains(marker), "$path should contain $marker")
            assertTrue(html.length > 2500, "$path looks empty (${html.length} bytes)")
        }
    }

    @Test
    fun `unknown routes render the in-app 404`() = withApp { _, client ->
        client.login()
        val response = client.get("/not-a-real-page")
        assertEquals(HttpStatusCode.NotFound, response.status)
        val html = response.bodyAsText()
        assertTrue(html.contains("Page not found"))
        assertTrue(html.contains("Driftwatch"), "404 should stay inside the app shell")
    }

    @Test
    fun `security headers are set on every response`() = withApp { _, client ->
        val response = client.get("/login")
        assertEquals("nosniff", response.headers["X-Content-Type-Options"])
        assertEquals("DENY", response.headers["X-Frame-Options"])
        assertEquals("strict-origin-when-cross-origin", response.headers["Referrer-Policy"])
        val csp = response.headers["Content-Security-Policy"].orEmpty()
        assertTrue(csp.contains("default-src 'self'"), "csp missing default-src: $csp")
        assertTrue(csp.contains("script-src 'self'"), "csp missing script-src: $csp")
        assertTrue(!csp.contains("unsafe-inline"), "csp must not rely on unsafe-inline")
    }

    @Test
    fun `static assets referenced by the html are served`() = withApp { _, client ->
        val loginHtml = client.get("/login").bodyAsText()
        val assets = Regex("(?:href|src)=\"(/static/[^\"]+)\"").findAll(loginHtml)
            .map { it.groupValues[1] }
            .toSet()
        assertTrue(assets.isNotEmpty(), "the page should reference static assets")
        assets.forEach { asset ->
            val response = client.get(asset)
            assertEquals(HttpStatusCode.OK, response.status, "$asset must be served")
        }
    }

    @Test
    fun `charts are not readable without a session`() = withApp { _, client ->
        // Redirects on GET are followed by the test client, so assert where the request ends up.
        val response = client.get("/charts/severity.svg")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("/login", response.path(), "the chart must not be served to an anonymous caller")
        assertTrue(response.bodyAsText().contains("Sign in to Driftwatch"))
    }

    @Test
    fun `logout clears the session`() = withApp { _, client ->
        client.login()
        assertEquals(HttpStatusCode.OK, client.get("/").status)
        val csrf = client.csrfToken("/")
        val logout = client.submit("/logout", csrf = csrf, fields = emptyMap())
        assertEquals(HttpStatusCode.Found, logout.status)
        assertEquals("SIGNED_OUT", logout.location().orEmpty().locationParam("flash"))

        val after = client.get("/")
        assertEquals(HttpStatusCode.OK, after.status)
        assertEquals("/", after.path(), "the signed-out front door renders the sign-in screen")
        assertTrue(after.bodyAsText().contains("Sign in to Driftwatch"))
        assertEquals("/login", client.get("/drift").path(), "protected screens still bounce to login")
    }
}
