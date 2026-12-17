package org.checkerframework.javacutil;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreePathScanner;
import java.io.IOException;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.lang.model.SourceVersion;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.Test;

/**
 * Tests for {@link TreeUtils#isVariableTreeDeclaredUsingVar} and {@link
 * TreeUtils#isVariableTypeInferred}.
 */
public class TreeUtilsDeclaredUsingVarTest {

  /** Creates a new TreeUtilsDeclaredUsingVarTest. */
  public TreeUtilsDeclaredUsingVarTest() {}

  /**
   * The source code that the tests compile. The name of each variable whose type is not written in
   * source code starts with "inferred", and the name of each other variable starts with "explicit".
   */
  private static final String SOURCE =
      String.join(
          "\n",
          "import java.util.List;",
          "import java.util.function.Function;",
          "record R(String s) {}",
          "record P(int i, Object o) {}",
          "class Test {",
          "  void m(Object explicitParam, List<String> explicitList) {",
          "    var inferredLocal = 1;",
          "    String explicitLocal = \"\";",
          "    for (var inferredFor : explicitList) {}",
          "    Function<String, Integer> explicitF1 = (var inferredLambdaParam) -> 1;",
          "    Function<String, Integer> explicitF2 = (String explicitLambdaParam) -> 1;",
          "    Function<String, Integer> explicitF3 = inferredImplicitLambdaParam -> 1;",
          "    if (explicitParam instanceof R(var inferredRecordComponent)) {}",
          "    if (explicitParam instanceof R(String explicitRecordComponent)) {}",
          "    if (explicitParam instanceof P(var inferredI, P(final var inferredNested, Object"
              + " explicitNested))) {}",
          "    if (explicitParam instanceof String explicitBinding) {}",
          "    switch (explicitParam) {",
          "      case R(var inferredCase) -> {}",
          "      default -> {}",
          "    }",
          "  }",
          "}");

  /**
   * Returns a map from the name of each variable that {@link #SOURCE} declares to the results of
   * {@link TreeUtils#isVariableTreeDeclaredUsingVar} and {@link TreeUtils#isVariableTypeInferred}
   * for the variable, after javac attributes {@link #SOURCE}.
   *
   * @return a map from each variable name to a two-element array: the result of {@link
   *     TreeUtils#isVariableTreeDeclaredUsingVar} and the result of {@link
   *     TreeUtils#isVariableTypeInferred}
   * @throws IOException if javac cannot read {@link #SOURCE}
   */
  private static Map<String, boolean[]> results() throws IOException {
    JavaFileObject file =
        new SimpleJavaFileObject(URI.create("string:///Test.java"), JavaFileObject.Kind.SOURCE) {
          @Override
          public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return SOURCE;
          }
        };
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    JavacTask task =
        (JavacTask) compiler.getTask(null, null, null, List.of("-proc:none"), null, List.of(file));
    Iterable<? extends CompilationUnitTree> units = task.parse();
    task.analyze();
    Map<String, boolean[]> result = new LinkedHashMap<>();
    for (CompilationUnitTree unit : units) {
      new TreePathScanner<Void, Void>() {
        @Override
        public Void visitVariable(VariableTree tree, Void p) {
          result.put(
              tree.getName().toString(),
              new boolean[] {
                TreeUtils.isVariableTreeDeclaredUsingVar(tree),
                TreeUtils.isVariableTypeInferred(getCurrentPath())
              });
          return super.visitVariable(tree, p);
        }
      }.scan(unit, null);
    }
    return result;
  }

  /**
   * Tests {@link TreeUtils#isVariableTreeDeclaredUsingVar} and {@link
   * TreeUtils#isVariableTypeInferred} on each variable in {@link #SOURCE}.
   *
   * @throws IOException if javac cannot read {@link #SOURCE}
   */
  @Test
  public void testVariables() throws IOException {
    // Record patterns require JDK 21.
    Assume.assumeTrue(SourceVersion.latest().compareTo(SourceVersion.valueOf("RELEASE_21")) >= 0);
    Map<String, boolean[]> results = results();
    for (String name :
        List.of(
            "explicitParam",
            "explicitList",
            "inferredLocal",
            "explicitLocal",
            "inferredFor",
            "inferredLambdaParam",
            "explicitLambdaParam",
            "inferredImplicitLambdaParam",
            "inferredRecordComponent",
            "explicitRecordComponent",
            "inferredI",
            "inferredNested",
            "explicitNested",
            "explicitBinding",
            "inferredCase")) {
      boolean[] result = results.get(name);
      Assert.assertNotNull(name, result);
      boolean inferred = name.startsWith("inferred");
      // For a formal parameter of an implicitly typed lambda, the result of
      // isVariableTreeDeclaredUsingVar depends on the JDK version.
      if (!name.equals("inferredImplicitLambdaParam")) {
        Assert.assertEquals("isVariableTreeDeclaredUsingVar: " + name, inferred, result[0]);
      }
      Assert.assertEquals("isVariableTypeInferred: " + name, inferred, result[1]);
    }
  }
}
