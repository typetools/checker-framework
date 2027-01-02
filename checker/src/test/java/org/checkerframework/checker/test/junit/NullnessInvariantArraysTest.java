package org.checkerframework.checker.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.junit.runners.Parameterized.Parameters;

/** JUnit tests for the Nullness checker when array subtyping is invariant. */
public class NullnessInvariantArraysTest extends CheckerFrameworkPerDirectoryTest {

  /**
   * Creates a NullnessInvariantArraysTest.
   *
   * @param testFiles the files containing test code, which will be type-checked
   */
  public NullnessInvariantArraysTest(List<File> testFiles) {
    super(
        testFiles,
        org.checkerframework.checker.nullness.NullnessChecker.class,
        "nullness",
        "-AinvariantArrays",
        // The expected errors are about nullness qualifiers.  The Path Shape Checker rejects some
        // assignments that are safe for nullness, such as from `N[]` to `Object[]`, because `N`
        // might be `@HasName Path`.
        "-AnoPathShape");
  }

  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"nullness-invariantarrays"};
  }
}
