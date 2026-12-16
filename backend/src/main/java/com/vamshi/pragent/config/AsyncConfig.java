package com.vamshi.pragent.config;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import java.util.concurrent.Executor;
@Configuration public class AsyncConfig {
  @Bean(name="reviewExecutor") public Executor reviewExecutor(){
    var e=new ThreadPoolTaskExecutor(); e.setCorePoolSize(2); e.setMaxPoolSize(4); e.setQueueCapacity(100);
    e.setThreadNamePrefix("review-"); e.initialize(); return e; }
  /** Bounded fan-out for the per-file analysis inside ONE review. The
   *  baseline benchmark (Dec 15, 2026) showed a review's wall-clock was the
   *  SUM of per-file LLM latencies (~25 s each, strictly sequential); with
   *  8 workers a multi-file PR costs roughly ceil(files/8) file latencies.
   *  Bounded so a 50-file PR cannot open 50 simultaneous LLM calls. */
  @Bean(name="fileExecutor") public Executor fileExecutor(){
    var e=new ThreadPoolTaskExecutor(); e.setCorePoolSize(8); e.setMaxPoolSize(8); e.setQueueCapacity(200);
    e.setThreadNamePrefix("file-"); e.initialize(); return e; } }
