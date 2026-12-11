package org.checkerframework.checker.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.checker.pathtofile.PathToFileChecker;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.junit.runners.Parameterized.Parameters;

public class PathToFileTest extends CheckerFrameworkPerDirectoryTest {

  /**
   * Creates a PathToFileTest.
   *
   * @param testFiles the files containing test code, which will be type-checked
   */
  public PathToFileTest(List<File> testFiles) {
    super(testFiles, PathToFileChecker.class, "pathtofile", "-Anomsgtext");
  }

  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"pathtofile", "all-systems"};
  }
}
