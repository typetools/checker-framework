package org.checkerframework.checker.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.checker.index.IndexChecker;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.junit.runners.Parameterized.Parameters;

/**
 * Tests that {@code -AIndexChecker_suppressWarnings} is respected even if {@code
 * -AsuppressWarnings} appears after it on the command line.
 */
public class IndexSuppressWarningsOptionOrderTest extends CheckerFrameworkPerDirectoryTest {

  /**
   * Creates an IndexSuppressWarningsOptionOrderTest.
   *
   * @param testFiles the files containing test code, which will be type-checked
   */
  public IndexSuppressWarningsOptionOrderTest(List<File> testFiles) {
    super(
        testFiles,
        IndexChecker.class,
        "index-suppresswarnings",
        "-AIndexChecker_suppressWarnings=from.greater.than.to",
        "-AsuppressWarnings=array.access.unsafe.high");
  }

  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"index-suppresswarnings"};
  }
}
