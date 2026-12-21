package dev.safekin.service;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication
public class HostApplication {
    public static void main(String[] args) {
        // A hosted one-off job reuses this image. It never starts the web service.
        String job = System.getenv("SAFEKIN_JOB");
        if (job != null) System.exit(SchemaJob.run(job, System::getenv, System.out::println));
        SpringApplication.run(HostApplication.class, args);
    }

    @Bean
    Clock hostClock() {
        return Clock.systemUTC();
    }
}
