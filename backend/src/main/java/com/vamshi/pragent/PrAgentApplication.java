
package com.vamshi.pragent;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableAsync;
import com.vamshi.pragent.config.AppProperties;
import com.vamshi.pragent.config.ProviderPolicy;
@SpringBootApplication @EnableAsync @EnableConfigurationProperties({AppProperties.class, ProviderPolicy.class})
public class PrAgentApplication { public static void main(String[] a){ SpringApplication.run(PrAgentApplication.class,a);} }
