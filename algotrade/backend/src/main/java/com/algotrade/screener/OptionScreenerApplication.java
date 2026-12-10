package com.algotrade.screener;

import com.algotrade.screener.config.FlattradeProperties;
import com.algotrade.screener.config.ScreenerProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import java.time.Clock;

@SpringBootApplication
@EnableConfigurationProperties({ScreenerProperties.class, FlattradeProperties.class})
public class OptionScreenerApplication {

    public static void main(String[] args) {
        SpringApplication.run(OptionScreenerApplication.class, args);
    }

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
