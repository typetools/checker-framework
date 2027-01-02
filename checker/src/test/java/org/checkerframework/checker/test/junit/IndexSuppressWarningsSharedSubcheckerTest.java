package org.checkerframework.checker.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.checker.index.IndexChecker;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.junit.runners.Parameterized.Parameters;

/**
 * Tests that {@code -ALessThanChecker_suppressWarnings} applies to the Constant Value Checker,
 * which is a subchecker of the Less Than Checker. Several subcheckers of the Index Checker share
 * one Constant Value Checker, whose parent checker is not the Less Than Checker.
 */
public class IndexSuppressWarningsSharedSubcheckerTest extends CheckerFrameworkPerDirectoryTest {

  /**
   * Creates an IndexSuppressWarningsSharedSubcheckerTest.
   *
   * @param testFiles the files containing test code, which will be type-checked
   */
  public IndexSuppressWarningsSharedSubcheckerTest(List<File> testFiles) {
    super(
        testFiles,
        IndexChecker.class,
        "index-suppresswarnings",
        "-ALessThanChecker_suppressWarnings=from.greater.than.to",
        "-AIndexChecker_suppressWarnings=array.access.unsafe.high");
  }

  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"index-suppresswarnings"};
  }
}
