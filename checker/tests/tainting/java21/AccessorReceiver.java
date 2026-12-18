// @below-java21-jdk-skip-test

// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// A record pattern invokes the accessor of each record component, so the matched value must be
// acceptable as the receiver of each accessor, whether or not the nested pattern writes a type.

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class AccessorReceiver {

  record Box(String x) {
    public String x(@Untainted Box this) {
      return x;
    }
  }

  void tainted(@Tainted Box b) {
    // :: error: [method.invocation]
    b.x();
    // :: error: [method.invocation]
    if (b instanceof Box(var x)) {}
    // :: error: [method.invocation]
    if (b instanceof Box(String x)) {}
  }

  void untainted(@Untainted Box b) {
    b.x();
    if (b instanceof Box(var x)) {}
    if (b instanceof Box(String x)) {}
  }
}
