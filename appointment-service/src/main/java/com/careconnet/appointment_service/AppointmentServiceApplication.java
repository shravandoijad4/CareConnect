package com.careconnet.appointment_service;

import java.util.TimeZone;

import com.careconnet.appointment_service.config.FeignClientConfig;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;

@SpringBootApplication
@EnableFeignClients(
		defaultConfiguration = FeignClientConfig.class
)
public class AppointmentServiceApplication {

	public static void main(String[] args) {
		TimeZone.setDefault(TimeZone.getTimeZone(System.getenv().getOrDefault("APP_TIMEZONE", "Asia/Kolkata")));
		SpringApplication.run(AppointmentServiceApplication.class, args);
	}

}
