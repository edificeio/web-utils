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

import fr.wseduc.webutils.request.CookieHelper;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Adds {@code X-Ban-*} headers to successful responses.
 * <p>
 * On a 2xx response, the following headers are added:
 * <ul>
 *     <li>{@code X-Ban-Url}: the urls() regexes (joined as {@code (a|b)} if several);</li>
 *     <li>{@code X-Ban-Host}: if host(), {@code ^(d1|d2)$} built from the module config
 *     array {@code cache-ban-hosts}, or from the host of the current request if it is empty;</li>
 *     <li>{@code X-Ban-Session}: if session(), the raw value of the {@code oneSessionId}
 *     cookie of the current request.</li>
 * </ul>
 * At least one criterion is required, so that the whole cache is never banned.
 * <p>
 */
public final class CacheBanHandler {

	public static final String BAN_URL = "X-Ban-Url";
	public static final String BAN_HOST = "X-Ban-Host";
	public static final String BAN_SESSION = "X-Ban-Session";
	public static final String HOSTS_CONFIG = "cache-ban-hosts";
	public static final String ENABLED_CONFIG = "ban-cache-enabled";
	public static final String SESSION_COOKIE = "oneSessionId";

	private final String urlRegex;
	private final boolean host;
	private final boolean session;

	private CacheBanHandler(String urlRegex, boolean host, boolean session) {
		this.urlRegex = urlRegex;
		this.host = host;
		this.session = session;
	}

	/**
	 * @param annotation the annotation of the controller method
	 * @param config the module config
	 * @return the handler, or null if the annotation is null or if {@code ban-cache-enabled}
	 * is not true in the config (the annotation is then ignored, no header is ever added)
	 * @throws IllegalArgumentException if the annotation has no criterion
	 */
	public static CacheBanHandler of(CacheBan annotation, JsonObject config) {
		if (config == null || !Boolean.TRUE.equals(config.getBoolean(ENABLED_CONFIG, false))) {
			return null;
		}
		return of(annotation);
	}

	/**
	 * @param annotation the annotation of the controller method
	 * @return the handler, or null if the annotation is null
	 * @throws IllegalArgumentException if the annotation has no criterion
	 */
	public static CacheBanHandler of(CacheBan annotation) {
		if (annotation == null) {
			return null;
		}
		final List<String> urls = new ArrayList<>();
		for (String url : annotation.urls()) {
			if (url != null && !url.trim().isEmpty()) {
				urls.add(url.trim());
			}
		}
		final String urlRegex = urls.isEmpty() ? null :
				(urls.size() == 1 ? urls.get(0) : "(" + String.join("|", urls) + ")");
		if (urlRegex == null && !annotation.host() && !annotation.session()) {
			throw new IllegalArgumentException("@CacheBan needs at least one criterion (urls, host or session).");
		}
		return new CacheBanHandler(urlRegex, annotation.host(), annotation.session());
	}

	/** Registers the headers, added only if the response status is 2xx when its headers are written. */
	public void install(final HttpServerRequest request, final JsonObject config) {
		final HttpServerResponse response = request.response();
		response.headersEndHandler(v -> {
			final int status = response.getStatusCode();
			if (status < 200 || status >= 300) {
				return;
			}
			for (Map.Entry<String, String> header : headers(request, config).entrySet()) {
				response.putHeader(header.getKey(), header.getValue());
			}
		});
	}

	/**
	 * @return the ban headers for this request, or an empty map if a required criterion
	 * cannot be computed (the ban would then be broader than wanted).
	 */
	Map<String, String> headers(HttpServerRequest request, JsonObject config) {
		final Map<String, String> headers = new LinkedHashMap<>();
		if (urlRegex != null) {
			headers.put(BAN_URL, urlRegex);
		}
		if (host) {
			final String hostRegex = hostRegex(hosts(request, config));
			if (hostRegex == null) {
				return Collections.emptyMap();
			}
			headers.put(BAN_HOST, hostRegex);
		}
		if (session) {
			final String sessionId = CookieHelper.get(SESSION_COOKIE, request);
			if (sessionId == null || sessionId.trim().isEmpty()) {
				return Collections.emptyMap();
			}
			headers.put(BAN_SESSION, sessionId);
		}
		return headers;
	}

	private static List<String> hosts(HttpServerRequest request, JsonObject config) {
		final List<String> hosts = new ArrayList<>();
		final JsonArray configured = config != null ? config.getJsonArray(HOSTS_CONFIG) : null;
		if (configured != null) {
			for (Object o : configured) {
				if (o instanceof String && !((String) o).trim().isEmpty()) {
					hosts.add(((String) o).trim());
				}
			}
		}
		if (hosts.isEmpty()) {
			final String current = Renders.getHost(request);
			if (current != null && !current.trim().isEmpty()) {
				hosts.add(current.trim());
			}
		}
		return hosts;
	}

	/** {@code ^(d1|d2)$}, each domain being matched literally. */
	static String hostRegex(List<String> hosts) {
		if (hosts == null || hosts.isEmpty()) {
			return null;
		}
		final List<String> escaped = new ArrayList<>();
		for (String h : hosts) {
			escaped.add(escapeRegex(h));
		}
		return "^(" + String.join("|", escaped) + ")$";
	}

	private static final List<Character> REGEX_META = Arrays.asList(
			'\\', '.', '^', '$', '|', '?', '*', '+', '(', ')', '[', ']', '{', '}');

	/** Escapes the regex metacharacters (PCRE, as used by Varnish). */
	static String escapeRegex(String value) {
		final StringBuilder sb = new StringBuilder(value.length() + 8);
		for (char c : value.toCharArray()) {
			if (REGEX_META.contains(c)) {
				sb.append('\\');
			}
			sb.append(c);
		}
		return sb.toString();
	}

}
