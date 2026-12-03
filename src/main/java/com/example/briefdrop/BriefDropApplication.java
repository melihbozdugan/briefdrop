package com.example.briefdrop;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class BriefDropApplication {

    public static void main(String[] args) {
        SpringApplication.run(BriefDropApplication.class, args);
    }

}
