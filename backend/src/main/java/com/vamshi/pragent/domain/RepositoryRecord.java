package com.vamshi.pragent.domain;
import jakarta.persistence.*; import java.time.Instant;
@Entity @Table(name="repositories")
public class RepositoryRecord{
@Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
@ManyToOne(fetch=FetchType.EAGER) public Installation installation;
@Column(nullable=false, unique=true) public Long githubRepoId;
@Column(nullable=false) public String fullName; public String defaultBranch="main";
public boolean active=true; public Instant createdAt, updatedAt;
@PrePersist void pre(){createdAt=updatedAt=Instant.now();} @PreUpdate void upd(){updatedAt=Instant.now();}
}
