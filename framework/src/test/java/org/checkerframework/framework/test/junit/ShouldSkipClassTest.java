package org.checkerframework.framework.test.junit;

import java.io.File;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.checkerframework.framework.testchecker.nontopdefault.NTDSkipClassChecker;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Tests {@code BaseTypeVisitor.shouldSkipClass()}. A checker that skips a class does not type-check
 * the class, but it does store the types of the class's members in the class file. A per-directory
 * test cannot test the latter, because it compiles all its files together, so it reads no class
 * file that the checker wrote.
 */
public class ShouldSkipClassTest {

  /** The directory that holds the source and class files. */
  @Rule public TemporaryFolder tempFolder = new TemporaryFolder();

  /**
   * A class that {@link NTDSkipClassChecker} skips. The checker would issue an error in {@code
   * notChecked()} if it did not skip the class. The other return types are {@code @NTDMiddle} by
   * default.
   */
  private static final String LIBRARY =
      String.join(
          System.lineSeparator(),
          "import org.checkerframework.framework.testchecker.nontopdefault.qual.*;",
          "public class SkippedLibrary {",
          "  public @NTDBottom Object notChecked(@NTDTop Object o) { return o; }",
          "  public String outer() { return \"\"; }",
          "  public static class Nested {",
          "    public String nested() { return \"\"; }",
          "  }",
          "}");

  /**
   * A client of {@link #LIBRARY}. If the types in {@link #LIBRARY} were not in its class file, then
   * with conservative defaults for bytecode, each return type would be {@code @NTDTop}, and the
   * checker would issue an error for each assignment.
   */
  private static final String CLIENT =
      String.join(
          System.lineSeparator(),
          "import org.checkerframework.framework.testchecker.nontopdefault.qual.*;",
          "class Client {",
          "  void use(SkippedLibrary library, SkippedLibrary.Nested nested) {",
          "    @NTDMiddle String s1 = library.outer();",
          "    @NTDMiddle String s2 = nested.nested();",
          "  }",
          "}");

  /**
   * Tests that a checker issues no diagnostic in a class that it skips, and that it stores the
   * types of the members of the class, and of a class nested in it, in the class files.
   *
   * @throws IOException if a file cannot be read or written
   */
  @Test
  public void typesOfSkippedClassAreInClassFile() throws IOException {
    File classesDir = tempFolder.newFolder("classes");
    Assert.assertEquals(Collections.emptyList(), compile("SkippedLibrary", LIBRARY, classesDir));
    Assert.assertEquals(Collections.emptyList(), compile("Client", CLIENT, classesDir));
  }

  /**
   * Compiles a class with {@link NTDSkipClassChecker}, using conservative defaults for bytecode.
   *
   * @param className the simple name of the class, which is in the unnamed package
   * @param source the source code of the class
   * @param classesDir the directory for class files, which is also on the classpath
   * @return the messages of the errors that the compilation issues
   * @throws IOException if a file cannot be read or written
   */
  private List<String> compile(String className, String source, File classesDir)
      throws IOException {
    File sourceFile = tempFolder.newFile(className + ".java");
    Files.write(sourceFile.toPath(), source.getBytes(StandardCharsets.UTF_8));

    List<String> options =
        Arrays.asList(
            "-processor",
            NTDSkipClassChecker.class.getCanonicalName(),
            "-AuseConservativeDefaultsForUncheckedCode=bytecode",
            "-ApermitMissingJdk",
            "-classpath",
            classesDir + File.pathSeparator + System.getProperty("java.class.path"),
            "-d",
            classesDir.toString());

    StringWriter javacOutput = new StringWriter();
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    try (StandardJavaFileManager fileManager = compiler.getStandardFileManager(null, null, null)) {
      Iterable<? extends JavaFileObject> javaFiles =
          fileManager.getJavaFileObjects(new File[] {sourceFile});
      compiler
          .getTask(
              javacOutput, fileManager, diagnostics, options, Collections.emptyList(), javaFiles)
          .call();
    }

    List<String> result = new ArrayList<>();
    for (Diagnostic<? extends JavaFileObject> diagnostic : diagnostics.getDiagnostics()) {
      if (diagnostic.getKind() == Diagnostic.Kind.ERROR) {
        result.add(diagnostic.getMessage(Locale.ROOT));
      }
    }
    return result;
  }
}
