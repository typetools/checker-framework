package org.checkerframework.framework.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.checkerframework.framework.testchecker.dependentshouldbeannotated.DependentShouldBeAnnotatedChecker;
import org.junit.runners.Parameterized.Parameters;

/**
 * Tests a checker whose applier overrides {@code
 * QualifierDefaults.DefaultApplierElement.shouldBeAnnotated} so that its result depends on the
 * defaults that have already been applied. Every default must be applied, including the ones that
 * {@code QualifierDefaults.minimizeDefaults} would remove.
 */
public class DependentShouldBeAnnotatedTest extends CheckerFrameworkPerDirectoryTest {

  /**
   * @param testFiles the files containing test code, which will be type-checked
   */
  public DependentShouldBeAnnotatedTest(List<File> testFiles) {
    super(testFiles, DependentShouldBeAnnotatedChecker.class, "dependentshouldbeannotated");
  }

  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"dependentshouldbeannotated"};
  }
}
