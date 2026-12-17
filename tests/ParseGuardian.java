// Syntax-only check: parses every argument as Java 21 with annotation processing off, so it
// catches grammar errors without needing the full NeoForge / Minecraft classpath.
import com.sun.source.util.JavacTask;
import java.io.*;
import java.util.*;
import javax.tools.*;

class ParseGuardian {
  public static void main(String[] args) throws Exception {
    var compiler = ToolProvider.getSystemJavaCompiler();
    var diag = new DiagnosticCollector<JavaFileObject>();
    try (var fm = compiler.getStandardFileManager(diag, null, null)) {
      var task =
          (JavacTask)
              compiler.getTask(
                  null,
                  fm,
                  diag,
                  List.of("--release", "21", "-proc:none"),
                  null,
                  fm.getJavaFileObjectsFromStrings(List.of(args)));
      int n = 0;
      for (var unit : task.parse()) n++;
      for (var d : diag.getDiagnostics()) System.out.println(d);
      if (diag.getDiagnostics().stream().anyMatch(d -> d.getKind() == Diagnostic.Kind.ERROR))
        System.exit(1);
      System.out.println(
          "Parsed " + n + " source files with Java 21; syntax only, no type resolution.");
    }
  }
}
