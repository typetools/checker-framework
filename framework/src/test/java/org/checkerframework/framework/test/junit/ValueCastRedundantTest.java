package org.checkerframework.framework.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.junit.runners.Parameterized.Parameters;

/** Tests the constant value propagation type system with the {@code cast:redundant} lint option. */
public class ValueCastRedundantTest extends CheckerFrameworkPerDirectoryTest {

  /**
   * @param testFiles the files containing test code, which will be type-checked
   */
  public ValueCastRedundantTest(List<File> testFiles) {
    super(
        testFiles,
        org.checkerframework.common.value.ValueChecker.class,
        "value-cast-redundant",
        "-Alint=cast:redundant");
  }

  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"value-cast-redundant"};
  }
}
