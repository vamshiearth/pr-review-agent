package com.vamshi.pragent.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Entity
@Table(name = "review_jobs")
public class ReviewJob {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
  @ManyToOne(fetch = FetchType.EAGER) public PullRequestRecord pullRequest;
  public String headSha;
  @Enumerated(EnumType.STRING) @Column(nullable = false) public Enums.JobStatus status = Enums.JobStatus.QUEUED;
  @Enumerated(EnumType.STRING) @Column(nullable = false) public Enums.ScoringMode scoringMode = Enums.ScoringMode.RULES;
  @JdbcTypeCode(SqlTypes.JSON) public ReviewTrace trace;
  /** Copies of two numbers in the trace, so a list does not have to load every trace. */
  public Integer files, aiFiles;
  @Column(nullable = false) public int attempts;
  public Integer riskScore;
  public String errorMessage;
  public Long githubReviewId;
  public Instant startedAt, finishedAt, createdAt, updatedAt;

  @PrePersist void created() { createdAt = updatedAt = Instant.now(); }
  @PreUpdate void updated() { updatedAt = Instant.now(); }
}
