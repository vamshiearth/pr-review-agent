
package com.vamshi.pragent.review;
import com.vamshi.pragent.domain.Enums; import org.springframework.stereotype.Component; import java.util.List;
/** 0-100 risk: blockers weigh most; a clean PR is 0-10. Transparent formula, shown in the summary. */
@Component public class RiskScorer {
  public int score(List<FindingDraft> findings){
    int s=0; for(var f: findings) s += switch(f.severity()){ case BLOCKER->25; case WARNING->10; case NIT->3; };
    return Math.min(100,s); }
  public String label(int score){ return score>=50? "HIGH" : score>=20? "MEDIUM" : "LOW"; }
}
