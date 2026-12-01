package org.checkerframework.checker.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.junit.runners.Parameterized.Parameters;

/**
 * JUnit tests for the Nullness Checker with the {@code -AinvocationPreservesArgumentNullness}
 * command-line option.
 */
public class NullnessInvocationPreservesArgumentNullnessTest
    extends CheckerFrameworkPerDirectoryTest {

  /**
   * Creates a NullnessInvocationPreservesArgumentNullnessTest.
   *
   * @param testFiles the files containing test code, which will be type-checked
   */
  public NullnessInvocationPreservesArgumentNullnessTest(List<File> testFiles) {
    super(
        testFiles,
        org.checkerframework.checker.nullness.NullnessChecker.class,
        "nullness",
        "-AinvocationPreservesArgumentNullness");
  }

  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"nullness-invocationpreservesargumentnullness"};
  }
}
