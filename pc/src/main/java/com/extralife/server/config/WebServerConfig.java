package com.extralife.server.config;

import org.apache.catalina.connector.Connector;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Dos conectores:
 * <ul>
 *   <li>HTTPS en {@code server.port} (8443), en todas las interfaces: API del móvil.</li>
 *   <li>HTTP en {@code extralife.admin-port} (8080), solo en 127.0.0.1: panel de administración.</li>
 * </ul>
 */
@Configuration
public class WebServerConfig {

    @Bean
    @ConditionalOnProperty(name = "extralife.port-routing", havingValue = "true", matchIfMissing = true)
    public WebServerFactoryCustomizer<TomcatServletWebServerFactory> adminConnector(ExtraLifeProperties props) {
        return factory -> {
            Connector connector = new Connector(TomcatServletWebServerFactory.DEFAULT_PROTOCOL);
            connector.setPort(props.adminPort());
            connector.setProperty("address", "127.0.0.1");
            factory.addAdditionalTomcatConnectors(connector);
        };
    }
}
