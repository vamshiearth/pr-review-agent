package com.vamshi.pragent.llm;

import com.vamshi.pragent.diff.DiffParser.FileDiff;
import com.vamshi.pragent.review.FindingDraft;

import java.util.List;

/** The only door to an AI provider. A different kind of provider is one more implementation. */
public interface LlmAdapter {
  /** Files that are read together, and what the reader should know about the repository. */
  record Request(String repo, List<FileDiff> files, List<String> guidelines, String context) {}

  boolean isConfigured();

  String model();

  /** What people call it: Claude, Gemini, or just AI. */
  default String name() { return "AI"; }

  /** The findings per file, in the order of the request. An empty list means the file is fine. */
  List<List<FindingDraft>> review(Request request) throws Exception;
}
