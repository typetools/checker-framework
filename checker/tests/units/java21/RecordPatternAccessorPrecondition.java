// @below-java21-jdk-skip-test

// The Units Checker does not use flow analysis, so there is no store in which to look up a
// precondition's expression.

import org.checkerframework.checker.units.qual.Length;
import org.checkerframework.checker.units.qual.UnknownUnits;
import org.checkerframework.framework.qual.RequiresQualifier;

public class RecordPatternAccessorPrecondition {

  record Satisfied(int x) {
    @Override
    @RequiresQualifier(expression = "this", qualifier = UnknownUnits.class)
    public int x() {
      return x;
    }
  }

  record Unsatisfied(int x) {
    @Override
    @RequiresQualifier(expression = "this", qualifier = Length.class)
    public int x() {
      return x;
    }
  }

  void satisfied(Object o, Satisfied s) {
    s.x();
    if (o instanceof Satisfied(var x)) {}
  }

  void unsatisfied(Object o, Unsatisfied u) {
    // :: error: [contracts.precondition]
    u.x();
    // :: error: [contracts.precondition]
    if (o instanceof Unsatisfied(var x)) {}
  }
}
