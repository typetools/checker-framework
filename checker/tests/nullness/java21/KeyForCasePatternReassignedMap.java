// Test case for https://github.com/typetools/checker-framework/issues/8621
// The scope of a pattern variable of a switch case whose declared type names a reassigned map.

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

@SuppressWarnings({"case.pattern.unsafe", "instanceof.pattern.unsafe"}) // not under test
public class KeyForCasePatternReassignedMap {

  Map<String, Object> f = new HashMap<>();

  // The guard is evaluated before the body, so neither the local variable `k` nor the pattern
  // variable `key`, which the body declares, is in scope in the guard.  The guard assigns the field
  // within a lambda expression, because javac forbids a guard to assign the field directly.
  void inGuard(Object o, Map<String, Object> other) {
    switch (o) {
      case String s
      when test(() -> (this.f = other).isEmpty()):
        @SuppressWarnings("keyfor") // the test does not verify the initial value
        @KeyFor("this.f") String k = s;
        if (!(o instanceof @KeyFor("this.f") String key)) {
          return;
        }
        break;
      default:
        break;
    }
  }

  boolean test(BooleanSupplier condition) {
    return condition.getAsBoolean();
  }

  // The pattern variable `key` is in scope in the body of its case, but not in another case.
  void inBody(Object o, Map<String, Object> m, Map<String, Object> other) {
    switch (o) {
      case @KeyFor("m") String key -> {
        // :: error: [reassignment.invalidates.type]
        m = other;
      }
      default -> {
        m = other;
      }
    }
  }

  // The scope of the pattern variable `key`, which a statement of the first statement group
  // introduces, is that statement group.
  void statementGroup(int n, Object o, Map<String, Object> m, Map<String, Object> other) {
    switch (n) {
      case 0:
        if (!(o instanceof @KeyFor("m") String key)) {
          return;
        }
        // :: error: [reassignment.invalidates.type]
        m = other;
      case 1:
        m = other;
        break;
      default:
        break;
    }
  }
}
