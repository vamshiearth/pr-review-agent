package com.vamshi.pragent.domain;

import com.vamshi.pragent.domain.Enums.Category;
import com.vamshi.pragent.domain.Enums.ScoringMode;
import com.vamshi.pragent.domain.Enums.Severity;

import java.util.List;
import java.util.Map;

/**
 * How a review went. Immutable, and stored as JSON. It holds no source code, prompt, key, header
 * or exception message.
 *
 * @param requests AI requests including retries. Null in reviews from before files were grouped.
 * @param fixed    what the review before this one found and the author has since changed
 */
public record ReviewTrace(boolean llmConfigured, Integer eligibleFiles, List<FileResult> files,
                          Map<String, Long> timingsMs, Integer requests, List<Fixed> fixed) {
  public ReviewTrace {
    files = List.copyOf(files);
    timingsMs = Map.copyOf(timingsMs);
    fixed = fixed == null ? List.of() : List.copyOf(fixed);
  }

  public ReviewTrace(boolean llmConfigured, Integer eligibleFiles, List<FileResult> files, Map<String, Long> timingsMs) {
    this(llmConfigured, eligibleFiles, files, timingsMs, null, List.of());
  }

  /**
   * @param group  files with the same number were read in one AI request
   * @param reader the AI that was asked, such as Claude. Null in older reviews, or when none was.
   */
  public record FileResult(String path, ScoringMode engine, int attempts, long elapsedMs,
                           long providerMs, Integer httpStatus, String failure, Integer group, String reader) {
    public FileResult(String path, ScoringMode engine, int attempts, long elapsedMs, long providerMs,
                      Integer httpStatus, String failure, Integer group) {
      this(path, engine, attempts, elapsedMs, providerMs, httpStatus, failure, group, null);
    }

    public FileResult(String path, ScoringMode engine, int attempts, long elapsedMs, long providerMs,
                      Integer httpStatus, String failure) {
      this(path, engine, attempts, elapsedMs, providerMs, httpStatus, failure, null);
    }
  }

  public record Fixed(String filePath, Integer line, Severity severity, Category category, String message) {}

  public record Coverage(int reviewedFiles, int llmFiles, int rulesFiles, int fallbackFiles,
                         Integer percent, int attempts, int retries) {
    public ScoringMode mode() {
      if (llmFiles == 0) return ScoringMode.RULES;
      return rulesFiles == 0 ? ScoringMode.LLM : ScoringMode.MIXED;
    }
  }

  public Coverage coverage() {
    int llm = 0, attempts = 0, asked = 0;
    for (FileResult file : files) {
      if (file.engine() == ScoringMode.LLM) llm++;
      attempts += file.attempts();
      if (file.attempts() > 0) asked++;
    }
    if (requests != null) {
      attempts = requests;
      asked = (int) files.stream().filter(file -> file.attempts() > 0).map(FileResult::group).distinct().count();
    }
    int total = files.size();
    return new Coverage(total, llm, total - llm, llmConfigured ? total - llm : 0,
        total == 0 ? null : (int) Math.round(100.0 * llm / total), attempts, Math.max(0, attempts - asked));
  }
}
