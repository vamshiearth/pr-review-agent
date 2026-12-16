package com.vamshi.pragent.domain;

import java.util.List;
import java.util.Map;
import static com.vamshi.pragent.domain.Enums.ScoringMode;

/** Immutable snapshot. No provider body, prompt, key, exception message or header is retained. */
public record ReviewTrace(boolean llmConfigured, Integer eligibleFiles, List<FileResult> files,
                          Map<String,Long> timingsMs) {
  public ReviewTrace {
    files = List.copyOf(files);
    timingsMs = Map.copyOf(timingsMs);
  }

  public record FileResult(String path, ScoringMode engine, int attempts, long elapsedMs,
                           long providerMs, Integer httpStatus, String failure) {}

  public record Coverage(int reviewedFiles, int llmFiles, int rulesFiles, int fallbackFiles,
                         Integer percent, int attempts, int retries) {
    public ScoringMode mode() {
      if (llmFiles == 0) return ScoringMode.RULES;
      return rulesFiles == 0 ? ScoringMode.LLM : ScoringMode.MIXED;
    }
  }

  public Coverage coverage() {
    int llm = 0, attempts = 0, retries = 0;
    for (FileResult file : files) {
      if (file.engine() == ScoringMode.LLM) llm++;
      attempts += file.attempts();
      retries += Math.max(0, file.attempts() - 1);
    }
    int total = files.size();
    return new Coverage(total, llm, total - llm, llmConfigured ? total - llm : 0,
        total == 0 ? null : (int) Math.round(100.0 * llm / total), attempts, retries);
  }
}
