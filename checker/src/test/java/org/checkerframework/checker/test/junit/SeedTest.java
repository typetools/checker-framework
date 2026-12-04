package org.checkerframework.checker.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.checker.seed.SeedChecker;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.junit.runners.Parameterized.Parameters;

/** JUnit tests for the Seed Checker. */
public class SeedTest extends CheckerFrameworkPerDirectoryTest {

  /**
   * Creates a SeedTest.
   *
   * @param testFiles the files containing test code, which will be type-checked
   */
  public SeedTest(List<File> testFiles) {
    super(testFiles, SeedChecker.class, "seed");
  }

  /**
   * Returns the directories that contain the test files.
   *
   * @return the directories that contain the test files
   */
  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"seed", "all-systems"};
  }
}
