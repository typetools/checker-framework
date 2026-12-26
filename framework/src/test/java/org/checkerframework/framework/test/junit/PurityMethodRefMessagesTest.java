package org.checkerframework.framework.test.junit;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.checkerframework.framework.testchecker.util.FlowTestChecker;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Tests the text of the {@code purity.methodref} errors for a method reference whose target type
 * inherits several functional-method declarations that differ in purity.
 *
 * <p>The test in {@code framework/tests/flow/PurityMethodRef.java} cannot distinguish one such
 * error from two: the test harness compares expected and actual diagnostics as sets, without their
 * message text, and the errors have the same file, line, kind, and key.
 */
public class PurityMethodRefMessagesTest {

  /** The name of the file that holds {@link #SOURCE}. */
  private static final String FILE_NAME = "MethodRefMessages.java";

  /** A compilation unit that contains method references whose purity is checked. */
  private static final String SOURCE =
      String.join(
          System.lineSeparator(),
          "import org.checkerframework.dataflow.qual.Deterministic;",
          "import org.checkerframework.dataflow.qual.Pure;",
          "import org.checkerframework.dataflow.qual.SideEffectFree;",
          "import org.checkerframework.dataflow.qual.SideEffectsOnly;",
          "public class MethodRefMessages {",
          "  @FunctionalInterface",
          "  interface PureFunc {",
          "    @Pure",
          "    String doNothing();",
          "  }",
          "  @FunctionalInterface",
          "  interface SefFunc {",
          "    @SideEffectFree",
          "    String doNothing();",
          "  }",
          "  @FunctionalInterface",
          "  interface DetFunc {",
          "    @Deterministic",
          "    String doNothing();",
          "  }",
          "  @FunctionalInterface",
          "  interface OverlappingTarget extends SefFunc, PureFunc {}",
          "  @FunctionalInterface",
          "  interface DistinctTarget extends SefFunc, DetFunc {}",
          "  static String myMethod() {",
          "    return \"\";",
          "  }",
          "  void overlapping() {",
          "    OverlappingTarget f = MethodRefMessages::myMethod;",
          "  }",
          "  void distinct() {",
          "    DistinctTarget f = MethodRefMessages::myMethod;",
          "  }",
          "  static class Box {",
          "    int f;",
          "  }",
          "  interface FirstOfTwoMutator {",
          "    @SideEffectsOnly(\"#1\")",
          "    void apply(Box b1, Box b2);",
          "  }",
          "  interface SecondOfTwoMutator {",
          "    @SideEffectsOnly(\"#2\")",
          "    void apply(Box b1, Box b2);",
          "  }",
          "  interface EitherOfTwoMutator extends FirstOfTwoMutator, SecondOfTwoMutator {}",
          "  @SideEffectsOnly({\"#1\", \"#2\"})",
          "  static void mutatesBoth(Box b1, Box b2) {",
          "    b1.f = 1;",
          "    b2.f = 1;",
          "  }",
          "  void sideEffectsOnly() {",
          "    EitherOfTwoMutator m = MethodRefMessages::mutatesBoth;",
          "  }",
          "}");

  /** The line of {@link #SOURCE} that contains the method reference in {@code overlapping()}. */
  private static final long OVERLAPPING_LINE = 29;

  /** The line of {@link #SOURCE} that contains the method reference in {@code distinct()}. */
  private static final long DISTINCT_LINE = 32;

  /**
   * The line of {@link #SOURCE} that contains the method reference in {@code sideEffectsOnly()}.
   */
  private static final long SIDE_EFFECTS_ONLY_LINE = 52;

  /** Holds the source file and class files. JUnit deletes it after each test. */
  @Rule public TemporaryFolder temporaryFolder = new TemporaryFolder();

  /**
   * If the requirements of one declaration include those of another, a single error names the
   * declaration with the greater requirements. If neither declaration's requirements include the
   * other's, there is one error for each declaration.
   */
  @Test
  public void oneErrorPerDistinctRequirement() {
    List<String> messages = methodRefErrors();
    List<String> overlapping = messagesOnLine(messages, OVERLAPPING_LINE);
    Assert.assertEquals("errors for OverlappingTarget: " + overlapping, 1, overlapping.size());
    Assert.assertTrue(
        "error does not name PureFunc: " + overlapping, overlapping.get(0).contains("PureFunc"));

    List<String> distinct = messagesOnLine(messages, DISTINCT_LINE);
    Assert.assertEquals("errors for DistinctTarget: " + distinct, 2, distinct.size());
    Assert.assertTrue(
        "no error names SefFunc: " + distinct,
        distinct.stream().anyMatch(m -> m.contains("SefFunc") && !m.contains("DetFunc")));
    Assert.assertTrue(
        "no error names DetFunc: " + distinct,
        distinct.stream().anyMatch(m -> m.contains("DetFunc") && !m.contains("SefFunc")));
  }

  /**
   * If two declarations permit different {@code @SideEffectsOnly} expressions, and the referenced
   * method violates each, there is one error for each declaration.
   */
  @Test
  public void oneErrorPerDistinctSideEffectsOnlyRequirement() {
    List<String> messages = messagesOnLine(methodRefErrors(), SIDE_EFFECTS_ONLY_LINE);
    Assert.assertEquals("errors for EitherOfTwoMutator: " + messages, 2, messages.size());
    Assert.assertTrue(
        "no error names FirstOfTwoMutator: " + messages,
        messages.stream()
            .anyMatch(m -> m.contains("FirstOfTwoMutator") && !m.contains("SecondOfTwoMutator")));
    Assert.assertTrue(
        "no error names SecondOfTwoMutator: " + messages,
        messages.stream()
            .anyMatch(m -> m.contains("SecondOfTwoMutator") && !m.contains("FirstOfTwoMutator")));
  }

  /**
   * Returns the messages of the given {@code purity.methodref} errors that are on the given line.
   * Each message is prefixed by its line number and a colon, as {@link #methodRefErrors} returns
   * it.
   *
   * @param messages the messages, as {@link #methodRefErrors} returns them
   * @param line a line number
   * @return the messages that are on {@code line}
   */
  private static List<String> messagesOnLine(List<String> messages, long line) {
    List<String> result = new ArrayList<>();
    for (String message : messages) {
      if (message.startsWith(line + ":")) {
        result.add(message);
      }
    }
    return result;
  }

  /**
   * Type-checks {@link #SOURCE} and returns the {@code purity.methodref} errors, each as its line
   * number, a colon, and its message. Fails if any other error is issued.
   *
   * @return the {@code purity.methodref} errors
   */
  private List<String> methodRefErrors() {
    Path directory = temporaryFolder.getRoot().toPath();
    Path sourceFile = directory.resolve(FILE_NAME);
    try {
      Files.write(sourceFile, SOURCE.getBytes(StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    List<String> options =
        Arrays.asList(
            "-processor",
            FlowTestChecker.class.getName(),
            "-AcheckPurityAnnotations",
            "-ApermitMissingJdk",
            "-d",
            directory.toString(),
            "-classpath",
            System.getProperty("java.class.path"));
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    try (StandardJavaFileManager fileManager = compiler.getStandardFileManager(null, null, null)) {
      Iterable<? extends JavaFileObject> javaFiles =
          fileManager.getJavaFileObjects(sourceFile.toFile());
      compiler.getTask(null, fileManager, diagnostics, options, null, javaFiles).call();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    List<String> result = new ArrayList<>();
    for (Diagnostic<? extends JavaFileObject> diagnostic : diagnostics.getDiagnostics()) {
      if (diagnostic.getKind() != Diagnostic.Kind.ERROR) {
        continue;
      }
      String message = diagnostic.getMessage(Locale.ROOT);
      if (!message.contains("purity.methodref")) {
        Assert.fail("Unexpected error: " + diagnostic);
      }
      result.add(diagnostic.getLineNumber() + ":" + message);
    }
    return result;
  }
}
