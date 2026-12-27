package org.checkerframework.checker.test.junit;

import org.checkerframework.checker.index.upperbound.OffsetEquation;
import org.junit.Assert;
import org.junit.Test;

/** Unit tests for {@link OffsetEquation}. */
public class OffsetEquationTest {

  /** Creates an OffsetEquationTest. */
  public OffsetEquationTest() {}

  /**
   * Asserts that parsing {@code expression} yields an equation without an error, whose string
   * representation is {@code expected}.
   *
   * @param expected the expected string representation of the equation
   * @param expression a Java expression to parse as an offset equation
   */
  private static void assertParsed(String expected, String expression) {
    OffsetEquation eq = OffsetEquation.createOffsetFromJavaExpression(expression);
    Assert.assertFalse(expression, eq.hasError());
    Assert.assertEquals(expected, eq.toString());
  }

  /** Tests that an operator that is not nested separates two terms. */
  @Test
  public void topLevelOperators() {
    assertParsed("0", "");
    assertParsed("-1", "-1");
    assertParsed("-x", "-x");
    assertParsed("end - start - 1", "end - start - 1");
    assertParsed("a + b - c + 1", "-c+b+2+a-1");
    assertParsed("0", "x - x");
  }

  /** Tests that an operator within parentheses, brackets, or braces does not separate terms. */
  @Test
  public void nestedOperators() {
    assertParsed("s.length() - (b + 1)", "s.length() - (b + 1)");
    assertParsed("z * (b + y)", "z * (b + y)");
    assertParsed("a[i - 1] + f(x - 1, (y + 2)) + 3", "f(x - 1, (y + 2)) + 3 + a[i - 1]");
    assertParsed("new int[] {x + 1}.length - 1", "new int[] {x + 1}.length - 1");
  }

  /** Tests that a character within a string or character literal does not separate terms. */
  @Test
  public void literals() {
    assertParsed("len(\"a-b\") - 1", "len(\"a-b\") - 1");
    assertParsed("\"a-b\".length() - 1", "\"a-b\".length() - 1");
    assertParsed("len(\")\") - 1", "len(\")\") - 1");
    assertParsed("len(\"\\\"(-\") - x", "len(\"\\\"(-\") - x");
    assertParsed("code('-') - x", "code('-') - x");
    assertParsed("code('\\'') - x", "code('\\'') - x");
  }

  /** Tests that a term can end with a supplementary character, which is two {@code char}s. */
  @Test
  public void supplementaryCharacters() {
    assertParsed("\uD835\uDC31 + 1", "1 + \uD835\uDC31");
    assertParsed("\uD835\uDC31 + 1", "\uD835\uDC31 + 2 - 1");
  }

  /** Tests that a unary operator does not separate terms. */
  @Test
  public void unaryOperators() {
    assertParsed("x * -y", "x * -y");
    assertParsed("x * -1 - 2", "x * -1 - 2");
    assertParsed("x + 1", "x - -1");
  }

  /**
   * Tests that the string representation of an equation separates a subtraction operator from a
   * term that starts with a unary minus. The string {@code "--y"} would be a prefix decrement.
   */
  @Test
  public void subtractedNegation() {
    assertParsed("- -y", "x - -y - x");
    assertParsed("- -y", "- -y");
    assertParsed("x - -y", "x - -y");
    assertParsed("- -y - 1", "- -y - 1");
  }
}
