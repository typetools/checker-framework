package org.checkerframework.framework.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.common.value.ValueChecker;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.junit.runners.Parameterized.Parameters;

/** JUnit test for the Constant Value Checker with IntelliJ IDEA annotations files. */
public class ValueIntellijAnnotationsTest extends CheckerFrameworkPerDirectoryTest {

  /**
   * Create a ValueIntellijAnnotationsTest.
   *
   * @param testFiles the files containing test code, which will be type-checked
   */
  public ValueIntellijAnnotationsTest(List<File> testFiles) {
    super(
        testFiles,
        ValueChecker.class,
        "value",
        "-AintellijAnnotations=tests/value-intellijannotations");
  }

  /**
   * Returns the test directories for this test suite.
   *
   * @return array of test directory names
   */
  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"value-intellijannotations"};
  }
}
