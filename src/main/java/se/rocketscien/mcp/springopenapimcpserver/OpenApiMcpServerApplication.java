package se.rocketscien.mcp.springopenapimcpserver;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@ConfigurationPropertiesScan
@SpringBootApplication
class OpenApiMcpServerApplication {

    static void main(String[] args) {
        SpringApplication.run(OpenApiMcpServerApplication.class, args);
    }
}
