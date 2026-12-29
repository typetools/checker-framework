package org.checkerframework.framework.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.checkerframework.framework.testchecker.purityreporting.PurityReportingChecker;
import org.junit.runners.Parameterized.Parameters;

/**
 * Tests that a visitor that overrides only the two-argument {@code reportPurityErrors} receives the
 * purity errors of lambda bodies.
 */
public class PurityReportingTest extends CheckerFrameworkPerDirectoryTest {

  /**
   * @param testFiles the files containing test code, which will be type-checked
   */
  public PurityReportingTest(List<File> testFiles) {
    super(testFiles, PurityReportingChecker.class, "purity-reporting", "-AcheckPurityAnnotations");
  }

  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"purity-reporting"};
  }
}
