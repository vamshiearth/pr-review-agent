
package com.vamshi.pragent.config;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import java.util.concurrent.Executor;
@Configuration public class AsyncConfig {
  @Bean(name="reviewExecutor") public Executor reviewExecutor(){
    var e=new ThreadPoolTaskExecutor(); e.setCorePoolSize(2); e.setMaxPoolSize(4); e.setQueueCapacity(100);
    e.setThreadNamePrefix("review-"); e.initialize(); return e; } }
