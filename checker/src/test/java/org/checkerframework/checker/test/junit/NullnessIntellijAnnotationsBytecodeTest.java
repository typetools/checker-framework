package org.checkerframework.checker.test.junit;

import java.io.File;
import java.util.List;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.junit.runners.Parameterized.Parameters;

/**
 * JUnit test for the Nullness Checker with an IntelliJ IDEA annotations file that annotates
 * unchecked bytecode, when the checker uses conservative defaults for unchecked bytecode.
 */
public class NullnessIntellijAnnotationsBytecodeTest extends CheckerFrameworkPerDirectoryTest {

  /**
   * Create a NullnessIntellijAnnotationsBytecodeTest.
   *
   * @param testFiles the files containing test code, which will be type-checked
   */
  public NullnessIntellijAnnotationsBytecodeTest(List<File> testFiles) {
    super(
        testFiles,
        org.checkerframework.checker.nullness.NullnessChecker.class,
        "nullness",
        "-AintellijAnnotations=tests/nullness-intellijannotations-bytecode",
        "-AuseConservativeDefaultsForUncheckedCode=bytecode",
        // Disable the KeyFor Checker, so that an "argument" error comes only from the Nullness
        // Checker.
        "-AassumeKeyFor");
  }

  /**
   * Returns the test directories for this test suite.
   *
   * @return array of test directory names
   */
  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"nullness-intellijannotations-bytecode"};
  }
}
