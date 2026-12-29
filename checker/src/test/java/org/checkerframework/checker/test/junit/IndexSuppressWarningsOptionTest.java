package org.checkerframework.checker.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.checker.index.IndexChecker;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.junit.runners.Parameterized.Parameters;

/**
 * Tests that {@code -AIndexChecker_suppressWarnings} applies to the Index Checker and each of its
 * subcheckers, and that {@code -ASameLenChecker_suppressWarnings} does not apply to other checkers.
 */
public class IndexSuppressWarningsOptionTest extends CheckerFrameworkPerDirectoryTest {

  /**
   * Creates an IndexSuppressWarningsOptionTest.
   *
   * @param testFiles the files containing test code, which will be type-checked
   */
  public IndexSuppressWarningsOptionTest(List<File> testFiles) {
    super(
        testFiles,
        IndexChecker.class,
        "index-suppresswarnings",
        "-AIndexChecker_suppressWarnings=from.greater.than.to,array.access.unsafe.high",
        // The Lower Bound Checker, not the SameLen Checker, issues this error.
        "-ASameLenChecker_suppressWarnings=array.access.unsafe.low");
  }

  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"index-suppresswarnings"};
  }
}
