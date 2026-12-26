package com.vamshi.pragent.domain;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "pull_requests")
public class PullRequestRecord {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
  @ManyToOne(fetch = FetchType.EAGER) public RepositoryRecord repository;
  @Column(nullable = false) public int githubPrNumber;
  public String title, author, headSha, baseBranch, htmlUrl;
  @Enumerated(EnumType.STRING) @Column(nullable = false)
  public Enums.PullRequestState state = Enums.PullRequestState.OPEN;
  public Instant createdAt, updatedAt;

  @PrePersist void created() { createdAt = updatedAt = Instant.now(); }
  @PreUpdate void updated() { updatedAt = Instant.now(); }
}
