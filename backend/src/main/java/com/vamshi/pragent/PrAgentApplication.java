package com.vamshi.pragent;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableAsync;
import com.vamshi.pragent.config.AppProperties;
@SpringBootApplication @EnableAsync @EnableConfigurationProperties(AppProperties.class) @EnableJpaRepositories(basePackages="com.vamshi.pragent.repo")
public class PrAgentApplication { public static void main(String[] a){ SpringApplication.run(PrAgentApplication.class,a);} }
