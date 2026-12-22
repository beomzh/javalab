package com.example.chaoslab;

import com.example.chaoslab.env.Deployment;
import com.example.chaoslab.guard.ChaosProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.support.SpringBootServletInitializer;

@SpringBootApplication
@EnableConfigurationProperties(ChaosProperties.class)
public class ChaosLabApplication extends SpringBootServletInitializer {

    public static void main(String[] args) {
        SpringApplication.run(ChaosLabApplication.class, args);
    }

    /** 외장 WAS는 main이 아니라 이 메서드로 앱을 띄운다. */
    @Override
    protected SpringApplicationBuilder configure(SpringApplicationBuilder builder) {
        return builder.sources(ChaosLabApplication.class)
                .properties(Deployment.PROPERTY + "=" + Deployment.EXTERNAL_WAS);
    }
}
