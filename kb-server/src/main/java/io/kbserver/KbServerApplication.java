package io.kbserver;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class KbServerApplication {

	public static void main(String[] args) {
		SpringApplication.run(KbServerApplication.class, args);
	}
}
