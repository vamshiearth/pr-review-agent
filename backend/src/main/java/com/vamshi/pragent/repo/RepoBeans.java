package com.vamshi.pragent.repo;

import jakarta.persistence.EntityManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;

/**
 * Spring Data's classpath scan does not pick up the nested repository
 * interfaces declared in {@link Repos}, so register them explicitly as
 * beans using a JpaRepositoryFactory.
 */
@Configuration
public class RepoBeans {
  private final JpaRepositoryFactory factory;
  public RepoBeans(EntityManager em) { this.factory = new JpaRepositoryFactory(em); }
  @Bean public Repos.Installations installations() { return factory.getRepository(Repos.Installations.class); }
  @Bean public Repos.Repositories repositories() { return factory.getRepository(Repos.Repositories.class); }
  @Bean public Repos.Deliveries deliveries() { return factory.getRepository(Repos.Deliveries.class); }
  @Bean public Repos.PullRequests pullRequests() { return factory.getRepository(Repos.PullRequests.class); }
  @Bean public Repos.Jobs jobs() { return factory.getRepository(Repos.Jobs.class); }
  @Bean public Repos.Findings findings() { return factory.getRepository(Repos.Findings.class); }
  @Bean public Repos.Chunks chunks() { return factory.getRepository(Repos.Chunks.class); }
}
