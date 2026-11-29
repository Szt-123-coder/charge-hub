package com.chargehub;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@EnableScheduling
@ConfigurationPropertiesScan
@MapperScan(basePackages = "com.chargehub", annotationClass = org.apache.ibatis.annotations.Mapper.class)
public class ChargeHubApplication {

    public static void main(String[] args) {
        SpringApplication.run(ChargeHubApplication.class, args);
    }
}
