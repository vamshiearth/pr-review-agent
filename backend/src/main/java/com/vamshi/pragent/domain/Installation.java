
package com.vamshi.pragent.domain;
import jakarta.persistence.*; import java.time.Instant;
@Entity @Table(name="installations")
public class Installation {
  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
  @Column(nullable=false, unique=true) public Long githubInstallationId;
  @Column(nullable=false) public String accountLogin; public String accountType;
  public boolean suspended=false; public Instant createdAt, updatedAt;
  @PrePersist void pre(){ createdAt=updatedAt=Instant.now(); } @PreUpdate void upd(){ updatedAt=Instant.now(); }
}
