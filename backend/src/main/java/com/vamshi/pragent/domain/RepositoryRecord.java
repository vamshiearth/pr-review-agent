package com.vamshi.pragent.domain;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "repositories")
public class RepositoryRecord {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
  @ManyToOne(fetch = FetchType.EAGER) public Installation installation;
  @Column(nullable = false, unique = true) public Long githubRepoId;
  @Column(nullable = false) public String fullName;
  public String defaultBranch = "main";
  public boolean active = true;
  /** Private repositories are never part of the public dashboard. */
  @Column(nullable = false) public boolean isPrivate;
  /** The house rules as the last review read them. Null when the file does not exist. */
  @Column(length = 10000) public String configText;
  /** When its code was last indexed, which only happens with learn_from_repo. */
  public Instant indexedAt;
  public Instant createdAt, updatedAt;

  @PrePersist void created() { createdAt = updatedAt = Instant.now(); }
  @PreUpdate void updated() { updatedAt = Instant.now(); }
}
