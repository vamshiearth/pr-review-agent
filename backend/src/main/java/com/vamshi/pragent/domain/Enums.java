package com.vamshi.pragent.domain;

public final class Enums {
  private Enums() {}

  /** Worst first: the order is used for sorting and for the minimum severity. */
  public enum Severity { BLOCKER, WARNING, NIT }

  /** REPLACED: a newer push, or the end of the pull request, made this review pointless. */
  public enum JobStatus { QUEUED, RUNNING, DONE, FAILED, REPLACED }

  /** Who read the files: the AI, the fixed checks, or both. */
  public enum ScoringMode { LLM, MIXED, RULES }

  public enum Category { CORRECTNESS, NULL_SAFETY, N_PLUS_ONE, TRANSACTION, SECURITY, MISSING_TEST, STYLE, PERFORMANCE }

  public enum PullRequestState { OPEN, MERGED, CLOSED }
}
