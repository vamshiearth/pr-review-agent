package com.vamshi.pragent.review;

import com.vamshi.pragent.domain.Enums.Severity;
import org.springframework.stereotype.Component;

import java.util.Collection;

/** From 0 to 100. The sum is simple on purpose, so everyone can check it. */
@Component
public class RiskScorer {
  public int score(Collection<Severity> severities) {
    return Math.min(100, severities.stream().mapToInt(RiskScorer::points).sum());
  }

  public static int points(Severity severity) {
    return switch (severity) { case BLOCKER -> 25; case WARNING -> 10; case NIT -> 3; };
  }

  public static String label(int score) { return score >= 50 ? "high" : score >= 20 ? "medium" : "low"; }
}
