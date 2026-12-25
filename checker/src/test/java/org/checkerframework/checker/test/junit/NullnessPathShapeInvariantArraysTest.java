package org.checkerframework.checker.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.junit.runners.Parameterized.Parameters;

/**
 * JUnit tests for the Path Shape Checker, run as a subchecker of the Nullness Checker, when array
 * subtyping is invariant.
 */
public class NullnessPathShapeInvariantArraysTest extends CheckerFrameworkPerDirectoryTest {

  /**
   * Creates a NullnessPathShapeInvariantArraysTest.
   *
   * @param testFiles the files containing test code, which will be type-checked
   */
  public NullnessPathShapeInvariantArraysTest(List<File> testFiles) {
    super(
        testFiles,
        org.checkerframework.checker.nullness.NullnessChecker.class,
        "nullness",
        "-AinvariantArrays");
  }

  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"nullness-pathshape-invariantarrays"};
  }
}
