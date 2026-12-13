package com.railserve;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableJpaRepositories(considerNestedRepositories = true) // repositories are nested interfaces in Repositories.java
public class RailServeApplication {
    public static void main(String[] args) { SpringApplication.run(RailServeApplication.class, args); }
}
