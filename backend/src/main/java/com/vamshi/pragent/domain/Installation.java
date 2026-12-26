package com.vamshi.pragent.domain;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "installations")
public class Installation {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
  @Column(nullable = false, unique = true) public Long githubInstallationId;
  /** The person or organization that owns the repositories. */
  @Column(nullable = false) public String accountLogin;
  public String accountType;
  /** The person who installed the app, who can see it even when an organization owns it. */
  public String installedBy;
  public boolean suspended = false;
  /** Uninstalled. Its data is deleted 30 days later. */
  public Instant removedAt;
  public Instant createdAt, updatedAt;

  @PrePersist void created() { createdAt = updatedAt = Instant.now(); }
  @PreUpdate void updated() { updatedAt = Instant.now(); }
}
