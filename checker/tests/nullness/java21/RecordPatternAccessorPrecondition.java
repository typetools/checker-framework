// @below-java21-jdk-skip-test

// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// A record pattern invokes the accessor of each record component, so the accessor's preconditions
// must hold, as for an explicit invocation.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.RequiresNonNull;

public class RecordPatternAccessorPrecondition {

  static @Nullable String state;

  record R(String value) {
    @Override
    @RequiresNonNull("RecordPatternAccessorPrecondition.state")
    public String value() {
      return state;
    }
  }

  void notEstablished(Object o, R r) {
    // :: error: [contracts.precondition]
    r.value();
    // :: error: [contracts.precondition]
    if (o instanceof R(var v)) {
      v.toString();
    }
  }

  void established(Object o, R r) {
    if (state != null) {
      r.value();
      if (o instanceof R(var v)) {
        v.toString();
      }
    }
  }
}
