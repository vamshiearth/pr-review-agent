
package com.vamshi.pragent.diff;
import org.springframework.stereotype.Component; import java.util.*; import java.util.regex.*;
/** Splits a unified diff into per-file hunks and maps added lines to their
 *  new-file line numbers — required to anchor inline review comments. */
@Component public class DiffParser {
  public record DiffLine(int newLine, String content) {}
  public record FileDiff(String path, List<DiffLine> addedLines, String patch) {}
  private static final Pattern HUNK=Pattern.compile("@@ -\\d+(?:,\\d+)? \\+(\\d+)(?:,\\d+)? @@");
  public List<FileDiff> parse(String diff){
    List<FileDiff> out=new ArrayList<>(); if(diff==null||diff.isBlank()) return out;
    String path=null; List<DiffLine> added=new ArrayList<>(); StringBuilder patch=new StringBuilder(); int newLine=-1;
    for(String line: diff.split("\n")){
      // A new file section starts at "diff --git": flush the previous file so a
      // section with no "+++ b/" line (deleted file, binary file, mode-only
      // change) cannot bleed its lines into the previous file's patch.
      if(line.startsWith("diff --git ")){ if(path!=null){ out.add(new FileDiff(path,List.copyOf(added),patch.toString())); path=null; added=new ArrayList<>(); patch=new StringBuilder(); newLine=-1; } continue; }
      if(line.startsWith("+++ b/")){ if(path!=null) out.add(new FileDiff(path,List.copyOf(added),patch.toString()));
        path=line.substring(6).trim(); added=new ArrayList<>(); patch=new StringBuilder(); newLine=-1; continue; }
      if(line.startsWith("+++ ")) continue;
      if(path==null) continue;
      patch.append(line).append('\n');
      var m=HUNK.matcher(line); if(m.find()){ newLine=Integer.parseInt(m.group(1)); continue; }
      if(newLine<0) continue;
      if(line.startsWith("+")){ added.add(new DiffLine(newLine, line.substring(1))); newLine++; }
      else if(line.startsWith("-")){ /* removed: does not advance new-file numbering */ }
      else if(!line.startsWith("\\")){ newLine++; } }
    if(path!=null) out.add(new FileDiff(path,List.copyOf(added),patch.toString()));
    return out; }
  /** Skip lock/generated/binary/vendor files — reviewing them wastes tokens. */
  public boolean isReviewable(String path){
    String p=path.toLowerCase();
    if(p.endsWith(".lock")||p.contains("package-lock")||p.contains("yarn.lock")||p.endsWith(".min.js")||p.endsWith(".map")) return false;
    if(p.contains("/generated/")||p.contains("node_modules/")||p.endsWith(".png")||p.endsWith(".jpg")||p.endsWith(".jar")||p.endsWith(".class")) return false;
    return true; }
  public String truncate(String s,int max){ return s.length()<=max? s : s.substring(0,max)+"\n... [truncated]"; }
}
