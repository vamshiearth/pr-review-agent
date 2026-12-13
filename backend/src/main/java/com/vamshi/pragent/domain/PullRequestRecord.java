
package com.vamshi.pragent.domain;
import jakarta.persistence.*; import java.time.Instant;
@Entity @Table(name="pull_requests")
public class PullRequestRecord {
  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
  @ManyToOne(fetch=FetchType.LAZY) public RepositoryRecord repository;
  @Column(nullable=false) public int githubPrNumber; public String title, author, headSha, baseBranch, htmlUrl;
  public Instant createdAt, updatedAt;
  @PrePersist void pre(){ createdAt=updatedAt=Instant.now(); } @PreUpdate void upd(){ updatedAt=Instant.now(); }
}
