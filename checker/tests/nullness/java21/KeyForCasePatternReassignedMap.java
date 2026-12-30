// Test case for https://github.com/typetools/checker-framework/issues/8621
// The scope of a local variable of a switch case whose declared type names a reassigned map.

// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.checkerframework.checker.nullness.qual.KeyFor;

public class KeyForCasePatternReassignedMap {

  Map<String, Object> f = new HashMap<>();

  // The guard is evaluated before the body, so the local variable `k`, which the body declares, is
  // not in scope in the guard.  The guard assigns the field within a lambda expression, because
  // javac forbids a guard to assign the field directly.
  void inGuard(Object o, Map<String, Object> other) {
    switch (o) {
      case String s
      when test(() -> (this.f = other).isEmpty()):
        @SuppressWarnings("keyfor") // the test does not verify the initial value
        @KeyFor("this.f") String k = s;
        break;
      default:
        break;
    }
  }

  boolean test(BooleanSupplier condition) {
    return condition.getAsBoolean();
  }
}
