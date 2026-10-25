package com.ssafy.nightingale;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class NightingaleApplication {

  public static void main(String[] args) {
    SpringApplication.run(NightingaleApplication.class, args);
  }
}
