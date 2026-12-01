package org.checkerframework.framework.test.junit;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.checkerframework.common.util.count.JavaCodeStatistics;
import org.checkerframework.framework.test.CheckerFrameworkPerDirectoryTest;
import org.junit.Assert;
import org.junit.Test;
import org.junit.runners.Parameterized.Parameters;

/**
 * JUnit tests for {@link JavaCodeStatistics}, a checker that extends {@code SourceChecker}
 * directly, not via {@code BaseTypeChecker}.
 */
public class JavaCodeStatisticsTest extends CheckerFrameworkPerDirectoryTest {

  /** The statistics that JavaCodeStatistics prints for the test files. */
  private static final String EXPECTED_STATISTICS =
      String.join(
          System.lineSeparator(),
          "Found 8 generic type uses.",
          "Found 3 array accesses and creations.",
          "Found 1 typecasts.",
          "Found 2 warning suppression annotations for the Index Checker.",
          "");

  /**
   * Creates a new JavaCodeStatisticsTest.
   *
   * @param testFiles the files containing test code, which will be processed
   */
  public JavaCodeStatisticsTest(List<File> testFiles) {
    super(testFiles, JavaCodeStatistics.class, "javacodestatistics");
  }

  /**
   * Returns the directories that contain the test files.
   *
   * @return the directories that contain the test files
   */
  @Parameters
  public static String[] getTestDirs() {
    return new String[] {"javacodestatistics"};
  }

  /** Runs the tests, and checks the statistics that the checker prints to standard output. */
  @Override
  @Test
  public void run() {
    ByteArrayOutputStream capturedOutput = new ByteArrayOutputStream();
    PrintStream oldOut = System.out;
    System.setOut(new PrintStream(capturedOutput, true, StandardCharsets.UTF_8));
    try {
      super.run();
    } finally {
      System.out.flush();
      System.setOut(oldOut);
      // Make the output visible, as it would be without the capture.
      System.out.print(capturedOutput.toString(StandardCharsets.UTF_8));
    }
    String output = capturedOutput.toString(StandardCharsets.UTF_8);
    if (!output.contains(EXPECTED_STATISTICS)) {
      // The output can contain other lines, such as debugging output, so it need not equal the
      // expected statistics.  assertEquals shows the difference.
      Assert.assertEquals(EXPECTED_STATISTICS, output);
    }
  }
}
