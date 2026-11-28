package com.dylanmcneil.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.EncodedResourceResolver;
import org.springframework.web.servlet.resource.PathResourceResolver;
import org.springframework.web.servlet.resource.ResourceResolverChain;

import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;

/**
 * Serves the Angular build from classpath:/static and falls back to index.html
 * for client-side routes (e.g. /about), so deep links and refreshes work.
 *
 * <p>The frontend build writes a Brotli ({@code .br}) and a gzip ({@code .gz}) copy next to each text file
 * ({@code frontend/precompress.mjs}). {@link BrotliFirst} sends the smallest one the browser accepts, with
 * {@code Content-Encoding} and {@code Vary: Accept-Encoding}, so bundles are compressed once, at build time and at
 * the highest level, instead of on every request (the app has a tenth of a CPU). Tomcat's own compression
 * ({@code server.compression}) leaves a response that already has a {@code Content-Encoding} alone, and still
 * compresses the API's JSON.
 */
@Configuration
public class SpaWebConfig implements WebMvcConfigurer {

	/**
	 * Files the Angular build names after a hash of their content ({@code outputHashing: all}), so a given URL never
	 * changes and browsers can keep it for a year without asking again. A new release has new names.
	 */
	static final String[] HASHED_BUNDLES = {"/main-*.js", "/polyfills-*.js", "/chunk-*.js", "/styles-*.css",
			"/media/**"};

	@Override
	public void addResourceHandlers(ResourceHandlerRegistry registry) {
		// More specific than /** below, so these win for the files they match; a missing one is a plain 404
		registry.addResourceHandler(HASHED_BUNDLES)
				.addResourceLocations("classpath:/static/")
				.setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
				.resourceChain(true)
				.addResolver(new BrotliFirst());

		// index.html, favicon.ico, theme-init.js and client-side routes
		registry.addResourceHandler("/**")
				.addResourceLocations("classpath:/static/")
				// Revalidate via Last-Modified (304s). Setting this also stops Spring Security's default
				// "no-store", which would force every visit to re-download the bundles.
				.setCacheControl(CacheControl.noCache())
				.resourceChain(true)
				.addResolver(new BrotliFirst())
				.addResolver(new PathResourceResolver() {
					@Override
					protected Resource getResource(String resourcePath, Resource location) throws IOException {
						// The default lookup, which also refuses a resolved file outside the location
						Resource requested = super.getResource(resourcePath, location);
						if (requested != null) {
							return requested;
						}
						// Unknown API/actuator paths and missing files (anything with an extension) stay 404
						if (resourcePath.startsWith("api/") || resourcePath.startsWith("actuator/")
								|| resourcePath.contains(".")) {
							return null;
						}
						Resource index = new ClassPathResource("/static/index.html");
						return index.exists() ? index : null;
					}
				});
	}

	/**
	 * {@link EncodedResourceResolver}, preferring Brotli whenever the browser accepts it. Spring tries the codings in
	 * the order the browser lists them, and browsers list gzip first ({@code gzip, deflate, br, zstd}), so they would
	 * otherwise get the gzip copy, about 14% bigger.
	 */
	static final class BrotliFirst extends EncodedResourceResolver {

		private static final String ACCEPT_ENCODING = "Accept-Encoding";

		@Override
		protected @Nullable Resource resolveResourceInternal(@Nullable HttpServletRequest request, String requestPath,
				List<? extends Resource> locations, ResourceResolverChain chain) {
			return super.resolveResourceInternal(request == null ? null : brotliFirst(request), requestPath, locations,
					chain);
		}

		private static HttpServletRequest brotliFirst(HttpServletRequest request) {
			String accepted = request.getHeader(ACCEPT_ENCODING);
			if (accepted == null
					|| Arrays.stream(accepted.split(",")).noneMatch(c -> c.trim().equalsIgnoreCase("br"))) {
				return request;
			}
			return new HttpServletRequestWrapper(request) {
				@Override
				public @Nullable String getHeader(String name) {
					return ACCEPT_ENCODING.equalsIgnoreCase(name) ? "br, " + accepted : super.getHeader(name);
				}
			};
		}
	}
}
