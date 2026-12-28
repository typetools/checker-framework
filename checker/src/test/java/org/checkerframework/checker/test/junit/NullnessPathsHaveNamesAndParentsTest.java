package org.checkerframework.checker.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.junit.runners.Parameterized.Parameters;

/**
 * JUnit tests for the Nullness Checker, with the stub file {@code
 * paths-have-names-and-parents.astub}.
 */
public class NullnessPathsHaveNamesAndParentsTest extends CheckerFrameworkPerDirectoryTest {

  /**
   * Create a NullnessPathsHaveNamesAndParentsTest.
   *
   * @param testFiles the files containing test code, which will be type-checked
   */
  public NullnessPathsHaveNamesAndParentsTest(List<File> testFiles) {
    super(
        testFiles,
        org.checkerframework.checker.nullness.NullnessChecker.class,
        "nullness",
        "-Astubs=paths-have-names-and-parents.astub");
  }

  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"nullness-paths-have-names-and-parents"};
  }
}
