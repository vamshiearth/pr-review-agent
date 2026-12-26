package com.vamshi.pragent.domain;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "findings")
public class Finding {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
  @ManyToOne(fetch = FetchType.LAZY) public ReviewJob reviewJob;
  @Column(nullable = false) public String filePath;
  public Integer line;
  @Enumerated(EnumType.STRING) @Column(nullable = false) public Enums.Severity severity;
  @Enumerated(EnumType.STRING) @Column(nullable = false) public Enums.Category category;
  @Column(nullable = false, length = 4000) public String message;
  @Column(length = 4000) public String suggestedFix;
  @Column(length = 2000) public String patternReference;
  /** Who found it. Null in reviews from before this was kept. */
  @Enumerated(EnumType.STRING) public Enums.ScoringMode engine;
  /** The same for the same problem in the next review, also when the line has moved. */
  public String fingerprint;
  /** The review before this one had already found it. */
  @Column(nullable = false) public boolean carried;
  public Instant createdAt;

  @PrePersist void created() { createdAt = Instant.now(); }
}
