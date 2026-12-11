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

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Invalidates Varnish cache entries once the annotated controller method succeeds.
 * <p>
 * On a 2xx response, the following headers are added; Varnish reads them, bans the
 * matching objects (criteria combined with AND) and strips them before answering the client:
 * <ul>
 *     <li>{@code X-Ban-Url}: the {@link #urls()} regexes (joined as {@code (a|b)} if several);</li>
 *     <li>{@code X-Ban-Host}: if {@link #host()}, {@code ^(d1|d2)$} built from the module config
 *     array {@code cache-ban-hosts}, or from the host of the current request if it is empty;</li>
 *     <li>{@code X-Ban-Session}: if {@link #session()}, the raw value of the {@code oneSessionId}
 *     cookie of the current request.</li>
 * </ul>
 * Only responses going through Varnish (routes declared in its locations) can trigger a ban.
 * At least one criterion is required, so that the whole cache is never banned.
 * <p>
 * Disabled unless the module config has {@code "ban-cache-enabled": true}: the annotation
 * is then ignored and no header is added.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface CacheBan {

	/** Regexes on the URL of the cached objects to ban. */
	String[] urls() default {};

	/** Restrict the ban to the configured domains ({@code cache-ban-hosts}) or the current host. */
	boolean host() default false;

	/** Restrict the ban to the objects of the current session ({@code oneSessionId}). */
	boolean session() default false;

}
