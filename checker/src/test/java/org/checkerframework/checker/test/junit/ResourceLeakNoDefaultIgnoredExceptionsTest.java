package org.checkerframework.checker.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.checker.resourceleak.ResourceLeakChecker;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.junit.runners.Parameterized;

/**
 * Tests -AresourceLeakIgnoredExceptions with a value that does not contain {@code default}, but
 * that ignores exactly {@code RuntimeException} and {@code NullPointerException} and every {@code
 * Error}. Compare with {@link ResourceLeakExtraIgnoredExceptionsTest}, whose value contains {@code
 * default}.
 */
public class ResourceLeakNoDefaultIgnoredExceptionsTest extends CheckerFrameworkPerDirectoryTest {
  /**
   * Creates a ResourceLeakNoDefaultIgnoredExceptionsTest.
   *
   * @param testFiles the files containing test code, which will be type-checked
   */
  public ResourceLeakNoDefaultIgnoredExceptionsTest(List<File> testFiles) {
    super(
        testFiles,
        ResourceLeakChecker.class,
        "resourceleak-nodefaultignoredexceptions",
        "-AresourceLeakIgnoredExceptions=java.lang.Error, =java.lang.RuntimeException,"
            + " =java.lang.NullPointerException",
        "-AwarnUnneededSuppressions",
        "-encoding",
        "UTF-8");
  }

  @Parameterized.Parameters
  public static String[] getTestDirs() {
    return new String[] {"resourceleak-nodefaultignoredexceptions"};
  }
}
