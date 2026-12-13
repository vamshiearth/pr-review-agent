package com.vamshi.pragent.domain;
import jakarta.persistence.*; import java.time.Instant;
@Entity @Table(name="app_users")
public class AppUser {
  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
  @Column(nullable=false, unique=true) public Long githubId;
  @Column(nullable=false) public String login; public String name;
  @Column(length=1024) public String avatarUrl;
  @Column(unique=true) public String sessionToken;
  @Column(nullable=false) public Instant createdAt=Instant.now(); public Instant lastLoginAt;
}
