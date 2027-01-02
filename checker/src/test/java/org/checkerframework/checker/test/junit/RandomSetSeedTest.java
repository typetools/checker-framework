package org.checkerframework.checker.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.checker.randomsetseed.RandomSetSeedChecker;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.junit.runners.Parameterized.Parameters;

/** JUnit tests for the RandomSetSeed Checker. */
public class RandomSetSeedTest extends CheckerFrameworkPerDirectoryTest {

  /**
   * Creates a RandomSetSeedTest.
   *
   * @param testFiles the files containing test code, which will be type-checked
   */
  public RandomSetSeedTest(List<File> testFiles) {
    super(testFiles, RandomSetSeedChecker.class, "randomsetseed", "-Anomsgtext");
  }

  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"randomsetseed", "all-systems"};
  }
}
