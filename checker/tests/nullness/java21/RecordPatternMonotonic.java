// @below-java21-jdk-skip-test

// The initialization of a binding variable that is nested in a record pattern does not overwrite an
// earlier value, so it is permitted even if both the binding variable and the record component are
// @MonotonicNonNull, as for the initializer of a variable declaration.

import java.util.List;
import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class RecordPatternMonotonic {

  record Monotonic(@MonotonicNonNull String s) {}

  record NullableComponent(@Nullable String s) {}

  record MonotonicList(@MonotonicNonNull List<@Nullable String> list) {}

  void initializer(Monotonic r) {
    @MonotonicNonNull String x = r.s();
  }

  void instanceOf(Object o) {
    if (o instanceof Monotonic(@MonotonicNonNull String x)) {
      // :: error: [dereference.of.nullable]
      x.toString();
    }
  }

  void switchCase(Object o) {
    switch (o) {
      case Monotonic(@MonotonicNonNull String x) -> {}
      default -> {}
    }
  }

  void reassignment(Object o, Monotonic r) {
    if (o instanceof Monotonic(@MonotonicNonNull String x)) {
      // :: error: [monotonic]
      x = r.s();
    }
  }

  void nullableComponent(Object o) {
    // :: error: [assignment]
    if (o instanceof NullableComponent(@MonotonicNonNull String x)) {}
  }

  void typeArguments(Object o) {
    // :: error: [assignment]
    if (o instanceof MonotonicList(@MonotonicNonNull List<@NonNull String> x)) {}
  }
}
