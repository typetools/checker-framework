// @below-java21-jdk-skip-test

// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// A record pattern invokes the accessor of each record component, so the preconditions of each
// accessor must hold when the record pattern is matched.

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.checkerframework.framework.qual.RequiresQualifier;

public class AccessorPrecondition {

  static @Tainted String gate = "";

  record OnStatic(String value) {
    @RequiresQualifier(expression = "AccessorPrecondition.gate", qualifier = Untainted.class)
    public String value() {
      return value;
    }
  }

  void staticTainted(OnStatic r) {
    // :: error: [contracts.precondition]
    if (r instanceof OnStatic(var v)) {}
  }

  void staticUntainted(OnStatic r) {
    gate = "constant";
    if (r instanceof OnStatic(var v)) {}
  }

  record OnThis(String value) {
    @RequiresQualifier(expression = "this", qualifier = Untainted.class)
    public String value() {
      return value;
    }
  }

  void thisTainted(@Tainted OnThis r) {
    // :: error: [contracts.precondition]
    if (r instanceof OnThis(var v)) {}
  }

  void thisUntainted(@Untainted OnThis r) {
    if (r instanceof OnThis(var v)) {}
  }

  record OnField(@Tainted String gate, String value) {
    @RequiresQualifier(expression = "this.gate", qualifier = Untainted.class)
    public String value() {
      return value;
    }
  }

  // Nothing is known about the field of the matched value.
  void field(@Untainted OnField r) {
    // :: error: [contracts.precondition]
    if (r instanceof OnField(var g, var v)) {}
  }
}
