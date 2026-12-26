package com.vamshi.pragent.repo;

import com.vamshi.pragent.domain.Enums.*;

import java.time.Instant;

/** One review in a list: everything except its findings and its trace. */
public record ReviewRow(Long id, String repo, Boolean isPrivate, Integer number, String title, String author, String url,
                        PullRequestState state, JobStatus status, ScoringMode engine, Integer risk, String error,
                        String headSha, Integer files, Integer aiFiles, Instant createdAt, Instant startedAt,
                        Instant finishedAt) {}
