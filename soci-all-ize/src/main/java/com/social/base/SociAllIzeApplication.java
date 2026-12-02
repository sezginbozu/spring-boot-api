package com.social.base;

import com.infobip.spring.data.jpa.EnableExtendedJpaRepositories;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.Scanner;

@EnableFeignClients
@EnableExtendedJpaRepositories
@SpringBootApplication(exclude = { UserDetailsServiceAutoConfiguration.class })
public class SociAllIzeApplication {
    public static void main(String[] args) {
        ConfigurableApplicationContext context = SpringApplication.run(SociAllIzeApplication.class, args);
        try (Scanner scanner = new Scanner(System.in)) {
            scanner.nextLine();
        } finally {
            int exitCode = SpringApplication.exit(context);
            context.close();
        }
    }

}
