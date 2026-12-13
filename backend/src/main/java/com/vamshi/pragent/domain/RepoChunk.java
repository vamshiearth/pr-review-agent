
package com.vamshi.pragent.domain;
import jakarta.persistence.*; import java.time.Instant;
@Entity @Table(name="repo_chunks")
public class RepoChunk {
  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
  @ManyToOne(fetch=FetchType.LAZY) public RepositoryRecord repository;
  @Column(nullable=false) public String filePath; @Column(nullable=false) public int chunkIndex;
  @Column(nullable=false, length=8000) public String content; @Column(nullable=false) public String contentHash;
  public Instant createdAt; @PrePersist void pre(){ createdAt=Instant.now(); }
}
