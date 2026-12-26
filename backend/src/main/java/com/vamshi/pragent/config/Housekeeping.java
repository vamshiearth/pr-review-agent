package com.vamshi.pragent.config;

import com.vamshi.pragent.domain.Installation;
import com.vamshi.pragent.repo.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;

/** Deletes what is not needed any more. Everything about an account goes 30 days after the app was uninstalled. */
@Component
public class Housekeeping {
  static final Duration KEEP = Duration.ofDays(30);
  private static final Logger log = LoggerFactory.getLogger(Housekeeping.class);
  private final InstallationRepository installations;
  private final RepositoryRecordRepository repositories;
  private final PullRequestRepository pullRequests;
  private final ReviewJobRepository jobs;
  private final FindingRepository findings;
  private final RepoChunkRepository chunks;
  private final WebhookDeliveryRepository deliveries;
  private final UserSessionRepository sessions;
  private final TransactionTemplate transaction;

  public Housekeeping(InstallationRepository installations, RepositoryRecordRepository repositories,
                      PullRequestRepository pullRequests, ReviewJobRepository jobs, FindingRepository findings,
                      RepoChunkRepository chunks, WebhookDeliveryRepository deliveries, UserSessionRepository sessions,
                      TransactionTemplate transaction) {
    this.installations = installations;
    this.repositories = repositories;
    this.pullRequests = pullRequests;
    this.jobs = jobs;
    this.findings = findings;
    this.chunks = chunks;
    this.deliveries = deliveries;
    this.sessions = sessions;
    this.transaction = transaction;
  }

  @Scheduled(initialDelayString = "PT10M", fixedDelayString = "PT12H")
  public void clean() {
    var before = Instant.now().minus(KEEP);
    deliveries.deleteOlderThan(before);
    sessions.deleteExpired(Instant.now());
    installations.findByRemovedAtBefore(before).forEach(this::forget);
  }

  private void forget(Installation installation) {
    transaction.executeWithoutResult(status -> {
      findings.deleteByInstallation(installation);
      jobs.deleteByInstallation(installation);
      pullRequests.deleteByInstallation(installation);
      repositories.findByInstallation(installation).forEach(chunks::deleteByRepository);
      repositories.deleteByInstallation(installation);
      installations.deleteById(installation.id);
    });
    log.info("installation_forgotten id={}", installation.id);
  }
}
