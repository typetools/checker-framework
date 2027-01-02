package org.checkerframework.checker.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.checker.testchecker.IndexSuppressWarningsChecker;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.junit.runners.Parameterized.Parameters;

/**
 * Tests that a checker and each of its subcheckers respect both a value for the {@code
 * suppressWarnings} option that the checker supplies by overriding {@code getOptions()} and the
 * value of {@code -AsuppressWarnings} on the command line.
 */
public class IndexSuppressWarningsDefaultTest extends CheckerFrameworkPerDirectoryTest {

  /**
   * Creates an IndexSuppressWarningsDefaultTest.
   *
   * @param testFiles the files containing test code, which will be type-checked
   */
  public IndexSuppressWarningsDefaultTest(List<File> testFiles) {
    super(
        testFiles,
        IndexSuppressWarningsChecker.class,
        "index-suppresswarnings",
        "-AsuppressWarnings=array.access.unsafe.high");
  }

  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"index-suppresswarnings"};
  }
}
