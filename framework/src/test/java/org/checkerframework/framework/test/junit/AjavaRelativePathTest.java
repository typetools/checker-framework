package org.checkerframework.framework.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.checkerframework.framework.testchecker.util.EvenOddChecker;
import org.junit.runners.Parameterized.Parameters;

/**
 * JUnit tests for reading annotations from a specific ajava file that the {@code -Aajava}
 * command-line option names by a relative path with no leading separator. The path is relative to
 * the {@code framework} directory, where the tests run, and it is exactly the path that the checked
 * class's package and name determine, such as {@code tests/ajavarelativepath/Foo-...ajava} for
 * class {@code tests.ajavarelativepath.Foo}.
 */
public class AjavaRelativePathTest extends CheckerFrameworkPerDirectoryTest {

  /**
   * Creates an AjavaRelativePathTest.
   *
   * @param testFiles the files containing test code, which will be type-checked
   */
  public AjavaRelativePathTest(List<File> testFiles) {
    super(
        testFiles,
        EvenOddChecker.class,
        "ajavarelativepath",
        "-Anomsgtext",
        "-Aajava="
            + String.join(
                File.separator,
                "tests",
                "ajavarelativepath",
                "AjavaRelativePath-" + EvenOddChecker.class.getCanonicalName() + ".ajava"));
  }

  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"ajavarelativepath"};
  }
}
