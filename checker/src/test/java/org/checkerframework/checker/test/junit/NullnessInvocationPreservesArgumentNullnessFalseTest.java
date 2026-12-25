package org.checkerframework.checker.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.junit.runners.Parameterized.Parameters;

/**
 * JUnit tests for the Nullness Checker with the {@code -AinvocationPreservesArgumentNullness=false}
 * command-line option, which is the same as omitting the option.
 */
public class NullnessInvocationPreservesArgumentNullnessFalseTest
    extends CheckerFrameworkPerDirectoryTest {

  /**
   * Creates a NullnessInvocationPreservesArgumentNullnessFalseTest.
   *
   * @param testFiles the files containing test code, which will be type-checked
   */
  public NullnessInvocationPreservesArgumentNullnessFalseTest(List<File> testFiles) {
    super(
        testFiles,
        org.checkerframework.checker.nullness.NullnessChecker.class,
        "nullness",
        "-AinvocationPreservesArgumentNullness=false");
  }

  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"nullness-invocationpreservesargumentnullness-false"};
  }
}
