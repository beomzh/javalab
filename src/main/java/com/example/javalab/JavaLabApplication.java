package com.example.javalab;

import com.example.javalab.env.Deployment;
import com.example.javalab.guard.ChaosProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.support.SpringBootServletInitializer;

@SpringBootApplication
@EnableConfigurationProperties(ChaosProperties.class)
public class JavaLabApplication extends SpringBootServletInitializer {

    public static void main(String[] args) {
        SpringApplication.run(JavaLabApplication.class, args);
    }

    /** 외장 WAS는 main이 아니라 이 메서드로 앱을 띄운다. */
    @Override
    protected SpringApplicationBuilder configure(SpringApplicationBuilder builder) {
        return builder.sources(JavaLabApplication.class)
                .properties(Deployment.PROPERTY + "=" + Deployment.EXTERNAL_WAS);
    }
}
