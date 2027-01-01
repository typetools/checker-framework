package org.checkerframework.checker.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.checker.resourceleak.ResourceLeakChecker;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.junit.runners.Parameterized.Parameters;

/** Tests the Resource Leak Checker with the {@code -AskipUses} command-line option. */
public class ResourceLeakSkipUsesTest extends CheckerFrameworkPerDirectoryTest {

  /**
   * Creates a ResourceLeakSkipUsesTest.
   *
   * @param testFiles the files containing test code, which will be type-checked
   */
  public ResourceLeakSkipUsesTest(List<File> testFiles) {
    super(testFiles, ResourceLeakChecker.class, "resourceleak-skipuses", "-AskipUses=SkipMe");
  }

  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"resourceleak-skipuses"};
  }
}
