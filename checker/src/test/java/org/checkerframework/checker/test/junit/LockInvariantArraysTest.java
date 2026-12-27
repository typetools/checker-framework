package org.checkerframework.checker.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.junit.runners.Parameterized.Parameters;

/** JUnit tests for the Lock Checker when array subtyping is invariant. */
public class LockInvariantArraysTest extends CheckerFrameworkPerDirectoryTest {

  /**
   * Creates a LockInvariantArraysTest.
   *
   * @param testFiles the files containing test code, which will be type-checked
   */
  public LockInvariantArraysTest(List<File> testFiles) {
    super(
        testFiles,
        org.checkerframework.checker.lock.LockChecker.class,
        "lock",
        "-AinvariantArrays");
  }

  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"lock-invariantarrays"};
  }
}
