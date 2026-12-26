
package com.vamshi.pragent;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;
import com.vamshi.pragent.config.AppProperties;
import com.vamshi.pragent.config.ClaudeProperties;
import com.vamshi.pragent.config.ProviderPolicy;
@SpringBootApplication @EnableScheduling @EnableConfigurationProperties({AppProperties.class, ClaudeProperties.class, ProviderPolicy.class})
public class PrAgentApplication { public static void main(String[] a){ SpringApplication.run(PrAgentApplication.class,a);} }
