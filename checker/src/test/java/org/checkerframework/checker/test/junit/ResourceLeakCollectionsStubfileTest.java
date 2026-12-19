package org.checkerframework.checker.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.checker.resourceleak.ResourceLeakChecker;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.junit.runners.Parameterized.Parameters;

/**
 * Tests the Resource Leak Checker for collections with collection types that a stub file supplies.
 */
public class ResourceLeakCollectionsStubfileTest extends CheckerFrameworkPerDirectoryTest {

  /**
   * Creates a ResourceLeakCollectionsStubfileTest.
   *
   * @param testFiles the files containing test code, which will be type-checked
   */
  public ResourceLeakCollectionsStubfileTest(List<File> testFiles) {
    super(
        testFiles,
        ResourceLeakChecker.class,
        "resourceleak-collections-stubfile",
        "-Astubs=tests/resourceleak-collections-stubfile/elementobligation.astub",
        "-AwarnUnneededSuppressions",
        "-encoding",
        "UTF-8");
  }

  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"resourceleak-collections-stubfile"};
  }
}
