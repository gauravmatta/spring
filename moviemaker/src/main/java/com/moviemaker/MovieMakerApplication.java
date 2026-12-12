package com.moviemaker;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling // polls the AI service for scene render progress
public class MovieMakerApplication {

    public static void main(String[] args) {
        SpringApplication.run(MovieMakerApplication.class, args);
    }
}
