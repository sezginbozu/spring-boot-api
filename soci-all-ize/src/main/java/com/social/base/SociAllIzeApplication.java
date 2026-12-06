package com.social.base;

import com.infobip.spring.data.jpa.EnableExtendedJpaRepositories;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.cloud.openfeign.EnableFeignClients;

@EnableFeignClients
@EnableExtendedJpaRepositories
@SpringBootApplication(exclude = { UserDetailsServiceAutoConfiguration.class })
public class SociAllIzeApplication {
    public static void main(String[] args) {
        SpringApplication.run(SociAllIzeApplication.class, args);
    }

}
