package org.checkerframework.framework.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.checkerframework.framework.testchecker.h1h2checker.H1H2Checker;
import org.junit.runners.Parameterized.Parameters;

/** JUnit tests for the H1H2 Checker when array subtyping is invariant. */
public class H1H2InvariantArraysTest extends CheckerFrameworkPerDirectoryTest {

  /**
   * Creates an H1H2InvariantArraysTest.
   *
   * @param testFiles the files containing test code, which will be type-checked
   */
  public H1H2InvariantArraysTest(List<File> testFiles) {
    super(testFiles, H1H2Checker.class, "h1h2checker", "-AinvariantArrays");
  }

  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"h1h2checker-invariantarrays"};
  }
}
