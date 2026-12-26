// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;

// A successful `instanceof` refines the operand of a cast operand to non-null, unless a record
// component accessor, which matching a record pattern calls, might change the operand's value.
public class InstanceOfRecordPatternCastOperand {

  static @Nullable Object g;

  record Impure(String x) {
    public String x() {
      g = null;
      return x;
    }
  }

  record Pure1(String x) {
    @Pure
    public String x() {
      return x;
    }
  }

  void impureAccessor() {
    if (((Object) g) instanceof Impure(var x)) {
      // The accessor `x()` is called after `g` is read, and it sets `g` to null.
      // :: error: [dereference.of.nullable]
      g.toString();
    }
  }

  void pureAccessor() {
    if (((Object) g) instanceof Pure1(var x)) {
      g.toString();
    }
  }

  void typePattern() {
    if (((Object) g) instanceof String s) {
      g.toString();
    }
  }
}
