package com.dylanmcneil.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

import java.io.IOException;
import java.time.Duration;

/**
 * Serves the Angular build from classpath:/static and falls back to index.html
 * for client-side routes (e.g. /about), so deep links and refreshes work.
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
				.setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable());

		// index.html, favicon.ico, theme-init.js and client-side routes
		registry.addResourceHandler("/**")
				.addResourceLocations("classpath:/static/")
				// Revalidate via Last-Modified (304s). Setting this also stops Spring Security's default
				// "no-store", which would force every visit to re-download the bundles.
				.setCacheControl(CacheControl.noCache())
				.resourceChain(true)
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
}
