
package com.vamshi.pragent.domain;
public final class Enums { private Enums(){}
  public enum Severity { BLOCKER, WARNING, NIT }
  public enum JobStatus { QUEUED, RUNNING, DONE, FAILED }
  public enum ScoringMode { LLM, MIXED, RULES }
  public enum Category { CORRECTNESS, NULL_SAFETY, N_PLUS_ONE, TRANSACTION, SECURITY, MISSING_TEST, STYLE, PERFORMANCE }
}
