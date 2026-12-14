package ek.dk.yogaFestival;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;

@SpringBootApplication
@EnableScheduling
public class YogaFestivalApplication {

    public static void main(String[] args) {
        SpringApplication.run(YogaFestivalApplication.class, args);
    }

    @Bean
    Clock applicationClock() {
        return Clock.systemDefaultZone();
    }

}
