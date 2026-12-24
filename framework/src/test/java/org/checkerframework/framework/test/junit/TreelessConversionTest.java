package org.checkerframework.framework.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.checkerframework.framework.testchecker.treelessconversion.TreelessConversionChecker;
import org.junit.runners.Parameterized.Parameters;

/**
 * Tests the TreelessConversion Checker, which analyzes boxing and unboxing calls without a tree.
 */
public class TreelessConversionTest extends CheckerFrameworkPerDirectoryTest {

  /**
   * Creates a new TreelessConversionTest.
   *
   * @param testFiles the files containing test code, which will be type-checked
   */
  public TreelessConversionTest(List<File> testFiles) {
    super(testFiles, TreelessConversionChecker.class, "treeless-conversion");
  }

  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"treeless-conversion"};
  }
}
