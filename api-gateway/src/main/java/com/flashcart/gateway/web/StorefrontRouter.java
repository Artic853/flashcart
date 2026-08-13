package com.flashcart.gateway.web;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.server.RequestPredicates;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerResponse;

/**
 * Serves the storefront at "/" explicitly.
 *
 * <p>The page also resolves as a plain static resource at /index.html, but
 * pinning "/" here means the entry point does not depend on welcome-page
 * auto-configuration behaving a particular way in a WebFlux gateway. No route
 * predicate in application.yml matches "/", so nothing is shadowed.
 */
@Configuration
public class StorefrontRouter {

    @Bean
    public RouterFunction<ServerResponse> storefrontIndex() {
        return RouterFunctions.route(RequestPredicates.GET("/"), request ->
                ServerResponse.ok()
                        .contentType(MediaType.TEXT_HTML)
                        .body(BodyInserters.fromResource(new ClassPathResource("static/index.html"))));
    }
}
