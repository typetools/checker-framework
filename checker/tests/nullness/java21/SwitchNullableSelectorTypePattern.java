// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test

// A type-pattern case label refines a @Nullable selector to @NonNull.

import org.checkerframework.checker.nullness.qual.Nullable;

public class SwitchNullableSelectorTypePattern {

  String switchExpression(@Nullable Object o) {
    return switch (o) {
      case String s -> o.toString();
      case null -> "null";
      default -> "other";
    };
  }

  void switchStatement(@Nullable Object o) {
    switch (o) {
      case String s:
        o.toString();
        s.toString();
        break;
      case null:
        break;
      default:
        break;
    }
  }
}
