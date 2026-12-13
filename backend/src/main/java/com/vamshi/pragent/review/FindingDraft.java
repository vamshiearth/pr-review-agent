
package com.vamshi.pragent.review;
import com.vamshi.pragent.domain.Enums;
public record FindingDraft(String filePath, Integer line, Enums.Severity severity, Enums.Category category,
                           String message, String suggestedFix, String patternReference) {}
