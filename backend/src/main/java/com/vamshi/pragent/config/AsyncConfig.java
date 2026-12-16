package com.vamshi.pragent.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
public class AsyncConfig {
  @Bean
  public ThreadPoolTaskExecutor reviewExecutor() {
    return pool("review-", 2, 4, 100);
  }

  // File workers also handle local rules. The provider has its own shared budget.
  @Bean
  public ThreadPoolTaskExecutor fileExecutor() {
    return pool("file-", 8, 8, 200);
  }

  private ThreadPoolTaskExecutor pool(String name, int core, int max, int queue) {
    var pool = new ThreadPoolTaskExecutor();
    pool.setCorePoolSize(core);
    pool.setMaxPoolSize(max);
    pool.setQueueCapacity(queue);
    pool.setThreadNamePrefix(name);
    return pool;
  }
}
