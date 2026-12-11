/*
 * Copyright © Edifice, 2026
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package fr.wseduc.webutils.http;

import io.vertx.core.MultiMap;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.RequestOptions;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.Arrays;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class CacheBanHandlerTest {

	private static final String SESSION = "0f6c1b2e-5e8a-4b8e-9d2a-3b9a1f2c4d5e:Ab+c/D=";
	private static final String HOST = "tenant.edifice.io";

	private static Vertx vertx;
	private static HttpServer server;
	private static HttpClient client;

	/** Annotation and config of the next request, read by the test server. */
	private static volatile CacheBanHandler handler;
	private static volatile JsonObject config;
	private static volatile int status;

	@CacheBan(urls = "^/userbook/preference", session = true)
	public void urlAndSession() {}

	@CacheBan(urls = {"^/a", "^/b"}, host = true)
	public void urlsAndHost() {}

	@CacheBan(host = true, session = true)
	public void hostAndSession() {}

	@CacheBan
	public void empty() {}

	public void notAnnotated() {}

	@BeforeClass
	public static void start() throws Exception {
		vertx = Vertx.vertx();
		server = vertx.createHttpServer().requestHandler(request -> {
			if (handler != null) {
				handler.install(request, config);
			}
			request.response().setStatusCode(status).end("ok");
		});
		server.listen(0).toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
		client = vertx.createHttpClient();
	}

	@AfterClass
	public static void stop() throws Exception {
		vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
	}

	private static CacheBanHandler of(String method) throws Exception {
		return CacheBanHandler.of(CacheBanHandlerTest.class.getMethod(method).getAnnotation(CacheBan.class));
	}

	private static MultiMap call(String method, int responseStatus, JsonObject conf, boolean withSession)
			throws Exception {
		handler = of(method);
		config = conf;
		status = responseStatus;
		final RequestOptions options = new RequestOptions().setMethod(HttpMethod.PUT)
				.setHost("localhost").setPort(server.actualPort()).setURI("/userbook/preference/language")
				.putHeader("Host", HOST);
		if (withSession) {
			options.putHeader("Cookie", "theme=x; oneSessionId=" + SESSION + "; langVersion=1");
		}
		final HttpClientResponse response = client.request(options)
				.compose(req -> req.send())
				.toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
		assertEquals(responseStatus, response.statusCode());
		return response.headers();
	}

	@Test
	public void urlAndSessionOnSuccess() throws Exception {
		final MultiMap headers = call("urlAndSession", 200, new JsonObject(), true);
		assertEquals("^/userbook/preference", headers.get(CacheBanHandler.BAN_URL));
		assertEquals(SESSION, headers.get(CacheBanHandler.BAN_SESSION));
		assertNull(headers.get(CacheBanHandler.BAN_HOST));
	}

	@Test
	public void noHeaderOnError() throws Exception {
		for (int s : Arrays.asList(301, 400, 401, 404, 500)) {
			final MultiMap headers = call("urlAndSession", s, new JsonObject(), true);
			assertNull("status " + s, headers.get(CacheBanHandler.BAN_URL));
			assertNull("status " + s, headers.get(CacheBanHandler.BAN_SESSION));
		}
	}

	@Test
	public void noHeaderWithoutSessionCookie() throws Exception {
		final MultiMap headers = call("urlAndSession", 200, new JsonObject(), false);
		assertNull(headers.get(CacheBanHandler.BAN_URL));
		assertNull(headers.get(CacheBanHandler.BAN_SESSION));
	}

	@Test
	public void currentHostWhenNoConfiguredHosts() throws Exception {
		final MultiMap headers = call("urlsAndHost", 204, new JsonObject().put("cache-ban-hosts", new JsonArray()), false);
		assertEquals("(^/a|^/b)", headers.get(CacheBanHandler.BAN_URL));
		assertEquals("^(tenant\\.edifice\\.io)$", headers.get(CacheBanHandler.BAN_HOST));
		assertNull(headers.get(CacheBanHandler.BAN_SESSION));
	}

	@Test
	public void configuredHosts() throws Exception {
		final JsonObject conf = new JsonObject().put("cache-ban-hosts", new JsonArray().add("a.edifice.io").add("b.edifice.io"));
		final MultiMap headers = call("hostAndSession", 200, conf, true);
		assertNull(headers.get(CacheBanHandler.BAN_URL));
		assertEquals("^(a\\.edifice\\.io|b\\.edifice\\.io)$", headers.get(CacheBanHandler.BAN_HOST));
		assertEquals(SESSION, headers.get(CacheBanHandler.BAN_SESSION));
	}

	@Test
	public void notAnnotatedMethod() throws Exception {
		assertNull(of("notAnnotated"));
		final MultiMap headers = call("notAnnotated", 200, new JsonObject(), true);
		assertNull(headers.get(CacheBanHandler.BAN_URL));
		assertNull(headers.get(CacheBanHandler.BAN_HOST));
		assertNull(headers.get(CacheBanHandler.BAN_SESSION));
	}

	@Test(expected = IllegalArgumentException.class)
	public void annotationWithoutCriterionIsRejected() throws Exception {
		of("empty");
	}

	@Test
	public void disabledUnlessConfigured() throws Exception {
		final CacheBan annotation = CacheBanHandlerTest.class.getMethod("urlAndSession").getAnnotation(CacheBan.class);
		assertNull(CacheBanHandler.of(annotation, null));
		assertNull(CacheBanHandler.of(annotation, new JsonObject()));
		assertNull(CacheBanHandler.of(annotation, new JsonObject().put("ban-cache-enabled", false)));
		assertNotNull(CacheBanHandler.of(annotation, new JsonObject().put("ban-cache-enabled", true)));
		// Disabled: even an invalid annotation is ignored
		final CacheBan empty = CacheBanHandlerTest.class.getMethod("empty").getAnnotation(CacheBan.class);
		assertNull(CacheBanHandler.of(empty, new JsonObject()));
	}

	@Test
	public void escapeRegex() {
		assertEquals("a\\.b\\(c\\)\\+\\$", CacheBanHandler.escapeRegex("a.b(c)+$"));
	}

}
