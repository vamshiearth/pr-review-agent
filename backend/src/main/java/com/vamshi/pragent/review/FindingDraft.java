package com.vamshi.pragent.review;

import com.vamshi.pragent.domain.Enums;

/** Something worth telling the author. Without a line it is about the file, or the whole change. */
public record FindingDraft(String filePath, Integer line, Enums.Severity severity, Enums.Category category,
                           String message, String suggestedFix) {
  public FindingDraft withSeverity(Enums.Severity changed) {
    return new FindingDraft(filePath, line, changed, category, message, suggestedFix);
  }
}
