package org.checkerframework.checker.test.junit;

import org.checkerframework.checker.index.upperbound.OffsetEquation;
import org.junit.Assert;
import org.junit.Test;

/** Unit tests for {@link OffsetEquation#equals} and {@link OffsetEquation#hashCode}. */
public class OffsetEquationEqualsTest {

  /** Creates an OffsetEquationEqualsTest. */
  public OffsetEquationEqualsTest() {}

  /** Tests that the order of terms does not affect equality or the hash code. */
  @Test
  public void termOrder() {
    OffsetEquation eq1 = OffsetEquation.createOffsetFromJavaExpression("a + b - c - d + 1");
    OffsetEquation eq2 = OffsetEquation.createOffsetFromJavaExpression("1 - d + b - c + a");
    Assert.assertEquals(eq1, eq2);
    Assert.assertEquals(eq1.hashCode(), eq2.hashCode());
  }

  /** Tests that equality depends on how many times each term occurs. */
  @Test
  public void repeatedTerms() {
    Assert.assertNotEquals(
        OffsetEquation.createOffsetFromJavaExpression("a + a + b"),
        OffsetEquation.createOffsetFromJavaExpression("a + b + b"));
    Assert.assertNotEquals(
        OffsetEquation.createOffsetFromJavaExpression("-a - a - b"),
        OffsetEquation.createOffsetFromJavaExpression("-a - b - b"));
  }
}
