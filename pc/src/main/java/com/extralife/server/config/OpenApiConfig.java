package com.extralife.server.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI extraLifeOpenApi() {
        return new OpenAPI()
                .info(new Info().title("ExtraLife API").version("v1")
                        .description("API del servidor de ExtraLife para la app Android. "
                                + "Todas las rutas salvo /ping y /pair exigen 'Authorization: Bearer <token>'."))
                .components(new Components().addSecuritySchemes("device",
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer")))
                .addSecurityItem(new SecurityRequirement().addList("device"));
    }

    @Bean
    public GroupedOpenApi mobileApi() {
        return GroupedOpenApi.builder().group("v1-movil").pathsToMatch("/api/v1/**").build();
    }

    @Bean
    public GroupedOpenApi adminApi() {
        return GroupedOpenApi.builder().group("admin-panel").pathsToMatch("/admin/api/**").build();
    }
}
